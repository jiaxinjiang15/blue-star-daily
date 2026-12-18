package com.blue.auto;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** 任务选择与设置项的统一存储。 */
public final class AppConfig {
    private static final String PREFS = "blue_config";

    public static final String[] BASE_QUESTS = {"银光闪闪", "结晶萃取", "千锤百炼"};
    public static final String[] WEAPON_QUESTS = {
            "苍雷之卫", "烈炎之佑", "常青之庇", "湍流之守", "丘薮之睡",
            "长风之护", "厚岩之盾", "严冬之屏", "日月之捍", "急炽之御"
    };
    public static final String[] TASK_LABELS = {"家园收取", "买菜", "种菜", "清体力", "游记手册", "日常活跃"};
    /** 商店里能买到的种子：作物在前，果树种子固定在最后。 */
    public static final String[] SEED_OPTIONS = {
            "月麻种子", "金麦种子", "新月薯种子", "丰盈玉米种子", "脆心红萝种子",
            "红茄种子", "糖心包菜种子", "狼椒种子", "水灵瓜种子", "金沙南瓜种子",
            "派派种子", "云棉种子", "因子果树种子", "源脉果树种子", "星语果树种子"
    };
    public static final String[] TREE_SEEDS = {"因子果树种子", "源脉果树种子", "星语果树种子"};

    private static final String K_HOME = "task_home";
    private static final String K_BUY = "task_buy";
    private static final String K_PLANT = "task_plant";
    private static final String K_STAMINA = "task_stamina";
    private static final String K_BASE = "quests_base";
    private static final String K_WEAPON = "quests_weapon";
    private static final String K_PLANT_PRIORITY = "plant_priority";

    private static final String S_CLOSE_SCREEN = "close_screen_when_ready";
    private static final String S_MUTE = "mute_game_on_run";
    private static final String S_THEME = "theme_mode";

    private AppConfig() {}

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    // ---------------- 任务选择 ----------------
    public static boolean home(Context c) { return prefs(c).getBoolean(K_HOME, true); }
    public static boolean buy(Context c) { return prefs(c).getBoolean(K_BUY, true); }
    public static boolean plant(Context c) { return prefs(c).getBoolean(K_PLANT, true); }
    public static boolean stamina(Context c) { return prefs(c).getBoolean(K_STAMINA, true); }

    public static void setHome(Context c, boolean v) { prefs(c).edit().putBoolean(K_HOME, v).apply(); exportTaskConfig(c); }
    public static void setBuy(Context c, boolean v) { prefs(c).edit().putBoolean(K_BUY, v).apply(); exportTaskConfig(c); }
    public static void setPlant(Context c, boolean v) { prefs(c).edit().putBoolean(K_PLANT, v).apply(); exportTaskConfig(c); }
    public static void setStamina(Context c, boolean v) { prefs(c).edit().putBoolean(K_STAMINA, v).apply(); exportTaskConfig(c); }

    private static List<String> parseList(String raw) {
        List<String> out = new ArrayList<>();
        if (raw == null || raw.isEmpty()) return out;
        for (String part : raw.split("\\|")) {
            if (!part.isEmpty() && !out.contains(part)) out.add(part);
        }
        return out;
    }

    public static List<String> baseQuests(Context c) {
        String raw = prefs(c).getString(K_BASE, "结晶萃取");
        List<String> out = new ArrayList<>();
        for (String q : parseList(raw)) {
            for (String known : BASE_QUESTS) {
                if (known.equals(q)) { out.add(q); break; }
            }
        }
        return out;
    }

    public static List<String> weaponQuests(Context c) {
        List<String> out = new ArrayList<>();
        for (String q : parseList(prefs(c).getString(K_WEAPON, ""))) {
            for (String known : WEAPON_QUESTS) {
                if (known.equals(q)) { out.add(q); break; }
            }
        }
        return out;
    }

    public static void setBaseQuests(Context c, Set<String> q) {
        Set<String> ordered = new LinkedHashSet<>();
        for (String known : BASE_QUESTS) if (q.contains(known)) ordered.add(known);
        prefs(c).edit().putString(K_BASE, join(ordered)).apply();
        exportTaskConfig(c);
    }

    public static void setWeaponQuests(Context c, Set<String> q) {
        Set<String> ordered = new LinkedHashSet<>();
        for (String known : WEAPON_QUESTS) if (q.contains(known)) ordered.add(known);
        prefs(c).edit().putString(K_WEAPON, join(ordered)).apply();
        exportTaskConfig(c);
    }

