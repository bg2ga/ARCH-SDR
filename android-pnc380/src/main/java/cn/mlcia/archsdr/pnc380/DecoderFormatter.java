package cn.mlcia.archsdr.pnc380;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/** Converts OpenWebRX WSJT-X/APRS objects into readable, field-complete cards. */
final class DecoderFormatter {
    private DecoderFormatter() {}

    static String format(Context context, String decoder, JSONObject entry) {
        return format(decoder, entry, stationCallsign(context), stationGrid(context));
    }

    static String format(String decoder, JSONObject entry, String ownCallsign, String ownGrid) {
        Object value = entry == null ? null : entry.opt("value");
        if (!(value instanceof JSONObject)) {
            return value == null || value == JSONObject.NULL ? "" : String.valueOf(value);
        }
        JSONObject object = (JSONObject) value;
        if ("ft8".equals(decoder)) return formatFt8(ownCallsign, ownGrid, object);
        if ("packet".equals(decoder)) return formatAprs(ownCallsign, ownGrid, entry, object);
        return firstNonEmpty(object.optString("msg", ""), object.optString("message", ""),
                object.toString());
    }
    private static String formatFt8(String ownCallsign, String ownGrid, JSONObject object) {
        String rawMessage = firstNonEmpty(object.optString("msg", ""),
                object.optString("message", "")).trim();
        String callsign = firstNonEmpty(object.optString("callsign", ""),
                object.optString("from", ""), callsignFromMessage(rawMessage)).toUpperCase(Locale.US);
        String locator = Maidenhead.normalize(firstNonEmpty(object.optString("locator", ""),
                object.optString("grid", ""), object.optString("gridsquare", ""),
                locatorFromMessage(rawMessage)));
        String callee = object.optString("callee", "").trim().toUpperCase(Locale.US);
        String country = localizedCountry(object.optString("country", ""),
                object.optString("ccode", object.optString("countryCode", "")), callsign);

        StringBuilder text = new StringBuilder();
        String time = formatTime(object.optLong("timestamp", 0L));
        text.append(time.isEmpty() ? "时间 --" : time);
        double db = optDouble(object, "db", "snr", "signal");
        if (!Double.isNaN(db)) appendPart(text, String.format(Locale.US, "SNR %+.0f dB", db));
        double dt = optDouble(object, "dt", "time_sec");
        if (!Double.isNaN(dt)) appendPart(text, String.format(Locale.US, "DT %+.1f s", dt));

        text.append("\n呼号 ").append(emptyDash(callsign));
        text.append("  |  网格 ").append(emptyDash(locator));
        text.append(" | ").append(emptyDash(country));

        long freq = object.optLong("freq", 0L);
        if (freq > 0L) text.append(String.format(Locale.US, "\n频率 %.4f MHz", freq / 1000000.0));
        StringBuilder details = new StringBuilder();
        if (!locator.isEmpty() && !ownGrid.isEmpty()) {
            double[] remote = Maidenhead.center(locator);
            double[] local = Maidenhead.center(ownGrid);
            if (remote != null && local != null) {
                double km = Maidenhead.distanceKm(local[0], local[1], remote[0], remote[1]);
                double bearing = Maidenhead.bearingDeg(local[0], local[1], remote[0], remote[1]);
                appendPart(details, String.format(Locale.US, "距离 %,.0f km", km));
                appendPart(details, String.format(Locale.US, "方位 %.0f°", bearing));
            }
        } else {
            appendPart(details, "距离 --");
        }
        if (details.length() > 0) text.append('\n').append(details);

        if (!callee.isEmpty()) text.append("\n对象 ").append(callee);
        if (!ownCallsign.isEmpty() && sameBaseCall(callee, ownCallsign)) {
            text.append(callee.isEmpty() ? "\n" : "  ").append("【呼叫本台】");
        }
        if (!rawMessage.isEmpty()) text.append("\n消息 ").append(oneLine(rawMessage));
        return text.toString().trim();
    }
    private static String formatAprs(String ownCallsign, String ownGrid, JSONObject entry, JSONObject original) {
        JSONObject packet = original;
        if ("thirdparty".equals(original.optString("type", ""))) {
            JSONObject forwarded = original.optJSONObject("forwarded");
            if (forwarded != null) packet = forwarded;
        }
        String type = packet.optString("type", "");
        String source = cleanCall(packet.optString("source", ""));
        if ("item".equals(type)) source = packet.optString("item", source);
        if ("object".equals(type)) source = packet.optString("object", source);
        String destination = cleanCall(packet.optString("destination", ""));

        long timestamp = packet.optLong("timestamp", 0L);
        if (timestamp <= 0L && entry != null) {
            double at = entry.optDouble("at", 0.0);
            if (!Double.isNaN(at) && at > 0.0) timestamp = (long) (at * 1000.0);
        }
        String time = formatTime(timestamp);
        StringBuilder text = new StringBuilder();
        text.append(time.isEmpty() ? "时间 --" : time);
        text.append("  |  ").append(emptyDash(source));
        if (!destination.isEmpty()) text.append(" → ").append(destination);
        text.append("  |  ").append(typeLabel(type));

        double lat = optDouble(packet, "lat", "latitude");
        double lon = optDouble(packet, "lon", "longitude");
        if (!Double.isNaN(lat) && !Double.isNaN(lon)) {
            text.append('\n').append(String.format(Locale.US, "坐标 %.5f%s %.5f%s",
                    Math.abs(lat), lat >= 0 ? "N" : "S", Math.abs(lon), lon >= 0 ? "E" : "W"));
            double[] local = Maidenhead.center(ownGrid);
            if (local != null) {
                double km = Maidenhead.distanceKm(local[0], local[1], lat, lon);
                double bearing = Maidenhead.bearingDeg(local[0], local[1], lat, lon);
                text.append(String.format(Locale.US, "  |  距离 %,.1f km  |  方位 %.0f°", km, bearing));
            } else {
                text.append("  |  距离 --");
            }
        }

        StringBuilder movement = new StringBuilder();
        if (packet.has("speed")) movement.append(String.format(Locale.US, "速度 %.1f km/h", packet.optDouble("speed")));
        if (packet.has("course")) appendPart(movement, String.format(Locale.US, "航向 %.0f°", packet.optDouble("course")));
        if (packet.has("altitude")) appendPart(movement, String.format(Locale.US, "高度 %.0f m", packet.optDouble("altitude")));
        if (movement.length() > 0) text.append('\n').append(movement);

        String weather = formatWeather(packet.optJSONObject("weather"));
        if (!weather.isEmpty()) text.append('\n').append(weather);

        String message = packet.optString("message", "").trim();
        String comment = packet.optString("comment", "").trim();
        String status = packet.optString("status", "").trim();
        if (!message.isEmpty()) {
            String addressee = packet.optString("addressee", "").trim();
            text.append("\n消息");
            if (!addressee.isEmpty()) text.append(" → ").append(addressee);
            text.append("：").append(oneLine(message));
        } else if (!comment.isEmpty()) {
            text.append("\n备注：").append(oneLine(comment));
        } else if (!status.isEmpty()) {
            text.append("\n状态：").append(oneLine(status));
        } else if ("messageacknowledgement".equals(type)) {
            text.append("\n已确认消息 #").append(packet.optInt("messageid", 0));
        } else if ("messagerejection".equals(type)) {
            text.append("\n拒收消息 #").append(packet.optInt("messageid", 0));
        }

        String path = formatPath(packet.optJSONArray("path"));
        if (!path.isEmpty()) text.append("\n路径 ").append(path);
        JSONObject symbol = packet.optJSONObject("symbol");
        if (symbol != null && !symbol.optString("symbol", "").isEmpty()) {
            text.append("  |  符号 ").append(symbol.optString("symbol", ""))
                    .append("  表 ").append(symbol.optString("table", ""));
        }
        JSONObject device = packet.optJSONObject("device");
        if (device != null) {
            String maker = device.optString("manufacturer", "");
            String model = device.optString("device", "");
            appendPart(text, "设备 " + oneLine((maker + " " + model).trim()));
        }
        String addressee = packet.optString("addressee", "");
        if (!ownCallsign.isEmpty()
                && (sameBaseCall(addressee, ownCallsign) || sameBaseCall(destination, ownCallsign))) {
            text.append("  【发给本台】");
        }
        if (text.length() == 0) text.append(packet.toString());
        return text.toString().trim();
    }

