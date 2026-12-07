#include <jni.h>
#include <android/log.h>
#include <android/native_activity.h>
#include <android_native_app_glue.h>
#include <atomic>
#include <chrono>
#include <cstdint>
#include <ctime>
#include <exception>
#include <filesystem>
#include <memory>
#include <mutex>
#include <sstream>
#include <string>
#include <thread>
#include <vector>

#include "init.h"
#include "satdump_vars.h"
#include "logger.h"
#include "common/dsp_source_sink/dsp_sample_source.h"
#include "core/live_pipeline.h"
#include "core/pipeline.h"
#include "common/tracking/tle.h"
#include "common/tracking/tracking.h"
#include "libs/predict/predict.h"
#include "libs/ctpl/ctpl_stl.h"

extern struct android_app *g_App;
extern std::string android_plugins_dir;

namespace {
constexpr const char *LOG_TAG = "ARCH-Satellite";

std::mutex g_mutex;
std::string g_files_dir;
std::string g_native_lib_dir;
std::string g_output_dir;
std::string state = "idle";
std::string message = "等待开始";
std::string last_error;
std::atomic_bool g_stop_requested{false};
std::atomic_bool g_running{false};
std::thread g_worker;
std::unique_ptr<satdump::LivePipeline> g_pipeline;
std::shared_ptr<dsp::DSPSampleSource> g_source;
ctpl::thread_pool *g_pool = nullptr;
bool g_satdump_initialized = false;

struct android_app fake_app{};
struct ANativeActivity fake_activity{};

std::string jstr(JNIEnv *env, jstring value) {
    if (!value) return {};
    const char *chars = env->GetStringUTFChars(value, nullptr);
    std::string result = chars ? chars : "";
    if (chars) env->ReleaseStringUTFChars(value, chars);
    return result;
}

void set_state(const std::string &s, const std::string &m) {
    std::lock_guard<std::mutex> lock(g_mutex);
    state = s;
    message = m;
}

std::string snapshot_status() {
    std::lock_guard<std::mutex> lock(g_mutex);
    std::ostringstream out;
    out << "{\"state\":\"" << state << "\",\"message\":\"" << message
        << "\",\"running\":" << (g_running.load() ? "true" : "false");
    if (!last_error.empty()) out << ",\"error\":\"" << last_error << "\"";
    if (g_pipeline) {
        g_pipeline->updateModuleStats();
        out << ",\"stats\":" << g_pipeline->stats.dump();
    }
    out << "}";
    return out.str();
}

void init_satdump_once() {
    if (g_satdump_initialized) return;
    std::filesystem::create_directories(g_files_dir);
    std::filesystem::current_path(g_files_dir);
    satdump::RESPATH = g_files_dir + "/";
    satdump::LIBPATH = g_native_lib_dir + "/";
    satdump::user_path = g_files_dir;
    satdump::tle_do_update_on_init = false;
    android_plugins_dir = g_files_dir + "/plugins";
    std::filesystem::create_directories(android_plugins_dir);
    satdump::initSatdump(false);
    g_satdump_initialized = true;
}

void stop_pipeline_locked() {
    if (g_pipeline) {
        try { g_pipeline->stop(); } catch (const std::exception &e) {
            __android_log_print(ANDROID_LOG_WARN, LOG_TAG, "pipeline stop: %s", e.what());
        }
        g_pipeline.reset();
    }
    if (g_source) {
        try { g_source->stop(); } catch (const std::exception &e) {
            __android_log_print(ANDROID_LOG_WARN, LOG_TAG, "source stop: %s", e.what());
        }
        try { g_source->close(); } catch (const std::exception &e) {
            __android_log_print(ANDROID_LOG_WARN, LOG_TAG, "source close: %s", e.what());
        }
        g_source.reset();
    }
    if (g_pool) {
        delete g_pool;
        g_pool = nullptr;
    }
    g_running.store(false);
}

void run_pipeline(std::string pipeline_name, uint64_t frequency, uint64_t samplerate, int gain) {
    set_state("starting", "正在初始化解码引擎");
    try {
        init_satdump_once();
        dsp::registerAllSources();

        auto pipeline_opt = satdump::getPipelineFromName(pipeline_name);
        if (!pipeline_opt.has_value()) {
            set_state("error", "找不到 GK-2A 解码流程");
            std::lock_guard<std::mutex> lock(g_mutex);
            last_error = "未加载 GK-2A 管线，请确认资源文件完整";
            g_running.store(false);
            return;
        }

        auto sources = dsp::getAllAvailableSources();
        dsp::SourceDescriptor selected;
        bool found = false;
        for (const auto &source : sources) {
            if (source.source_type == "airspy") {
                selected = source;
                found = true;
                break;
            }
        }
        if (!found) {
            set_state("error", "未发现 Airspy R2，请检查 USB OTG 授权");
            std::lock_guard<std::mutex> lock(g_mutex);
            last_error = "Airspy 设备没有出现在 USB 设备列表";
            g_running.store(false);
            return;
        }

        nlohmann::json params;
        params["source"] = "airspy";
        params["source_id"] = selected.unique_id;
        params["frequency"] = frequency;
        params["samplerate"] = samplerate;
        params["baseband_format"] = "cf32";
        params["buffer_size"] = dsp::STREAM_BUFFER_SIZE;
        params["start_timestamp"] = static_cast<double>(std::time(nullptr));
        params["general_gain"] = gain;
        params["gain_type"] = 0;
        params["bias"] = false;
        params["lna_agc"] = false;
        params["mixer_agc"] = false;

        auto source = dsp::getSourceFromDescriptor(selected);
        source->open();
        source->set_frequency(frequency);
        source->set_samplerate(samplerate);
        source->set_settings(params);
        source->start();

        auto pool = new ctpl::thread_pool(8);
        {
            std::lock_guard<std::mutex> lock(g_mutex);
            g_source = source;
            g_pool = pool;
        }
        auto pipeline = std::make_unique<satdump::LivePipeline>(pipeline_opt.value(), params, g_output_dir);
        pipeline->start(source->output_stream, *pool, false);
        {
            std::lock_guard<std::mutex> lock(g_mutex);
            g_pipeline = std::move(pipeline);
        }
        g_running.store(true);
        set_state("running", "正在接收 GK-2A 云图");
    } catch (const std::exception &e) {
        {
            std::lock_guard<std::mutex> lock(g_mutex);
            last_error = e.what();
            g_running.store(false);
        }
        stop_pipeline_locked();
        set_state("error", "接收启动失败");
        __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, "start failed: %s", e.what());
    }
}
} // namespace

