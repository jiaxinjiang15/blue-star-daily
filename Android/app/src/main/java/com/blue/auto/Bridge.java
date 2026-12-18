package com.blue.auto;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Build;
import android.os.PowerManager;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;
import android.provider.Settings;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Python、无障碍服务和界面之间唯一的桥。 */
public final class Bridge {
    public static final String GAME_PACKAGE = "com.manjuu.promilia";
    public static final String CHANNEL_RUN = "blue_run";
    public static final String CHANNEL_ATTENTION = "blue_attention";

    private static final int MAX_LOGS = 400;
    private static final List<String> LOGS = Collections.synchronizedList(new ArrayList<String>());
    private static volatile String state = "空闲";
    private static volatile boolean cancelled = false;
    private static volatile boolean running = false;
    private static volatile String phase = "idle";

    private Bridge() {}

    private static Context context() {
        Context c = BlueApp.appContext;
        if (c == null) throw new IllegalStateException("应用尚未启动");
        return c;
    }

    // ---------- 运行状态 ----------
    public static String filesDir() {
        return context().getFilesDir().getAbsolutePath();
    }

    public static String getState() { return state; }
    public static void setState(String value) { state = value == null ? "" : value; }

    public static String getPhase() { return phase; }
    public static void setPhase(String value) { phase = value == null ? "idle" : value; }

    public static boolean isCancelled() { return cancelled; }
    public static void resetCancel() { cancelled = false; }
    public static void cancel() { cancelled = true; }

    public static boolean isRunning() { return running; }
    public static void setRunning(boolean value) { running = value; }

    public static void addLog(String line) {
        if (line == null) return;
        synchronized (LOGS) {
            LOGS.add(line);
            while (LOGS.size() > MAX_LOGS) LOGS.remove(0);
        }
        Log.i("BlueBot", line);
    }

    public static String getLogsText() {
        synchronized (LOGS) {
            StringBuilder sb = new StringBuilder();
            for (String line : LOGS) sb.append(line).append('\n');
            return sb.toString();
        }
    }

    public static void clearLogs() {
        synchronized (LOGS) { LOGS.clear(); }
    }

    // ---------- 设备控制 ----------
    public static boolean serviceReady() {
        if (VirtualDisplayManager.isEnabled()) return VirtualDisplayManager.isServiceReady();
        return BlueAccessibilityService.getInstance() != null;
    }

    public static boolean accessibilityReady() {
        return BlueAccessibilityService.getInstance() != null;
    }