    private static String formatWeather(JSONObject weather) {
        if (weather == null || weather.length() == 0) return "";
        StringBuilder out = new StringBuilder("气象");
        JSONObject wind = weather.optJSONObject("wind");
        if (wind != null) {
            if (wind.has("direction")) appendPart(out, String.format(Locale.US, "风向 %.0f°", wind.optDouble("direction")));
            if (wind.has("speed")) appendPart(out, String.format(Locale.US, "风速 %.1f km/h", wind.optDouble("speed")));
            if (wind.has("gust")) appendPart(out, String.format(Locale.US, "阵风 %.1f km/h", wind.optDouble("gust")));
        }
        if (weather.has("temperature")) appendPart(out, String.format(Locale.US, "温度 %.1f°C", weather.optDouble("temperature")));
        if (weather.has("humidity")) appendPart(out, "湿度 " + weather.optInt("humidity") + "%");
        if (weather.has("barometricpressure")) appendPart(out, String.format(Locale.US, "气压 %.1f hPa", weather.optDouble("barometricpressure")));
        JSONObject rain = weather.optJSONObject("rain");
        if (rain != null && rain.has("hour")) appendPart(out, String.format(Locale.US, "小时雨量 %.1f mm", rain.optDouble("hour")));
        return out.length() == 2 ? "" : out.toString();
    }