extern "C" JNIEXPORT void JNICALL
Java_cn_mlcia_archsdr_satellite_SatBridge_nativeConfigure(
        JNIEnv *env, jclass, jobject activity, jstring filesDir, jstring nativeLibDir, jstring outputDir) {
    JavaVM *vm = nullptr;
    env->GetJavaVM(&vm);
    fake_activity.vm = vm;
    fake_activity.clazz = env->NewGlobalRef(activity);
    fake_activity.assetManager = nullptr;
    fake_app.activity = &fake_activity;
    g_App = &fake_app;
    g_files_dir = jstr(env, filesDir);
    g_native_lib_dir = jstr(env, nativeLibDir);
    g_output_dir = jstr(env, outputDir);
    std::filesystem::create_directories(g_output_dir);
    set_state("idle", "设备已就绪");
}

extern "C" JNIEXPORT jboolean JNICALL
Java_cn_mlcia_archsdr_satellite_SatBridge_nativeStart(
        JNIEnv *env, jclass, jstring pipeline, jlong frequency, jlong samplerate, jint gain) {
    if (g_running.load()) return JNI_FALSE;
    g_stop_requested.store(true);
    if (g_worker.joinable()) g_worker.join();
    g_stop_requested.store(false);
    {
        std::lock_guard<std::mutex> lock(g_mutex);
        last_error.clear();
    }
    std::string pipeline_name = jstr(env, pipeline);
    g_worker = std::thread([=]() {
        run_pipeline(pipeline_name, static_cast<uint64_t>(frequency),
                     static_cast<uint64_t>(samplerate), static_cast<int>(gain));
        const bool was_running = g_running.load();
        while (!g_stop_requested.load() && g_running.load()) {
            std::this_thread::sleep_for(std::chrono::milliseconds(200));
        }
        {
            std::lock_guard<std::mutex> lock(g_mutex);
            stop_pipeline_locked();
        }
        if (was_running) set_state("idle", "接收已停止");
    });
    return JNI_TRUE;
}

