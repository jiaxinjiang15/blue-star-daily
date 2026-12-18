package com.blue.auto;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** 排班到点 / 开机后重新排闹钟。 */
public class ScheduleReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent == null ? "" : intent.getAction();
        if (Intent.ACTION_BOOT_COMPLETED.equals(action)
                || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) {
            ScheduleManager.rescheduleAll(context);
            return;
        }
        if (!ScheduleManager.ACTION_FIRE.equals(action)) return;
        final Context app = context.getApplicationContext();
        final String id = intent.getStringExtra("id");
        final long at = intent.getLongExtra("at", 0L);
        final PendingResult pending = goAsync();
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    ScheduleManager.fire(app, id, at);
                } catch (Throwable t) {
                    try {
                        Bridge.addLog("排班触发异常：" + t);
                        Bridge.notify("蓝色 · 排班出错", "排班触发时出错：" + t.getMessage());
                    } catch (Exception ignored) {
                    }
                } finally {
                    pending.finish();
                }
            }
        }, "blue-schedule").start();
    }
}