    private static String formatPath(JSONArray path) {
        if (path == null || path.length() == 0) return "";
        StringBuilder out = new StringBuilder();
        int count = Math.min(path.length(), 6);
        for (int i = 0; i < count; i++) {
            if (out.length() > 0) out.append(',');
            out.append(path.optString(i, ""));
        }
        if (path.length() > count) out.append("…");
        return out.toString();
    }

    private static String typeLabel(String type) {
        if ("regular".equals(type) || "compressed".equals(type)) return "位置";
        if ("Mic-E".equalsIgnoreCase(type)) return "Mic-E 位置";
        if ("status".equals(type)) return "状态";
        if ("message".equals(type)) return "消息";
        if ("messageacknowledgement".equals(type)) return "消息确认";
        if ("messagerejection".equals(type)) return "消息拒收";
        if ("object".equals(type)) return "目标";
        if ("item".equals(type)) return "项目";
        if ("thirdparty".equals(type)) return "第三方转发";
        if ("nmea".equals(type)) return "NMEA";
        return type.isEmpty() ? "数据" : type;
    }

    private static String formatTime(long timestamp) {
        if (timestamp <= 0L) return "";
        long millis = timestamp < 100000000000L ? timestamp * 1000L : timestamp;
        SimpleDateFormat format = new SimpleDateFormat("HH:mm:ss", Locale.US);
        format.setTimeZone(TimeZone.getTimeZone("UTC"));
        return format.format(new Date(millis));
    }

    private static String callsignFromMessage(String message) {
        for (String token : tokens(message)) {
            String upper = token.toUpperCase(Locale.US);
            if (upper.equals("CQ") || upper.equals("DX") || upper.equals("QRZ")
                    || upper.equals("DE") || upper.equals("RR73") || upper.equals("RRR")
                    || upper.equals("73") || Maidenhead.isValid(upper)) continue;
            if (upper.matches(".*[A-Z].*") && upper.matches(".*[0-9].*") && upper.length() >= 3) {
                return upper;
            }
        }
        return "";
    }

    private static String locatorFromMessage(String message) {
        for (String token : tokens(message)) {
            String upper = token.toUpperCase(Locale.US);
            if (!upper.equals("RR73") && Maidenhead.isValid(upper)) return Maidenhead.normalize(upper);
        }
        return "";
    }

    private static String[] tokens(String message) {
        if (message == null) return new String[0];
        return message.trim().split("[^A-Za-z0-9/]+");
    }

    private static double optDouble(JSONObject object, String... keys) {
        if (object == null) return Double.NaN;
        for (String key : keys) {
            if (!object.has(key) || object.isNull(key)) continue;
            double value = object.optDouble(key, Double.NaN);
            if (!Double.isNaN(value)) return value;
        }
        return Double.NaN;
    }

