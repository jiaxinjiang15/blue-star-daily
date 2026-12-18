package com.blue.auto;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** 「排班」：按星期几 + 时间自动运行选中的任务，仿三月七小助手的定时计划。 */
public final class ScheduleManager {
    public static final String ACTION_FIRE = "com.blue.auto.SCHEDULE_FIRE";
    public static final int REQUEST_CODE = 7301;
    public static final String[] TASK_IDS = {"home", "seeds", "stamina", "handbook", "activity"};
    public static final String[] TASK_TITLES = {"家园领取", "种子购买/排序", "清体力", "游记手册", "日常活跃"};
    public static final String[] WEEKDAY_FULL = {"周一", "周二", "周三", "周四", "周五", "周六", "周日"};

    private static final String PREFS = "blue_schedules";
    private static final String KEY = "items";

    public static class Item {
        public String id = UUID.randomUUID().toString();
        public boolean enabled = true;
        public int hour = 4;
        public int minute = 10;
        public boolean[] weekdays = {true, true, true, true, true, true, true};
        public String name = "日常";
        public List<String> tasks = new ArrayList<>();

        public Item copy() {
            Item c = new Item();
            c.id = id;
            c.enabled = enabled;
            c.hour = hour;
            c.minute = minute;
            c.weekdays = weekdays.clone();
            c.name = name;
            c.tasks = new ArrayList<>(tasks);
            return c;
        }
    }

    private ScheduleManager() {}