extern "C" JNIEXPORT void JNICALL
Java_cn_mlcia_archsdr_satellite_SatBridge_nativeStop(JNIEnv *, jclass) {
    g_stop_requested.store(true);
    if (g_worker.joinable()) g_worker.join();
}



extern "C" JNIEXPORT jstring JNICALL
Java_cn_mlcia_archsdr_satellite_SatBridge_nativeLoadTleFile(JNIEnv *env, jclass, jstring path) {
    try {
        std::string file = jstr(env, path);
        satdump::loadTLEFileIntoRegistry(file);
        nlohmann::json result;
        result["ok"] = true;
        result["count"] = satdump::general_tle_registry.size();
        return env->NewStringUTF(result.dump().c_str());
    } catch (const std::exception &e) {
        __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, "tle load failed: %s", e.what());
        return env->NewStringUTF("{\"ok\":false,\"error\":\"TLE 读取失败\"}");
    }
}
extern "C" JNIEXPORT jstring JNICALL
Java_cn_mlcia_archsdr_satellite_SatBridge_nativeInitialize(JNIEnv *env, jclass) {
    try {
        init_satdump_once();
        dsp::registerAllSources();
        return env->NewStringUTF("{\"ok\":true}");
    } catch (const std::exception &e) {
        __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, "initialize failed: %s", e.what());
        return env->NewStringUTF("{\"ok\":false,\"error\":\"初始化失败\"}");
    }
}

extern "C" JNIEXPORT jstring JNICALL
Java_cn_mlcia_archsdr_satellite_SatBridge_nativePipelines(JNIEnv *env, jclass) {
    nlohmann::json list = nlohmann::json::array();
    try {
        init_satdump_once();
        for (const auto &pipeline : satdump::pipelines) {
            nlohmann::json item;
            item["id"] = pipeline.name;
            item["name"] = pipeline.readable_name.empty() ? pipeline.name : pipeline.readable_name;
            item["samplerate"] = pipeline.preset.samplerate;
            if (satdump::pipelines_json.contains(pipeline.name)) {
                const auto &cfg = satdump::pipelines_json[pipeline.name];
                if (cfg.contains("samplerate") && cfg["samplerate"].is_number()) {
                    item["samplerate"] = static_cast<uint64_t>(cfg["samplerate"].get<double>());
                }
            }
            item["live"] = pipeline.live;
            item["frequencies"] = nlohmann::json::array();
            for (const auto &frequency : pipeline.preset.frequencies) {
                nlohmann::json f;
                f["label"] = frequency.first;
                f["hz"] = frequency.second;
                item["frequencies"].push_back(f);
            }
            list.push_back(item);
        }
    } catch (const std::exception &e) {
        __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, "pipelines failed: %s", e.what());
    }
    return env->NewStringUTF(list.dump().c_str());
}

