package com.blue.auto;

import android.app.Notification;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.util.Log;

import com.chaquo.python.PyObject;
import com.chaquo.python.Python;
import com.chaquo.python.android.AndroidPlatform;

/** 在后台线程里跑 Python 自动任务。 */
public class BotService extends Service {
    private static final String TAG = "BlueBot";
    public static final String ACTION_STOP = "com.blue.auto.STOP";
    public static final String EXTRA_TASKS = "tasks";
    public static final String EXTRA_SOURCE = "source";

    private volatile boolean started = false;
    private PowerManager.WakeLock wakeLock;

    @Override
    public void onCreate() {
        super.onCreate();
        Bridge.createChannels();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            Bridge.cancel();
            Bridge.addLog("已请求停止当前任务");
            return START_NOT_STICKY;
        }
        if (started) return START_NOT_STICKY;
        started = true;
        Bridge.setRunning(true);
        Bridge.resetCancel();
        String tasks = intent == null ? null : intent.getStringExtra(EXTRA_TASKS);
        Bridge.setPendingTasks(tasks == null ? "" : tasks);
        startForegroundNow();

        final PowerManager power = (PowerManager) getSystemService(POWER_SERVICE);
        if (power != null) {
            wakeLock = power.newWakeLock(
                    PowerManager.SCREEN_BRIGHT_WAKE_LOCK
                            | PowerManager.ACQUIRE_CAUSES_WAKEUP
                            | PowerManager.ON_AFTER_RELEASE,
                    "blue:automation");
            try {
                wakeLock.acquire(2 * 60 * 60 * 1000L);
            } catch (Exception e) {
                Log.w(TAG, "wake lock failed", e);
            }
        }

        Thread thread = new Thread(new Runnable() {
            @Override
            public void run() {
                runPython();
            }
        }, "blue-python");
        thread.start();
        return START_NOT_STICKY;
    }

    @SuppressWarnings("deprecation")
    private void startForegroundNow() {
        Notification notification = Bridge.buildRunNotification("自动日常进行中");
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(1, notification);
        }
    }

    private void runPython() {
        String result;
        try {
            if (!Python.isStarted()) {
                Python.start(new AndroidPlatform(getApplicationContext()));
            }
            PyObject module = Python.getInstance().getModule("blue_entry");
            PyObject value = module.callAttr("run_all");
            result = value == null ? "" : value.toString();
            Bridge.addLog("任务结束: " + result);
        } catch (Throwable error) {
            String detail = Log.getStackTraceString(error);
            Bridge.addLog("运行异常: " + detail);
            Bridge.setState("运行出错，需要接管");
            Bridge.notify("蓝色 · 自动任务出错", "自动任务意外停止，需要你打开蓝色查看并接管。\n" + error.getMessage());
            result = "error";
        } finally {
            Bridge.setRunning(false);
            if (wakeLock != null) {
                try {
                    if (wakeLock.isHeld()) wakeLock.release();
                } catch (Exception ignored) {
                }
                wakeLock = null;
            }
            try {
                stopForeground(STOP_FOREGROUND_REMOVE);
            } catch (Exception ignored) {
            }
            stopSelf();
        }
        Log.i(TAG, "python finished: " + result);
    }

    @Override
    public void onDestroy() {
        if (wakeLock != null) {
            try {
                if (wakeLock.isHeld()) wakeLock.release();
            } catch (Exception ignored) {
            }
            wakeLock = null;
        }
        Bridge.setRunning(false);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
