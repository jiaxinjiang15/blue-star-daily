package com.blue.auto;

import android.Manifest;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.List;

import org.json.JSONArray;
import org.json.JSONObject;

/** 蓝色：一个按钮开始，一个按钮停止。 */
public class MainActivity extends Activity {
    private static final int REQ_NOTIFICATIONS = 41;
    private static final int BG = 0xFF071424;
    private static final int CARD = 0xFF10233D;
    private static final int CARD_EDGE = 0xFF1D3A5E;
    private static final int TEXT = 0xFFEAF3FF;
    private static final int MUTED = 0xFF92A9C6;
    private static final int ACCENT = 0xFF5AA9FF;
    private static final int ACCENT_DARK = 0xFF0E2340;
    private static final int DANGER = 0xFFE06A6A;

    private TextView stateView;
    private TextView accessibilityView;
    private TextView hintView;
    private TextView scheduleView;
    private Button startButton;
    private Button stopButton;
    private Button permissionButton;
    private Button skipButton;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable refresher = new Runnable() {
        @Override
        public void run() {
            refresh();
            handler.postDelayed(this, 700);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setNavigationBarColor(BG);
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIFICATIONS);
        }
        setContentView(buildUi());
    }

    @Override
    protected void onResume() {
        super.onResume();
        handler.removeCallbacks(refresher);
        handler.post(refresher);
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(refresher);
        super.onPause();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private GradientDrawable box(int color, int radiusDp) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(radiusDp));
        return drawable;
    }

    private GradientDrawable outlined(int fill, int edge, int radiusDp) {
        GradientDrawable drawable = box(fill, radiusDp);
        drawable.setStroke(dp(1), edge);
        return drawable;
    }

    private TextView text(String value, float size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.DEFAULT_BOLD);
        view.setLineSpacing(0, 1.15f);
        return view;
    }

    private LinearLayout.LayoutParams lp(int width, int height) {
        return new LinearLayout.LayoutParams(width, height);
    }

    private LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private LinearLayout card() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(outlined(CARD, CARD_EDGE, 20));
        card.setPadding(dp(18), dp(16), dp(18), dp(16));
        return card;
    }

    private Button button(String label, int fill, int textColor, int edge, boolean outlined) {
        Button button = new Button(this);
        button.setText(label);
        button.setTextSize(16);
        button.setTextColor(textColor);
        button.setAllCaps(false);
        button.setStateListAnimator(null);
        button.setBackground(outlined
                ? outlined(fill, edge, 16)
                : box(fill, 16));
        button.setPadding(dp(12), 0, dp(12), 0);
        button.setMinHeight(dp(50));
        return button;
    }

    private View buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BG);
        scroll.setFillViewport(true);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(26), dp(20), dp(28));
        scroll.addView(root);

        TextView title = text("蓝色", 34, TEXT, true);
        root.addView(title);
        TextView subtitle = text("蓝色星原 · 旅谣 · 自动日常", 14, MUTED, false);
        subtitle.setPadding(0, dp(2), 0, dp(18));
        root.addView(subtitle);

        LinearLayout statusCard = card();
        statusCard.addView(text("当前状态", 13, MUTED, false));
        stateView = text("空闲", 19, TEXT, true);
        stateView.setPadding(0, dp(6), 0, 0);
        statusCard.addView(stateView);
        hintView = text("点开始后，蓝色会自己启动游戏并完成今天的家园、种子、体力、游记手册和日常活跃。", 13, MUTED, false);
        hintView.setPadding(0, dp(8), 0, 0);
        statusCard.addView(hintView);
        root.addView(statusCard, topMargin(dp(12)));

        LinearLayout permissionCard = card();
        permissionCard.addView(text("权限", 13, MUTED, false));
        LinearLayout permissionRow = new LinearLayout(this);
        permissionRow.setOrientation(LinearLayout.HORIZONTAL);
        permissionRow.setGravity(Gravity.CENTER_VERTICAL);
        accessibilityView = text("无障碍服务：检查中", 16, TEXT, true);
        permissionRow.addView(accessibilityView,
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        permissionButton = button("去开启", ACCENT_DARK, ACCENT, ACCENT, true);
        permissionButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Bridge.openAccessibilitySettings();
            }
        });
        permissionRow.addView(permissionButton);
        permissionCard.addView(permissionRow, topMargin(dp(8)));
        TextView permissionHint = text("只用来截取游戏画面和点击，不会读取其他应用的文字内容。", 12, MUTED, false);
        permissionHint.setPadding(0, dp(10), 0, 0);
        permissionCard.addView(permissionHint);
        root.addView(permissionCard, topMargin(dp(12)));

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        startButton = button("开始今日日常", ACCENT, 0xFF061426, ACCENT, false);
        startButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startRun();
            }
        });
        stopButton = button("停止", 0xFF1A2D45, TEXT, 0xFF365574, true);
        stopButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (Bridge.isRunning()) {
                    Bridge.cancel();
                    Bridge.addLog("界面按下了停止");
                    Toast.makeText(MainActivity.this, "已请求停止，当前操作结束后会停下", Toast.LENGTH_SHORT).show();
                }
            }
        });
        actions.addView(startButton, new LinearLayout.LayoutParams(0, dp(52), 1.4f));
        LinearLayout.LayoutParams stopLp = new LinearLayout.LayoutParams(0, dp(52), 0.8f);
        stopLp.leftMargin = dp(12);
        actions.addView(stopButton, stopLp);
        root.addView(actions, topMargin(dp(16)));

        Button logsButton = button("查看运行日志", 0x00000000, MUTED, 0xFF294564, true);
        logsButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showLogs();
            }
        });
        root.addView(logsButton, topMargin(dp(12)));

        skipButton = button("跳过卡住的任务并继续", 0xFF2A2030, 0xFFFFD6A5, 0xFF5D3E2A, true);
        skipButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                skipFailedTask();
            }
        });
        skipButton.setVisibility(View.GONE);
        root.addView(skipButton, topMargin(dp(12)));

        LinearLayout scheduleCard = card();
        scheduleCard.addView(text("排班", 13, MUTED, false));
        scheduleView = text("下次运行：还没有启用的排班", 16, TEXT, true);
        scheduleView.setPadding(0, dp(6), 0, 0);
        scheduleCard.addView(scheduleView);
        TextView scheduleHint = text("到点自动启动游戏并运行勾选的任务；可以在「管理排班」里设置时间、星期和任务。", 12, MUTED, false);
        scheduleHint.setPadding(0, dp(8), 0, 0);
        scheduleCard.addView(scheduleHint);
        Button scheduleButton = button("管理排班", ACCENT_DARK, ACCENT, ACCENT, true);
        scheduleButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, ScheduleActivity.class));
            }
        });
        scheduleCard.addView(scheduleButton, topMargin(dp(10)));
        root.addView(scheduleCard, topMargin(dp(12)));

        TextView footer = text("失败会停手并通知；你接管后再按一次开始，已完成的任务会自动跳过。", 12, MUTED, false);
        footer.setPadding(0, dp(16), 0, 0);
        root.addView(footer);
        return scroll;
    }

    private LinearLayout.LayoutParams topMargin(int margin) {
        LinearLayout.LayoutParams params = matchWrap();
        params.topMargin = margin;
        return params;
    }

    private boolean accessibilityEnabled() {
        if (Bridge.serviceReady()) return true;
        try {
            AccessibilityManager manager =
                    (AccessibilityManager) getSystemService(ACCESSIBILITY_SERVICE);
            if (manager == null) return false;
            List<AccessibilityServiceInfo> enabled =
                    manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK);
            for (AccessibilityServiceInfo info : enabled) {
                if (info.getResolveInfo() == null || info.getResolveInfo().serviceInfo == null) continue;
                String pkg = info.getResolveInfo().serviceInfo.packageName;
                String name = info.getResolveInfo().serviceInfo.name;
                if (getPackageName().equals(pkg) && name != null && name.endsWith("BlueAccessibilityService")) {
                    return true;
                }
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    private boolean gameInstalled() {
        try {
            getPackageManager().getPackageInfo(Bridge.GAME_PACKAGE, 0);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private void startRun() {
        startRun(null);
    }

    private void startRun(String prelude) {
        if (Bridge.isRunning()) return;
        if (!accessibilityEnabled()) {
            Toast.makeText(this, "请先开启「蓝色」的无障碍服务", Toast.LENGTH_LONG).show();
            Bridge.openAccessibilitySettings();
            return;
        }
        if (!Bridge.serviceReady()) {
            Toast.makeText(this, "无障碍已经开启，正在等服务连接，请再点一次", Toast.LENGTH_LONG).show();
            return;
        }
        if (!gameInstalled()) {
            Toast.makeText(this, "没有找到游戏「蓝色星原：旅谣」", Toast.LENGTH_LONG).show();
            return;
        }
        Bridge.clearLogs();
        Bridge.addLog(prelude == null ? "开始今日日常" : prelude);
        Bridge.setPendingTasks("");
        Bridge.setState("正在启动…");
        Bridge.resetCancel();
        Intent intent = new Intent(this, BotService.class);
        intent.setAction("com.blue.auto.START");
        startForegroundService(intent);
        // 趁界面还在前台先把游戏拉到前台，避免后台启动 Activity 的限制。
        Bridge.launchGame();
    }

    private String taskLabel(String id) {
        if ("home".equals(id)) return "家园领取";
        if ("seeds".equals(id)) return "种子购买/排序";
        if ("stamina".equals(id)) return "清体力";
        if ("handbook".equals(id)) return "游记手册";
        if ("activity".equals(id)) return "日常活跃";
        return id;
    }

    private File stateFile() {
        return new File(getFilesDir(), "promilia_state.json");
    }

    private JSONObject readState() {
        try {
            File file = stateFile();
            if (!file.isFile()) return null;
            return new JSONObject(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
        } catch (Exception e) {
            return null;
        }
    }

    private String failedTask() {
        JSONObject state = readState();
        if (state == null) return null;
        if (!"failed".equals(state.optString("status", ""))) return null;
        String task = state.optString("current_task", "");
        return task == null || task.isEmpty() || "null".equals(task) ? null : task;
    }

    private void skipFailedTask() {
        String task = failedTask();
        if (task == null) {
            Toast.makeText(this, "现在没有卡住的任务可以跳过", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            JSONObject state = readState();
            if (state == null) throw new IllegalStateException("进度文件不存在");
            JSONArray completed = state.optJSONArray("completed");
            if (completed == null) completed = new JSONArray();
            boolean found = false;
            for (int i = 0; i < completed.length(); i++) {
                if (task.equals(completed.optString(i))) {
                    found = true;
                    break;
                }
            }
            if (!found) completed.put(task);
            state.put("completed", completed);
            state.put("current_task", JSONObject.NULL);
            state.put("current_step", "");
            state.put("status", "idle");
            state.put("failure", "");
            File tmp = new File(getFilesDir(), "promilia_state.json.tmp");
            Files.write(tmp.toPath(), state.toString(2).getBytes(StandardCharsets.UTF_8));
            try {
                Files.move(tmp.toPath(), stateFile().toPath(),
                        StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (Exception atomicError) {
                Files.move(tmp.toPath(), stateFile().toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
            startRun("已跳过卡住的任务「" + taskLabel(task) + "」，继续做剩下的");
        } catch (Exception e) {
            Toast.makeText(this, "跳过失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void refresh() {
        boolean enabled = accessibilityEnabled();
        boolean ready = Bridge.serviceReady();
        if (enabled && ready) {
            accessibilityView.setText("无障碍服务：已开启");
            accessibilityView.setTextColor(0xFF7ED6A5);
            permissionButton.setText("已开启");
            permissionButton.setEnabled(false);
            permissionButton.setAlpha(0.65f);
        } else if (enabled) {
            accessibilityView.setText("无障碍服务：等待连接");
            accessibilityView.setTextColor(ACCENT);
            permissionButton.setText("重开设置");
            permissionButton.setEnabled(true);
            permissionButton.setAlpha(1f);
        } else {
            accessibilityView.setText("无障碍服务：未开启");
            accessibilityView.setTextColor(DANGER);
            permissionButton.setText("去开启");
            permissionButton.setEnabled(true);
            permissionButton.setAlpha(1f);
        }

        boolean running = Bridge.isRunning();
        String state = Bridge.getState();
        boolean canSkip = !running && failedTask() != null;
        skipButton.setVisibility(canSkip ? View.VISIBLE : View.GONE);
        stateView.setText(state != null && state.length() > 0 ? state : "空闲");
        startButton.setEnabled(!running);
        startButton.setAlpha(running ? 0.55f : 1f);
        stopButton.setEnabled(running);
        stopButton.setAlpha(running ? 1f : 0.45f);
        if (running) {
            startButton.setText("正在运行…");
            hintView.setText("请让手机停在游戏画面，不要手动操作；需要中断可点停止。");
        } else if (state != null && (state.contains("接管") || state.contains("失败"))) {
            startButton.setText("继续未完成任务");
            hintView.setText("你处理完以后点「继续未完成任务」，蓝色会从断点接着做。");
        } else if (state != null && state.contains("完成")) {
            startButton.setText("再检查一次");
            hintView.setText("今天已经完成过了。再点一次只会快速核对，不会重复操作。");
        } else {
            startButton.setText("开始今日日常");
            hintView.setText("点开始后，蓝色会自己启动游戏并完成今天的家园、种子、体力、游记手册和日常活跃。");
        }
        scheduleView.setText("下次运行：" + ScheduleManager.nextSummary(this));
    }

    private void showLogs() {
        String logs = Bridge.getLogsText();
        if (logs == null || logs.trim().isEmpty()) logs = "还没有日志。";
        ScrollView scroll = new ScrollView(this);
        TextView view = text(logs, 12, TEXT, false);
        view.setTypeface(Typeface.MONOSPACE);
        view.setTextIsSelectable(true);
        int pad = dp(18);
        view.setPadding(pad, pad, pad, pad);
        scroll.addView(view);
        new AlertDialog.Builder(this)
                .setTitle("运行日志")
                .setView(scroll)
                .setPositiveButton("关闭", null)
                .show();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_NOTIFICATIONS) {
            // 即使没给通知权限，任务仍然可以手动运行；失败通知会显示在系统里需要权限。
            refresh();
        }
    }
}
