package cn.mlcia.archsdr.pnc380;

import android.content.Context;
import android.util.Base64;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

public final class GatewayClient {
    private static final String LOCAL_BASE = "http://192.168.7.16:8073/arch-sdr";
    private static final String REMOTE_BASE = "http://mlcia.cn:8073/arch-sdr";
    private static volatile String activeBase = LOCAL_BASE;
    private static volatile String authHeader = null;

    private GatewayClient() {}

    public static String activeBase() { return activeBase; }

    public static synchronized void setAuth(String user, String password) {
        if (user == null || password == null) {
            authHeader = null;
            return;
        }
        String token = user + ":" + password;
        authHeader = "Basic " + Base64.encodeToString(token.getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
    }

    public static String authHeader() { return authHeader; }

    public static String adpcmStreamUrl() { return activeBase + "/stream.adpcm"; }

    public static String pcmStreamUrl() { return activeBase + "/stream.pcm"; }

    public static String streamUrl() { return activeBase + "/stream.mp3"; }

    public static List<Preset> loadPresets() throws Exception {
        Exception last = null;
        String auth = authHeader;
        String[] bases = auth == null || auth.isEmpty()
                ? new String[]{LOCAL_BASE}
                : new String[]{LOCAL_BASE, REMOTE_BASE};
        for (String base : bases) {
            try {
                Log.i("ARCH-SDR-NET", "loading presets from " + base);
                String response = get(base + "/api/presets");
                Log.i("ARCH-SDR-NET", "presets response chars=" + response.length());
                JSONObject root = new JSONObject(response);
                JSONArray items = root.optJSONArray("items");
                Log.i("ARCH-SDR-NET", "preset items=" + (items == null ? -1 : items.length()));
                List<Preset> out = new ArrayList<>();
                if (items != null) {
                    for (int i = 0; i < items.length(); i++) {
                        JSONObject o = items.optJSONObject(i);
                        if (o == null) continue;
                        out.add(new Preset(
                                o.optString("id"),
                                o.optString("name"),
                                o.optString("shortName", o.optString("name")),
                                o.optString("category"),
                                o.optString("categoryName"),
                                o.optString("subcategory", ""),
                                o.optString("description"),
                                o.optString("profile"),
                                o.optLong("freq"),
                                o.optString("mode"),
                                o.optInt("lowCut", 150),
                                o.optInt("highCut", 2750),
                                o.optString("squelchMode", "off"),
                                o.optInt("squelchDb", -150)
                        ));
                    }
                }
                if (out.isEmpty()) throw new Exception("预设列表为空");
                activeBase = base;
                return out;
            } catch (Exception e) {
                last = e;
                Log.e("ARCH-SDR-NET", "preset load failed: " + base, e);
            }
        }
        throw last == null ? new Exception("无法连接服务器") : last;
    }

    public static List<Preset> loadBundledPresets(Context context) throws Exception {
        try (InputStream input = context.getAssets().open("presets.json")) {
            JSONObject root = new JSONObject(read(input, -1));
            JSONArray items = root.optJSONArray("items");
            List<Preset> out = new ArrayList<>();
            if (items != null) {
                for (int i = 0; i < items.length(); i++) {
                    JSONObject o = items.optJSONObject(i);
                    if (o == null) continue;
                    out.add(new Preset(
                            o.optString("id"), o.optString("name"),
                            o.optString("shortName", o.optString("name")),
                            o.optString("category"), o.optString("categoryName"),
                            o.optString("subcategory", ""), o.optString("description"),
                            o.optString("profile"), o.optLong("freq"), o.optString("mode"),
                            o.optInt("lowCut", 150), o.optInt("highCut", 2750),
                            o.optString("squelchMode", "off"), o.optInt("squelchDb", -150)));
                }
            }
            return out;
        }
    }

    public static JSONObject select(String id) throws Exception {
        JSONObject body = new JSONObject();
        body.put("id", id);
        String response = post(activeBase + "/api/select", body.toString());
        JSONObject json = new JSONObject(response);
        if (!json.optBoolean("ok", false)) {
            throw new Exception(json.optString("error", "切换失败"));
        }
        return json;
    }

    public static JSONObject tune(long frequency, String mode, boolean squelch) throws Exception {
        JSONObject body = new JSONObject();
        body.put("freq", frequency);
        body.put("mode", mode);
        body.put("squelch", squelch);
        JSONObject json = new JSONObject(post(activeBase + "/api/tune", body.toString()));
        if (!json.optBoolean("ok", false)) throw new Exception(json.optString("error", "调谐失败"));
        return json;
    }

    public static JSONObject setSquelch(boolean enabled) throws Exception {
        JSONObject body = new JSONObject();
        body.put("enabled", enabled);
        JSONObject json = new JSONObject(post(activeBase + "/api/squelch", body.toString()));
        if (!json.optBoolean("ok", false)) throw new Exception(json.optString("error", "静噪设置失败"));
        return json;
    }

    public static JSONObject setSquelchOffset(int offsetDb) throws Exception {
        JSONObject body = new JSONObject();
        body.put("offsetDb", offsetDb);
        JSONObject json = new JSONObject(post(activeBase + "/api/squelch", body.toString()));
        if (!json.optBoolean("ok", false)) throw new Exception(json.optString("error", "静噪门限设置失败"));
        return json;
    }

    public static JSONObject setDmrDecode(boolean enabled) throws Exception {
        JSONObject body = new JSONObject();
        body.put("enabled", enabled);
        JSONObject json = new JSONObject(post(activeBase + "/api/dmr", body.toString()));
        if (!json.optBoolean("ok", false)) throw new Exception(json.optString("error", "DMR 设置失败"));
        return json;
    }

    public static JSONObject setNr(int level) throws Exception {
        JSONObject body = new JSONObject();
        body.put("level", level);
        JSONObject json = new JSONObject(post(activeBase + "/api/nr", body.toString()));
        if (!json.optBoolean("ok", false)) throw new Exception(json.optString("error", "NR 设置失败"));
        return json;
    }

    public static JSONObject setToneDecoder(boolean enabled) throws Exception {
        JSONObject body = new JSONObject();
        body.put("enabled", enabled);
        JSONObject json = new JSONObject(post(activeBase + "/api/tone", body.toString()));
        if (!json.optBoolean("ok", false)) throw new Exception(json.optString("error", "亚音设置失败"));
        return json;
    }

    public static HttpURLConnection openSpectrumStream() throws Exception {
        HttpURLConnection c = open(activeBase + "/api/spectrum.stream");
        c.setRequestMethod("GET");
        c.setConnectTimeout(3000);
        c.setReadTimeout(15000);
        c.setRequestProperty("Accept", "application/octet-stream");
        return c;
    }

    public static SpectrumFrame spectrum() throws Exception {
        HttpURLConnection c = null;
        try {
            c = open(activeBase + "/api/spectrum");
            c.setRequestMethod("GET");
            int code = c.getResponseCode();
            if (code == 204) return null;
            if (code < 200 || code >= 300) throw new Exception("HTTP " + code);
            byte[] data = readBytes(c.getInputStream(), c.getContentLength());
            return SpectrumFrame.decode(
                    data,
                    c.getHeaderField("X-FFT-Compression"),
                    parseLong(c.getHeaderField("X-Center-Freq")),
                    (int) parseLong(c.getHeaderField("X-Sample-Rate")),
                    (int) parseLong(c.getHeaderField("X-FFT-Size")));
        } catch (Exception e) {
            if (c != null) c.disconnect();
            throw e;
        }
    }

    public static JSONObject state() throws Exception {
        return new JSONObject(get(activeBase + "/api/state"));
    }

    public static boolean isSquelchOpen() throws Exception {
        JSONObject state = state();
        return !"auto".equalsIgnoreCase(state.optString("squelchMode", "off"))
                || state.optBoolean("squelchOpen", true);
    }

    public static boolean waitForSquelchOpen() throws Exception {
        JSONObject state = new JSONObject(get(activeBase + "/api/state?wait=1"));
        return !"auto".equalsIgnoreCase(state.optString("squelchMode", "off"))
                || state.optBoolean("squelchOpen", true);
    }

    public static String health() throws Exception {
        return get(activeBase + "/health");
    }

    private static String get(String url) throws Exception {
        HttpURLConnection c = null;
        try {
            c = open(url);
            c.setRequestMethod("GET");
            int code = c.getResponseCode();
            String text = read(code >= 200 && code < 300 ? c.getInputStream() : c.getErrorStream(),
                    c.getContentLength());
            if (code < 200 || code >= 300) throw new Exception("HTTP " + code + " " + text);
            return text;
        } catch (Exception e) {
            if (c != null) c.disconnect();
            throw e;
        }
    }

    private static String post(String url, String body) throws Exception {
        HttpURLConnection c = null;
        try {
            c = open(url);
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            byte[] data = body.getBytes(StandardCharsets.UTF_8);
            c.setFixedLengthStreamingMode(data.length);
            try (OutputStream out = c.getOutputStream()) { out.write(data); }
            int code = c.getResponseCode();
            String text = read(code >= 200 && code < 300 ? c.getInputStream() : c.getErrorStream(),
                    c.getContentLength());
            if (code < 200 || code >= 300) throw new Exception("HTTP " + code + " " + text);
            return text;
        } catch (Exception e) {
            if (c != null) c.disconnect();
            throw e;
        }
    }

    private static HttpURLConnection open(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(1500);
        c.setReadTimeout(4000);
        c.setUseCaches(false);
        c.setRequestProperty("Connection", "keep-alive");
        c.setRequestProperty("Accept-Encoding", "identity");
        c.setRequestProperty("User-Agent", "ARCH-SDR/0.8.0");
        String auth = authHeader;
        if (auth != null && !auth.isEmpty()) c.setRequestProperty("Authorization", auth);
        return c;
    }

    private static long parseLong(String value) {
        try { return Long.parseLong(value == null ? "0" : value.trim()); }
        catch (Exception ignored) { return 0L; }
    }

    private static byte[] readBytes(InputStream in, int contentLength) throws Exception {
        if (in == null) return new byte[0];
        try (InputStream input = in; ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[16384];
            int remaining = contentLength;
            int count;
            while ((count = input.read(buffer, 0,
                    remaining > 0 ? Math.min(buffer.length, remaining) : buffer.length)) >= 0) {
                if (count > 0) {
                    output.write(buffer, 0, count);
                    if (remaining > 0) {
                        remaining -= count;
                        if (remaining == 0) break;
                    }
                }
            }
            return output.toByteArray();
        }
    }

    private static String read(InputStream in, int contentLength) throws Exception {
        if (in == null) return "";
        try (InputStream input = in; ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[16384];
            int remaining = contentLength;
            int count;
            while ((count = input.read(buffer, 0,
                    remaining > 0 ? Math.min(buffer.length, remaining) : buffer.length)) >= 0) {
                if (count > 0) {
                    output.write(buffer, 0, count);
                    if (remaining > 0) {
                        remaining -= count;
                        if (remaining == 0) break;
                    }
                }
            }
            return output.toString(StandardCharsets.UTF_8.name());
        }
    }
}