    public static List<Item> load(Context c) {
        List<Item> out = new ArrayList<>();
        try {
            SharedPreferences sp = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            JSONArray arr = new JSONArray(sp.getString(KEY, "[]"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                Item it = new Item();
                it.id = o.optString("id", UUID.randomUUID().toString());
                it.enabled = o.optBoolean("enabled", true);
                it.hour = Math.max(0, Math.min(23, o.optInt("hour", 4)));
                it.minute = Math.max(0, Math.min(59, o.optInt("minute", 10)));
                boolean[] w = new boolean[7];
                JSONArray wd = o.optJSONArray("weekdays");
                if (wd != null) {
                    for (int j = 0; j < 7; j++) w[j] = wd.optBoolean(j, false);
                } else {
                    for (int j = 0; j < 7; j++) w[j] = true;
                }
                it.weekdays = w;
                it.name = o.optString("name", "日常");
                JSONArray ts = o.optJSONArray("tasks");
                if (ts != null) {
                    for (int j = 0; j < ts.length(); j++) {
                        String t = ts.optString(j, "");
                        if (contains(TASK_IDS, t) && !it.tasks.contains(t)) it.tasks.add(t);
                    }
                }
                if (it.tasks.isEmpty()) for (String t : TASK_IDS) it.tasks.add(t);
                out.add(it);
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    public static void save(Context c, List<Item> list) {
        JSONArray arr = new JSONArray();
        for (Item it : list) {
            try {
                JSONObject o = new JSONObject();
                o.put("id", it.id);
                o.put("enabled", it.enabled);
                o.put("hour", it.hour);
                o.put("minute", it.minute);
                JSONArray wd = new JSONArray();
                for (boolean b : it.weekdays) wd.put(b);
                o.put("weekdays", wd);
                o.put("name", it.name);
                JSONArray ts = new JSONArray();
                for (String t : orderedTasks(it)) ts.put(t);
                o.put("tasks", ts);
                arr.put(o);
            } catch (Exception ignored) {
            }
        }
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(KEY, arr.toString()).apply();
    }

    public static boolean contains(String[] values, String value) {
        if (value == null) return false;
        for (String v : values) if (v.equals(value)) return true;
        return false;
    }

    public static List<String> orderedTasks(Item it) {
        List<String> out = new ArrayList<>();
        for (String t : TASK_IDS) if (it.tasks.contains(t)) out.add(t);
        if (out.isEmpty()) for (String t : TASK_IDS) out.add(t);
        return out;
    }

    public static String tasksCsv(Item it) {
        StringBuilder sb = new StringBuilder();
        for (String t : orderedTasks(it)) {
            if (sb.length() > 0) sb.append(',');
            sb.append(t);
        }
        return sb.toString();
    }

    public static String tasksText(Item it) {
        List<String> ts = orderedTasks(it);
        if (ts.size() == TASK_IDS.length) return "日常（全部）";
        StringBuilder sb = new StringBuilder();
        for (String t : ts) {
            if (sb.length() > 0) sb.append('、');
            for (int i = 0; i < TASK_IDS.length; i++) {
                if (TASK_IDS[i].equals(t)) sb.append(TASK_TITLES[i]);
            }
        }
        return sb.toString();
    }

    public static String timeText(Item it) {
        return String.format(Locale.US, "%02d:%02d", it.hour, it.minute);
    }

    public static String weekdayText(Item it) {
        int count = 0;
        for (boolean b : it.weekdays) if (b) count++;
        if (count == 7) return "每天";
        if (count == 0) return "未选择";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 7; i++) {
            if (!it.weekdays[i]) continue;
            if (sb.length() > 0) sb.append('、');
            sb.append(WEEKDAY_FULL[i]);
        }
        return sb.toString();
    }

    public static long nextAt(Item it, long now) {
        Calendar base = Calendar.getInstance();
        base.setTimeInMillis(now);
        for (int d = 0; d <= 7; d++) {
            Calendar c = (Calendar) base.clone();
            c.add(Calendar.DAY_OF_YEAR, d);
            c.set(Calendar.HOUR_OF_DAY, it.hour);
            c.set(Calendar.MINUTE, it.minute);
            c.set(Calendar.SECOND, 0);
            c.set(Calendar.MILLISECOND, 0);
            int idx = (c.get(Calendar.DAY_OF_WEEK) + 5) % 7;
            if (!it.weekdays[idx]) continue;
            if (c.getTimeInMillis() > now) return c.getTimeInMillis();
        }
        return -1;
    }

    public static String formatWhen(long at, long now) {
        if (at <= 0) return "";
        Calendar a = Calendar.getInstance();
        a.setTimeInMillis(at);
        Calendar n = Calendar.getInstance();
        n.setTimeInMillis(now);
        boolean sameDay = a.get(Calendar.YEAR) == n.get(Calendar.YEAR)
                && a.get(Calendar.DAY_OF_YEAR) == n.get(Calendar.DAY_OF_YEAR);
        Calendar t = (Calendar) n.clone();
        t.add(Calendar.DAY_OF_YEAR, 1);
        boolean tomorrow = a.get(Calendar.YEAR) == t.get(Calendar.YEAR)
                && a.get(Calendar.DAY_OF_YEAR) == t.get(Calendar.DAY_OF_YEAR);
        String clock = String.format(Locale.US, "%02d:%02d",
                a.get(Calendar.HOUR_OF_DAY), a.get(Calendar.MINUTE));
        if (sameDay) return "今天 " + clock;
        if (tomorrow) return "明天 " + clock;
        return new SimpleDateFormat("MM-dd HH:mm", Locale.US).format(new Date(at));
    }

    public static String nextSummary(Context c) {
        List<Item> list = load(c);
        long now = System.currentTimeMillis();
        Item best = null;
        long bestAt = Long.MAX_VALUE;
        for (Item it : list) {
            if (!it.enabled) continue;
            long at = nextAt(it, now);
            if (at > 0 && at < bestAt) {
                bestAt = at;
                best = it;
            }
        }
        if (best == null) return "还没有启用的排班";
        return formatWhen(bestAt, now) + " · " + best.name;
    }

    /** 同一时间且星期有重叠的排班不允许并存（和三月七的排班一样检查）。 */
    public static Item conflict(List<Item> list, Item candidate) {
        for (Item it : list) {
            if (it.id.equals(candidate.id)) continue;
            if (it.hour != candidate.hour || it.minute != candidate.minute) continue;
            for (int i = 0; i < 7; i++) {
                if (it.weekdays[i] && candidate.weekdays[i]) return it;
            }
        }
        return null;
    }

    public static boolean canExact(Context c) {
        if (Build.VERSION.SDK_INT < 31) return true;
        try {
            AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
            return am != null && am.canScheduleExactAlarms();
        } catch (Exception e) {
            return false;
        }
    }

    public static void rescheduleAll(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        cancelAlarm(c, am);
        List<Item> list = load(c);
        long now = System.currentTimeMillis();
        Item best = null;
        long bestAt = Long.MAX_VALUE;
        for (Item it : list) {
            if (!it.enabled) continue;
            long at = nextAt(it, now);
            if (at > 0 && at < bestAt) {
                bestAt = at;
                best = it;
            }
        }
        if (best == null) return;
        Intent intent = new Intent(c, ScheduleReceiver.class);
        intent.setAction(ACTION_FIRE);
        intent.putExtra("id", best.id);
        intent.putExtra("at", bestAt);
        PendingIntent pi = PendingIntent.getBroadcast(
                c, REQUEST_CODE, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        try {
            if (canExact(c)) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, bestAt, pi);
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, bestAt, pi);
            }
        } catch (SecurityException e) {
            // 精确闹钟权限没了也不要直接崩，退回非精确闹钟（最多延迟一会儿）
            try {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, bestAt, pi);
            } catch (Exception ignored) {
            }
        } catch (Exception ignored) {
        }
    }