    private static String localizedCountry(String country, String ccode, String callsign) {
        String code = ccode == null ? "" : ccode.trim().toUpperCase(Locale.US);
        String fromCode = countryFromCode(code);
        if (!fromCode.isEmpty()) return fromCode;
        String name = country == null ? "" : country.trim();
        if (name.matches(".*[\\u4e00-\\u9fff].*")) return name;
        String translated = translateEnglishCountry(name);
        if (!translated.isEmpty()) return translated;
        if (!name.isEmpty()) return name;
        return countryFromPrefix(callsign);
    }

    private static String translateEnglishCountry(String name) {
        switch (name.toLowerCase(Locale.US)) {
            case "china": return "中国";
            case "japan": return "日本";
            case "united states": case "united states of america": return "美国";
            case "russia": case "russian federation": return "俄罗斯";
            case "germany": return "德国";
            case "france": return "法国";
            case "united kingdom": return "英国";
            case "australia": return "澳大利亚";
            case "canada": return "加拿大";
            case "south korea": case "korea": return "韩国";
            case "italy": return "意大利";
            case "spain": return "西班牙";
            case "portugal": return "葡萄牙";
            case "netherlands": return "荷兰";
            case "belgium": return "比利时";
            case "switzerland": return "瑞士";
            case "austria": return "奥地利";
            case "sweden": return "瑞典";
            case "norway": return "挪威";
            case "finland": return "芬兰";
            case "denmark": return "丹麦";
            case "poland": return "波兰";
            case "czech republic": case "czechia": return "捷克";
            case "ukraine": return "乌克兰";
            case "belarus": return "白俄罗斯";
            case "kazakhstan": return "哈萨克斯坦";
            case "india": return "印度";
            case "indonesia": return "印度尼西亚";
            case "philippines": return "菲律宾";
            case "thailand": return "泰国";
            case "vietnam": case "viet nam": return "越南";
            case "malaysia": return "马来西亚";
            case "singapore": return "新加坡";
            case "new zealand": return "新西兰";
            case "brazil": return "巴西";
            case "argentina": return "阿根廷";
            case "chile": return "智利";
            case "south africa": return "南非";
            case "mexico": return "墨西哥";
            case "turkey": return "土耳其";
            case "israel": return "以色列";
            case "greece": return "希腊";
            case "ireland": return "爱尔兰";
            case "hungary": return "匈牙利";
            case "romania": return "罗马尼亚";
            case "bulgaria": return "保加利亚";
            case "croatia": return "克罗地亚";
            case "serbia": return "塞尔维亚";
            case "slovenia": return "斯洛文尼亚";
            case "slovakia": return "斯洛伐克";
            default: return "";
        }
    }

    private static String countryFromCode(String code) {
        switch (code) {
            case "CN": return "中国";
            case "JP": return "日本";
            case "US": return "美国";
            case "RU": return "俄罗斯";
            case "DE": return "德国";
            case "FR": return "法国";
            case "GB": return "英国";
            case "AU": return "澳大利亚";
            case "CA": return "加拿大";
            case "KR": return "韩国";
            case "IT": return "意大利";
            case "ES": return "西班牙";
            case "PT": return "葡萄牙";
            case "NL": return "荷兰";
            case "BE": return "比利时";
            case "CH": return "瑞士";
            case "AT": return "奥地利";
            case "SE": return "瑞典";
            case "NO": return "挪威";
            case "FI": return "芬兰";
            case "DK": return "丹麦";
            case "PL": return "波兰";
            case "CZ": return "捷克";
            case "UA": return "乌克兰";
            case "BY": return "白俄罗斯";
            case "KZ": return "哈萨克斯坦";
            case "IN": return "印度";
            case "ID": return "印度尼西亚";
            case "PH": return "菲律宾";
            case "TH": return "泰国";
            case "VN": return "越南";
            case "MY": return "马来西亚";
            case "SG": return "新加坡";
            case "NZ": return "新西兰";
            case "BR": return "巴西";
            case "AR": return "阿根廷";
            case "CL": return "智利";
            case "ZA": return "南非";
            case "MX": return "墨西哥";
            default: return "";
        }
    }