    private static String join(Set<String> values) {
        StringBuilder sb = new StringBuilder();
        for (String v : values) {
            if (sb.length() > 0) sb.append('|');
            sb.append(v);
        }
        return sb.toString();
    }

    public static boolean hasStaminaTargets(Context c) {
        return !baseQuests(c).isEmpty() || !weaponQuests(c).isEmpty();
    }

    private static boolean isKnownSeed(String name) {
        for (String known : SEED_OPTIONS) if (known.equals(name)) return true;
        return false;
    }

    public static boolean isTreeSeed(String name) {
        for (String known : TREE_SEEDS) if (known.equals(name)) return true;
        return false;
    }

    /** 优先顺序：完全按用户勾选/调整后的顺序，果树也可以排到前面。 */
    public static List<String> normalizePriority(List<String> input) {
        List<String> out = new ArrayList<>();
        for (String name : input) {
            if (name == null || !isKnownSeed(name)) continue;
            if (!out.contains(name)) out.add(name);
        }
        return out;
    }

    public static List<String> plantPriority(Context c) {
        SharedPreferences sp = prefs(c);
        if (!sp.contains(K_PLANT_PRIORITY)) {
            return normalizePriority(java.util.Collections.singletonList("月麻种子"));
        }
        return normalizePriority(parseList(sp.getString(K_PLANT_PRIORITY, "")));
    }

    public static void setPlantPriority(Context c, List<String> values) {
        List<String> normalized = normalizePriority(values);
        prefs(c).edit().putString(K_PLANT_PRIORITY, join(new LinkedHashSet<>(normalized))).apply();
        exportTaskConfig(c);
    }

    /** 给 Python 读取的 task_config.json。 */
    public static void exportTaskConfig(Context c) {
        try {
            JSONObject root = new JSONObject();
            root.put("home", home(c));
            root.put("buy", buy(c));
            root.put("plant", plant(c));
            root.put("stamina", stamina(c));
            JSONArray base = new JSONArray();
            for (String q : baseQuests(c)) base.put(q);
            JSONArray weapon = new JSONArray();
            for (String q : weaponQuests(c)) weapon.put(q);
            root.put("base", base);
            root.put("weapon", weapon);
            JSONArray priority = new JSONArray();
            for (String q : plantPriority(c)) priority.put(q);
            root.put("plant_priority", priority);
            File dir = c.getFilesDir();
            File tmp = new File(dir, "task_config.json.tmp");
            File out = new File(dir, "task_config.json");
            try (FileOutputStream stream = new FileOutputStream(tmp)) {
                stream.write(root.toString(2).getBytes(StandardCharsets.UTF_8));
            }
            if (!tmp.renameTo(out)) {
                try (FileOutputStream stream = new FileOutputStream(out)) {
                    stream.write(root.toString(2).getBytes(StandardCharsets.UTF_8));
                }
                tmp.delete();
            }
        } catch (Exception ignored) {
        }
    }

    /** 任务页底部 / 运行状态页显示的本轮任务摘要。 */
    public static String taskSummary(Context c) {
        List<String> parts = new ArrayList<>();
        if (home(c)) parts.add("家园收取");
        if (buy(c)) parts.add("买菜");
        if (plant(c)) parts.add("种菜");
        if (stamina(c)) {
            List<String> t = new ArrayList<>();
            for (String q : baseQuests(c)) t.add("基础·" + q);
            for (String q : weaponQuests(c)) t.add("武器·" + q);
            parts.add("清体力" + (t.isEmpty() ? "" : "（" + String.join("、", t) + "）"));
        }
        parts.add("游记手册");
        parts.add("日常活跃");
        return String.join("、", parts);
    }

    // ---------------- 设置 ----------------
    public static boolean closeScreenOnReady(Context c) { return prefs(c).getBoolean(S_CLOSE_SCREEN, false); }
    public static void setCloseScreenOnReady(Context c, boolean v) { prefs(c).edit().putBoolean(S_CLOSE_SCREEN, v).apply(); }

    public static boolean muteGameOnRun(Context c) { return prefs(c).getBoolean(S_MUTE, false); }
    public static void setMuteGameOnRun(Context c, boolean v) { prefs(c).edit().putBoolean(S_MUTE, v).apply(); }

    /** 0 跟随系统，1 浅色，2 深色。 */
    public static int themeMode(Context c) { return prefs(c).getInt(S_THEME, 0); }
    public static void setThemeMode(Context c, int v) { prefs(c).edit().putInt(S_THEME, v).apply(); }
}
