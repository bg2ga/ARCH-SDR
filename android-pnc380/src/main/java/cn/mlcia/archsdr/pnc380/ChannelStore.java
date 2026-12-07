package cn.mlcia.archsdr.pnc380;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Persistent local additions, edits and deletions layered over the server catalog. */
public final class ChannelStore {
    private static final String PREFS = "arch_sdr_channels";
    private static final String KEY = "catalog_v1";
    private static final String LOCAL_PREFIX = "local_";

    private ChannelStore() {}

    private static final class Catalog {
        final List<Preset> overrides = new ArrayList<>();
        final List<Preset> custom = new ArrayList<>();
        final Set<String> deleted = new HashSet<>();
    }

    public static List<Preset> apply(Context context, List<Preset> base) {
        Catalog catalog = load(context);
        List<Preset> out = new ArrayList<>();
        for (Preset preset : base) {
            if (catalog.deleted.contains(preset.id)) continue;
            Preset replacement = find(catalog.overrides, preset.id);
            out.add(replacement == null ? preset : replacement);
        }
        out.addAll(catalog.custom);
        return out;
    }

    public static void save(Context context, Preset preset) {
        Catalog catalog = load(context);
        catalog.deleted.remove(preset.id);
        if (isCustomId(preset.id)) {
            replace(catalog.custom, preset);
        } else {
            replace(catalog.overrides, preset);
        }
        write(context, catalog);
    }

    public static void delete(Context context, Preset preset) {
        Catalog catalog = load(context);
        if (isCustomId(preset.id)) {
            remove(catalog.custom, preset.id);
        } else {
            remove(catalog.overrides, preset.id);
            catalog.deleted.add(preset.id);
        }
        write(context, catalog);
    }

    public static String newId() {
        return LOCAL_PREFIX + System.currentTimeMillis();
    }

    public static boolean isCustomId(String id) {
        return id != null && id.startsWith(LOCAL_PREFIX);
    }

    private static Preset find(List<Preset> list, String id) {
        for (Preset preset : list) {
            if (preset.id.equals(id)) return preset;
        }
        return null;
    }

    private static void replace(List<Preset> list, Preset preset) {
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id.equals(preset.id)) {
                list.set(i, preset);
                return;
            }
        }
        list.add(preset);
    }

    private static void remove(List<Preset> list, String id) {
        for (int i = list.size() - 1; i >= 0; i--) {
            if (list.get(i).id.equals(id)) list.remove(i);
        }
    }

    private static Catalog load(Context context) {
        Catalog catalog = new Catalog();
        SharedPreferences preferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String raw = preferences.getString(KEY, "");
        if (raw == null || raw.isEmpty()) return catalog;
        try {
            JSONObject root = new JSONObject(raw);
            readArray(root.optJSONArray("overrides"), catalog.overrides);
            readArray(root.optJSONArray("custom"), catalog.custom);
            JSONArray deleted = root.optJSONArray("deleted");
            if (deleted != null) {
                for (int i = 0; i < deleted.length(); i++) {
                    String id = deleted.optString(i, "");
                    if (!id.isEmpty()) catalog.deleted.add(id);
                }
            }
        } catch (Throwable ignored) {}
        return catalog;
    }

    private static void readArray(JSONArray array, List<Preset> out) {
        if (array == null) return;
        for (int i = 0; i < array.length(); i++) {
            JSONObject item = array.optJSONObject(i);
            if (item != null) out.add(fromJson(item));
        }
    }

    private static Preset fromJson(JSONObject o) {
        return new Preset(
                o.optString("id"), o.optString("name"),
                o.optString("shortName", o.optString("name")),
                o.optString("category"), o.optString("categoryName"),
                o.optString("subcategory", ""), o.optString("description", ""),
                o.optString("profile", ""), o.optLong("freq"),
                o.optString("mode", "usb"), o.optInt("lowCut", 150),
                o.optInt("highCut", 2750), o.optString("squelchMode", "off"),
                o.optInt("squelchDb", -150), true);
    }

    private static JSONObject toJson(Preset p) {
        try {
            JSONObject o = new JSONObject();
            o.put("id", p.id);
            o.put("name", p.name);
            o.put("shortName", p.shortName);
            o.put("category", p.category);
            o.put("categoryName", p.categoryName);
            o.put("subcategory", p.subcategory);
            o.put("description", p.description);
            o.put("profile", p.profile);
            o.put("freq", p.freq);
            o.put("mode", p.mode);
            o.put("lowCut", p.lowCut);
            o.put("highCut", p.highCut);
            o.put("squelchMode", p.squelchMode);
            o.put("squelchDb", p.squelchDb);
            o.put("local", true);
            return o;
        } catch (Throwable ignored) {
            return new JSONObject();
        }
    }

    private static JSONArray toArray(List<Preset> presets) {
        JSONArray array = new JSONArray();
        for (Preset preset : presets) array.put(toJson(preset));
        return array;
    }

    private static void write(Context context, Catalog catalog) {
        try {
            JSONObject root = new JSONObject();
            root.put("overrides", toArray(catalog.overrides));
            root.put("custom", toArray(catalog.custom));
            root.put("deleted", new JSONArray(catalog.deleted));
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                    .putString(KEY, root.toString()).apply();
        } catch (Throwable ignored) {}
    }
}