    private static String countryFromPrefix(String callsign) {
        String call = callsign == null ? "" : callsign.toUpperCase(Locale.US);
        if (call.isEmpty()) return "";
        if (call.startsWith("B")) return "中国";
        if (call.startsWith("R")) return "俄罗斯";
        if (call.matches("^(J[A-S]|7[J-N]|8[J-N]).*")) return "日本";
        if (call.matches("^([KNW]|A[A-K]).*")) return "美国";
        if (call.startsWith("VE")) return "加拿大";
        if (call.startsWith("VK")) return "澳大利亚";
        if (call.startsWith("HL")) return "韩国";
        if (call.matches("^(D[K-R]|DO).*")) return "德国";
        if (call.startsWith("F")) return "法国";
        if (call.matches("^(G|M|2).*")) return "英国";
        if (call.startsWith("I")) return "意大利";
        if (call.matches("^E[A-H].*")) return "西班牙";
        if (call.matches("^P[A-I].*")) return "荷兰";
        if (call.matches("^(ON|O[O-T]).*")) return "比利时";
        if (call.startsWith("HB")) return "瑞士";
        if (call.startsWith("OE")) return "奥地利";
        if (call.startsWith("SM")) return "瑞典";
        if (call.startsWith("LA")) return "挪威";
        if (call.startsWith("OH")) return "芬兰";
        if (call.startsWith("OZ")) return "丹麦";
        if (call.startsWith("SP")) return "波兰";
        if (call.startsWith("OK")) return "捷克";
        if (call.matches("^U[A-I].*")) return "俄罗斯";
        if (call.matches("^(E[U-W]).*")) return "白俄罗斯";
        if (call.startsWith("UN")) return "哈萨克斯坦";
        if (call.startsWith("VU")) return "印度";
        if (call.matches("^Y[B-H].*")) return "印度尼西亚";
        if (call.startsWith("DU")) return "菲律宾";
        if (call.startsWith("HS")) return "泰国";
        if (call.startsWith("XV")) return "越南";
        if (call.startsWith("9M")) return "马来西亚";
        if (call.startsWith("9V")) return "新加坡";
        if (call.startsWith("ZL")) return "新西兰";
        if (call.startsWith("PY")) return "巴西";
        if (call.startsWith("LU")) return "阿根廷";
        if (call.startsWith("CE")) return "智利";
        if (call.startsWith("ZS")) return "南非";
        return "";
    }

    private static String stationCallsign(Context context) {
        if (context == null) return "";
        String call = context.getSharedPreferences("arch_sdr_pnc", Context.MODE_PRIVATE)
                .getString("station_callsign", "");
        return call == null ? "" : call.trim().toUpperCase(Locale.US);
    }

    private static String stationGrid(Context context) {
        if (context == null) return "";
        String grid = context.getSharedPreferences("arch_sdr_pnc", Context.MODE_PRIVATE)
                .getString("station_grid", "");
        return Maidenhead.isValid(grid) ? Maidenhead.normalize(grid) : "";
    }

    private static boolean sameBaseCall(String a, String b) {
        return !a.isEmpty() && !b.isEmpty() && baseCall(a).equalsIgnoreCase(baseCall(b));
    }

    private static String baseCall(String value) {
        int slash = value.indexOf('/');
        return (slash > 0 ? value.substring(0, slash) : value).trim();
    }

    private static String cleanCall(String value) {
        return value == null ? "" : value.replace("*", "").trim().toUpperCase(Locale.US);
    }

    private static String firstNonEmpty(String... values) {
        for (String value : values) if (value != null && !value.trim().isEmpty()) return value;
        return "";
    }

    private static String emptyDash(String value) {
        return value == null || value.trim().isEmpty() ? "--" : value.trim();
    }

    private static String oneLine(String value) {
        return value == null ? "" : value.replace('\r', ' ').replace('\n', ' ').trim();
    }

    private static void appendPart(StringBuilder out, String value) {
        if (value == null || value.trim().isEmpty()) return;
        if (out.length() > 0) out.append(" | ");
        out.append(value);
    }
}