extern "C" JNIEXPORT jstring JNICALL
Java_cn_mlcia_archsdr_satellite_SatBridge_nativeRefreshTle(JNIEnv *env, jclass) {
    try {
        init_satdump_once();
        std::string path = g_files_dir + "/satdump_tles.txt";
        satdump::updateTLEFile(path);
        satdump::loadTLEFileIntoRegistry(path);
        nlohmann::json result;
        result["ok"] = true;
        result["count"] = satdump::general_tle_registry.size();
        return env->NewStringUTF(result.dump().c_str());
    } catch (const std::exception &e) {
        nlohmann::json result;
        result["ok"] = false;
        result["error"] = "TLE 更新失败";
        __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, "tle refresh failed: %s", e.what());
        return env->NewStringUTF(result.dump().c_str());
    }
}

extern "C" JNIEXPORT jstring JNICALL
Java_cn_mlcia_archsdr_satellite_SatBridge_nativeTleList(JNIEnv *env, jclass) {
    nlohmann::json list = nlohmann::json::array();
    for (const auto &tle : satdump::general_tle_registry) {
        nlohmann::json item;
        item["norad"] = tle.norad;
        item["name"] = tle.name;
        list.push_back(item);
    }
    return env->NewStringUTF(list.dump().c_str());
}

extern "C" JNIEXPORT jstring JNICALL
Java_cn_mlcia_archsdr_satellite_SatBridge_nativeTrack(
        JNIEnv *env, jclass, jint norad, jdouble latitude, jdouble longitude, jdouble altitude) {
    nlohmann::json result;
    try {
        auto tle = satdump::general_tle_registry.get_from_norad(norad);
        if (!tle.has_value()) {
            result["ok"] = false;
            result["error"] = "没有该卫星的 TLE";
            return env->NewStringUTF(result.dump().c_str());
        }
        predict_orbital_elements_t *satellite = predict_parse_tle(tle->line1.c_str(), tle->line2.c_str());
        predict_observer_t *observer = predict_create_observer("ARCH", latitude * 3.14159265358979323846 / 180.0,
                                                                 longitude * 3.14159265358979323846 / 180.0,
                                                                 altitude);
        if (!satellite || !observer) {
            if (satellite) predict_destroy_orbital_elements(satellite);
            if (observer) predict_destroy_observer(observer);
            return env->NewStringUTF("{\"ok\":false,\"error\":\"轨道计算失败\"}");
        }
        const double now = static_cast<double>(std::time(nullptr));
        predict_position orbit;
        predict_observation observation;
        predict_orbit(satellite, &orbit, predict_to_julian_double(now));
        predict_observe_orbit(observer, &orbit, &observation);
        result["ok"] = true;
        result["name"] = tle->name;
        result["norad"] = tle->norad;
        result["azimuth"] = observation.azimuth * 180.0 / 3.14159265358979323846;
        result["elevation"] = observation.elevation * 180.0 / 3.14159265358979323846;
        result["range"] = observation.range;
        result["geostationary"] = predict_is_geosynchronous(satellite);
        result["eclipsed"] = orbit.eclipsed != 0;
        if (!result["geostationary"].get<bool>()) {
            predict_observation next_aos = predict_next_aos(observer, satellite, predict_to_julian_double(now));
            predict_observation next_los = predict_next_los(observer, satellite, predict_to_julian_double(now));
            result["next_aos"] = static_cast<long long>(predict_from_julian(next_aos.time));
            result["next_los"] = static_cast<long long>(predict_from_julian(next_los.time));
        }
        predict_destroy_observer(observer);
        predict_destroy_orbital_elements(satellite);
        return env->NewStringUTF(result.dump().c_str());
    } catch (const std::exception &e) {
        __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, "track failed: %s", e.what());
        return env->NewStringUTF("{\"ok\":false,\"error\":\"轨道计算失败\"}");
    }
}
extern "C" JNIEXPORT jstring JNICALL
Java_cn_mlcia_archsdr_satellite_SatBridge_nativeStatus(JNIEnv *env, jclass) {
    std::string status = snapshot_status();
    return env->NewStringUTF(status.c_str());
}