    private static void cancelAlarm(Context c, AlarmManager am) {
        Intent intent = new Intent(c, ScheduleReceiver.class);
        intent.setAction(ACTION_FIRE);
        PendingIntent pi = PendingIntent.getBroadcast(
                c, REQUEST_CODE, intent, PendingIntent.FLAG_NO_CREATE | PendingIntent.FLAG_IMMUTABLE);
        if (pi != null) {
            try {
                am.cancel(pi);
            } catch (Exception ignored) {
            }
            pi.cancel();
        }
    }

    /** 由 ScheduleReceiver 在后台线程调用：真正启动一次排班任务。 */
    public static void fire(Context c, String id, long at) {
        List<Item> list = load(c);
        Item schedule = null;
        for (Item it : list) {
            if (it.id.equals(id)) {
                schedule = it;
                break;
            }
        }
        if (schedule == null || !schedule.enabled) {
            rescheduleAll(c);
            return;
        }
        long now = System.currentTimeMillis();
        if (at <= 0 || now - at > 10 * 60 * 1000L) {
            Bridge.addLog("排班「" + schedule.name + "」的触发时间已经过去，跳过");
            rescheduleAll(c);
            return;
        }
        if (Bridge.isRunning()) {
            Bridge.addLog("排班到点：" + schedule.name + "，但已有任务在运行，本次跳过");
            Bridge.notify("蓝色 · 排班跳过", "到点的排班「" + schedule.name + "」因为已有任务在运行被跳过。");
            rescheduleAll(c);
            return;
        }
        // 进程可能刚被闹钟叫醒，等一下无障碍服务连上
        for (int i = 0; i < 30 && !Bridge.serviceReady(); i++) {
            try {
                Thread.sleep(500);
            } catch (InterruptedException e) {
                break;
            }
        }
        if (!Bridge.serviceReady()) {
            Bridge.addLog("排班到点：" + schedule.name + "，但无障碍服务未连接");
            Bridge.notify("蓝色 · 排班未启动", "排班「" + schedule.name + "」到点了，但无障碍服务未连接，请打开蓝色检查。");
            rescheduleAll(c);
            return;
        }
        String csv = tasksCsv(schedule);
        Bridge.clearLogs();
        Bridge.addLog("排班触发：" + schedule.name + "（" + weekdayText(schedule) + " " + timeText(schedule) + "）");
        Bridge.addLog("本次任务：" + tasksText(schedule));
        Bridge.setPendingTasks(csv);
        Bridge.setState("正在启动…");
        Bridge.resetCancel();
        Intent svc = new Intent(c, BotService.class);
        svc.setAction("com.blue.auto.START");
        svc.putExtra(BotService.EXTRA_TASKS, csv);
        svc.putExtra(BotService.EXTRA_SOURCE, "schedule");
        try {
            c.startForegroundService(svc);
        } catch (Throwable t) {
            Bridge.addLog("排班启动服务失败：" + t);
            Bridge.notify("蓝色 · 排班未启动", "排班「" + schedule.name + "」到点了，但系统不允许后台启动自动任务。请打开蓝色查看。");
            rescheduleAll(c);
            return;
        }
        try {
            Bridge.launchGame();
        } catch (Throwable t) {
            Bridge.addLog("排班启动游戏失败：" + t);
        }
        rescheduleAll(c);
    }
}