    public static String captureToFile() {
        if (VirtualDisplayManager.isEnabled()) return VirtualDisplayManager.captureToFile();
        BlueAccessibilityService service = BlueAccessibilityService.getInstance();
        if (service == null) throw new IllegalStateException("无障碍服务未开启");
        Bitmap bitmap = service.captureBlocking();
        File out = new File(context().getFilesDir(), "screen.png");
        try (FileOutputStream stream = new FileOutputStream(out)) {
            if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)) {
                throw new RuntimeException("保存截图失败");
            }
        } catch (Exception e) {
            throw new RuntimeException("保存截图失败: " + e.getMessage(), e);
        } finally {
            bitmap.recycle();
        }
        return out.getAbsolutePath();
    }

    public static void tap(int x, int y) {
        if (VirtualDisplayManager.isEnabled()) {
            VirtualDisplayManager.tap(x, y);
            return;
        }
        BlueAccessibilityService service = requireService();
        if (!service.tapBlocking(x, y)) throw new RuntimeException("点击手势未被系统接受");
    }

    public static void swipe(int x1, int y1, int x2, int y2, int durationMs) {
        if (VirtualDisplayManager.isEnabled()) {
            VirtualDisplayManager.swipe(x1, y1, x2, y2, durationMs);
            return;
        }
        BlueAccessibilityService service = requireService();
        if (!service.swipeBlocking(x1, y1, x2, y2, durationMs)) {
            throw new RuntimeException("滑动手势未被系统接受");
        }
    }

    public static void longPressDrag(int x1, int y1, int x2, int y2, int holdMs, int moveMs) {
        if (VirtualDisplayManager.isEnabled()) {
            VirtualDisplayManager.longPressDrag(x1, y1, x2, y2, holdMs, moveMs);
            return;
        }
        BlueAccessibilityService service = requireService();
        if (!service.longPressDragBlocking(x1, y1, x2, y2, holdMs, moveMs)) {
            throw new RuntimeException("长按拖动手势未被系统接受");
        }
    }

    public static void back() {
        if (VirtualDisplayManager.isEnabled()) {
            VirtualDisplayManager.back();
            return;
        }
        BlueAccessibilityService service = requireService();
        if (!service.backBlocking()) throw new RuntimeException("返回动作未被系统接受");
    }

    private static BlueAccessibilityService requireService() {
        BlueAccessibilityService service = BlueAccessibilityService.getInstance();
        if (service == null) throw new IllegalStateException("无障碍服务未开启");
        return service;
    }

    public static boolean isGameForeground() {
        if (VirtualDisplayManager.isEnabled()) return VirtualDisplayManager.isGameForeground();
        BlueAccessibilityService service = BlueAccessibilityService.getInstance();
        return service != null && service.isGameForeground();
    }

    public static String currentPackage() {
        if (VirtualDisplayManager.isEnabled()) return GAME_PACKAGE;
        BlueAccessibilityService service = BlueAccessibilityService.getInstance();
        return service == null ? "" : service.currentForegroundPackage();
    }

    @SuppressWarnings("deprecation")
    public static boolean launchGame() {
        if (VirtualDisplayManager.isEnabled()) return VirtualDisplayManager.launchGame();
        Context c = context();
        Intent launch = c.getPackageManager().getLaunchIntentForPackage(GAME_PACKAGE);
        if (launch == null) return false;
        try {
            PowerManager power = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
            if (power != null) {
                PowerManager.WakeLock wake = power.newWakeLock(
                        PowerManager.SCREEN_BRIGHT_WAKE_LOCK | PowerManager.ACQUIRE_CAUSES_WAKEUP,
                        "blue:launch");
                wake.acquire(5000);
                wake.release();
            }
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            c.startActivity(launch);
            return true;
        } catch (Exception e) {
            Log.w("BlueBot", "启动游戏失败", e);
            return false;
        }
    }

    // ---------- 通知 ----------
    /** Python 检测到游戏进入可操作界面时调用。 */
    public static void onGameReady() {
        phase = "run";
        try {
            if (VirtualDisplayManager.isEnabled()
                    && AppConfig.closeScreenOnReady(BlueApp.appContext)) {
                VirtualDisplayManager.screenOff();
            }
        } catch (Throwable ignored) {
        }
    }

    public static void onRunFinished() {
        if (VirtualDisplayManager.isEnabled()) VirtualDisplayManager.releaseDisplay();
        try {
            VirtualDisplayManager.screenOnIfNeeded();
        } catch (Throwable ignored) {
        }
    }

    public static void createChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        NotificationManager manager =
                (NotificationManager) context().getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) return;

        NotificationChannel run = new NotificationChannel(
                CHANNEL_RUN, "蓝色运行状态", NotificationManager.IMPORTANCE_LOW);
        run.setDescription("自动任务运行时的常驻通知");
        run.enableVibration(false);
        run.setSound(null, null);
        manager.createNotificationChannel(run);

        NotificationChannel attention = new NotificationChannel(
                CHANNEL_ATTENTION, "蓝色需要接管", NotificationManager.IMPORTANCE_HIGH);
        attention.setDescription("任务失败或需要人工处理时的通知");
        attention.enableVibration(false);
        manager.createNotificationChannel(attention);
    }

    public static Notification buildRunNotification(String text) {
        createChannels();
        Context c = context();
        Intent open = new Intent(c, MainActivity.class);
        open.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pending = PendingIntent.getActivity(
                c, 2, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Intent stop = new Intent(c, BotService.class);
        stop.setAction(BotService.ACTION_STOP);
        PendingIntent stopPending = PendingIntent.getService(
                c, 5, stop, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(c, CHANNEL_RUN)
                .setSmallIcon(R.drawable.ic_stat_blue)
                .setContentTitle("蓝色正在运行")
                .setContentText(text == null ? "自动日常进行中" : text)
                .setContentIntent(pending)
                .addAction(R.drawable.ic_stat_blue, "停止", stopPending)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .build();
    }

    /** 只有在需要人工接管时震动，成功和普通完成不震动。 */
    @SuppressWarnings("deprecation")
    public static void vibrateForAttention() {
        try {
            Context c = context();
            Vibrator vibrator;
            if (Build.VERSION.SDK_INT >= 31) {
                VibratorManager manager = (VibratorManager)
                        c.getSystemService(Context.VIBRATOR_MANAGER_SERVICE);
                vibrator = manager == null ? null : manager.getDefaultVibrator();
            } else {
                vibrator = (Vibrator) c.getSystemService(Context.VIBRATOR_SERVICE);
            }
            if (vibrator == null || !vibrator.hasVibrator()) return;
            long[] pattern = {0, 320, 180, 320, 180, 600};
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createWaveform(pattern, -1));
            } else {
                vibrator.vibrate(pattern, -1);
            }
        } catch (Exception e) {
            Log.w("BlueBot", "接管震动失败", e);
        }
    }

    /** 全部任务完成时的两下短震动，和失败/接管的长震动区分开。 */
    @SuppressWarnings("deprecation")
    public static void vibrateForDone() {
        try {
            Context c = context();
            Vibrator vibrator;
            if (Build.VERSION.SDK_INT >= 31) {
                VibratorManager manager = (VibratorManager)
                        c.getSystemService(Context.VIBRATOR_MANAGER_SERVICE);
                vibrator = manager == null ? null : manager.getDefaultVibrator();
            } else {
                vibrator = (Vibrator) c.getSystemService(Context.VIBRATOR_SERVICE);
            }
            if (vibrator == null || !vibrator.hasVibrator()) return;
            long[] pattern = {0, 180, 120, 180};
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createWaveform(pattern, -1));
            } else {
                vibrator.vibrate(pattern, -1);
            }
        } catch (Exception e) {
            Log.w("BlueBot", "完成震动失败", e);
        }
    }

    public static void notify(String title, String text) {
        vibrateForAttention();
        createChannels();
        Context c = context();
        int id = (int) (System.currentTimeMillis() % 100000) + 1000;
        Intent open = new Intent(c, MainActivity.class);
        open.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pending = PendingIntent.getActivity(
                c, 3, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = new Notification.Builder(c, CHANNEL_ATTENTION)
                .setSmallIcon(R.drawable.ic_stat_blue)
                .setContentTitle(title == null ? "蓝色" : title)
                .setContentText(text == null ? "" : text)
                .setStyle(new Notification.BigTextStyle().bigText(text == null ? "" : text))
                .setAutoCancel(true)
                .setContentIntent(pending);
        NotificationManager manager =
                (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager != null) manager.notify(id, builder.build());
    }

    public static void notifyDone(String title, String text) {
        vibrateForDone();
        createChannels();
        Context c = context();
        Intent open = new Intent(c, MainActivity.class);
        open.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pending = PendingIntent.getActivity(
                c, 4, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification notification = new Notification.Builder(c, CHANNEL_RUN)
                .setSmallIcon(R.drawable.ic_stat_blue)
                .setContentTitle(title == null ? "蓝色 · 今日完成" : title)
                .setContentText(text == null ? "今天的自动日常已经完成" : text)
                .setStyle(new Notification.BigTextStyle().bigText(text == null ? "" : text))
                .setAutoCancel(true)
                .setContentIntent(pending)
                .build();
        NotificationManager manager =
                (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager != null) manager.notify(2001, notification);
    }

    public static void openAccessibilitySettings() {
        Context c = context();
        Intent intent = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        c.startActivity(intent);
    }
}
