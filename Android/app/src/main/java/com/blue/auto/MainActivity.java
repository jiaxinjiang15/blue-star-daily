package com.blue.auto;

import android.Manifest;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.accessibility.AccessibilityManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.json.JSONArray;
import org.json.JSONObject;

import rikka.shizuku.Shizuku;

/** 蓝色：首页 / 任务 / 日志 / 设置 四个页签 + 运行状态子页。 */
public class MainActivity extends Activity {
    private static final int REQ_NOTIFICATIONS = 41;
    private static final int REQ_SHIZUKU = 42;
    private static final String PROJECT_URL = "https://github.com/jiaxinjiang15/blue-star-daily";
    private static final String RELEASES_URL = PROJECT_URL + "/releases";

    // 浅蓝主题（亮色 / 暗色）
    private static final int[] ICON_BG = {
            0xFFDCEBFF, 0xFFD9F3E6, 0xFFFFE8D2, 0xFFFDE2E2, 0xFFE9E4FF, 0xFFDDF4FB
    };

    private static final class Palette {
        int bg, card, cardEdge, text, muted, accent, accentSoft, divider, danger, success, warn, previewBg, white;

        Palette(int bg, int card, int cardEdge, int text, int muted, int accent, int accentSoft,
                int divider, int danger, int success, int warn, int previewBg) {
            this.bg = bg;
            this.card = card;
            this.cardEdge = cardEdge;
            this.text = text;
            this.muted = muted;
            this.accent = accent;
            this.accentSoft = accentSoft;
            this.divider = divider;
            this.danger = danger;
            this.success = success;
            this.warn = warn;
            this.previewBg = previewBg;
            this.white = 0xFFFFFFFF;
        }
    }

    private static Palette lightPalette() {
        return new Palette(0xFFEAF3FF, 0xFFFFFFFF, 0xFFD3E4F7, 0xFF14304D, 0xFF5C7CA0,
                0xFF2E86E6, 0xFFD8EAFE, 0xFFE3EEF9, 0xFFE06666, 0xFF2E9E6B, 0xFFD98B2B, 0xFF040A14);
    }

    private static Palette darkPalette() {
        return new Palette(0xFF0B1A2B, 0xFF12283E, 0xFF23425F, 0xFFEAF3FF, 0xFF8FB0CF,
                0xFF5AA9FF, 0xFF1B3A5C, 0xFF1E3A55, 0xFFFF8A8A, 0xFF62D29B, 0xFFF0B45A, 0xFF040A14);
    }

    private Palette c;
    private boolean night;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable refresher = new Runnable() {
        @Override
        public void run() {
            refresh();
            handler.postDelayed(this, 700);
        }
    };

    private Shizuku.OnRequestPermissionResultListener shizukuListener;
    private boolean pendingVirtualPermission = false;
    private boolean updatingSwitches = false;
    private long lastBindAttempt = 0;

    // 根布局与页面
    private FrameLayout pageHost;
    private ScrollView homePage, taskPage, logPage, settingsPage, runStatePage;
    private LinearLayout navItems;
    private final TextView[] navIcons = new TextView[4];
    private final TextView[] navLabels = new TextView[4];
    private int currentTab = 0;
    private boolean runStateVisible = false;

    // 首页
    private TextView stateView, hintView, modeSub;
    private ImageView previewView;
    private TextView previewHint;
    private Button startButton, stopButton, skipButton;
    private final ExecutorService previewExecutor = Executors.newSingleThreadExecutor();
    private volatile boolean previewBusy = false;
    private volatile long lastPreviewAt = 0;

    // 任务页
    private Switch swHome, swBuy, swPlant, swStamina;
    private final Map<String, CheckBox> baseBoxes = new LinkedHashMap<>();
    private final Map<String, CheckBox> weaponBoxes = new LinkedHashMap<>();
    private LinearLayout baseList, weaponList;
    private TextView baseSummary, weaponSummary, baseArrow, weaponArrow;
    private boolean baseExpanded = true;
    private boolean weaponExpanded = false;
    private LinearLayout priorityList;
    private TextView prioritySummary, priorityArrow;
    private boolean priorityExpanded = false;
    private final Map<String, CheckBox> priorityBoxes = new LinkedHashMap<>();
    private final Map<String, TextView> priorityUp = new LinkedHashMap<>();
    private final Map<String, TextView> priorityDown = new LinkedHashMap<>();

    // 日志页
    private ScrollView logScroll;
    private TextView logView;
    private String lastLogText = "";

    // 设置页
    private Switch swVirtual, swCloseScreen, swMute;
    private TextView gameClientSub, permSub, virtualSub, runStateSub, notifySub, batterySub;
    private final TextView[] themeOpts = new TextView[3];

    // 运行状态页
    private TextView rsTaskSub, rsChip;
    private final TextView[] rsNum = new TextView[5];
    private final TextView[] rsTitle = new TextView[5];
    private TextView rsVdLabel, rsVdHint, rsPhoneLabel;
    private final TextView[] rsDetailChip = new TextView[5];
    private TextView rsDetailService, rsDetailVd, rsDetailGame, rsDetailPhone, rsDetailPerm;

    // ====================================================================== lifecycle
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        applyTheme();
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIFICATIONS);
        }
        shizukuListener = new Shizuku.OnRequestPermissionResultListener() {
            @Override
            public void onRequestPermissionResult(int requestCode, int grantResult) {
                if (requestCode != REQ_SHIZUKU) return;
                pendingVirtualPermission = false;
                if (grantResult == PackageManager.PERMISSION_GRANTED) {
                    VirtualDisplayManager.setEnabled(true);
                    VirtualDisplayManager.ensureService();
                } else {
                    VirtualDisplayManager.setEnabled(false);
                    Toast.makeText(MainActivity.this, "没有允许 Shizuku 授权，后台虚拟屏没有开启", Toast.LENGTH_LONG).show();
                }
                refresh();
            }
        };
        Shizuku.addRequestPermissionResultListener(shizukuListener);
        AppConfig.exportTaskConfig(this);
        setContentView(buildUi());
        selectTab(0);
    }

    private void applyTheme() {
        int mode = AppConfig.themeMode(this);
        boolean systemNight = (getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        night = mode == 2 || (mode == 0 && systemNight);
        c = night ? darkPalette() : lightPalette();
        getWindow().setStatusBarColor(c.bg);
        getWindow().setNavigationBarColor(c.bg);
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                getWindow().getInsetsController().setSystemBarsAppearance(
                        night ? 0 : android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                                | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
                        android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                                | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
            }
        } catch (Throwable ignored) {
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (VirtualDisplayManager.isEnabled()) VirtualDisplayManager.ensureService();
        handler.removeCallbacks(refresher);
        handler.post(refresher);
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(refresher);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        previewExecutor.shutdownNow();
        if (shizukuListener != null) {
            Shizuku.removeRequestPermissionResultListener(shizukuListener);
        }
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (runStateVisible) {
            selectTab(3);
            return;
        }
        if (currentTab != 0) {
            selectTab(0);
            return;
        }
        super.onBackPressed();
    }

    // ====================================================================== ui helpers
    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private GradientDrawable round(int color, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    private GradientDrawable roundStroke(int color, int radiusDp, int edge) {
        GradientDrawable d = round(color, radiusDp);
        d.setStroke(dp(1), edge);
        return d;
    }

    private TextView tv(String value, float size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.DEFAULT_BOLD);
        view.setLineSpacing(0, 1.18f);
        return view;
    }

    private LinearLayout.LayoutParams lp(int w, int h) {
        return new LinearLayout.LayoutParams(w, h);
    }

    private LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private LinearLayout.LayoutParams topMargin(int margin) {
        LinearLayout.LayoutParams p = matchWrap();
        p.topMargin = dp(margin);
        return p;
    }

    private LinearLayout linear(int orientation) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(orientation);
        return l;
    }

    private LinearLayout card() {
        LinearLayout card = linear(LinearLayout.VERTICAL);
        card.setBackground(roundStroke(c.card, 20, c.cardEdge));
        int pad = dp(16);
        card.setPadding(pad, pad, pad, pad);
        return card;
    }

    private ScrollView newPage() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(c.bg);
        scroll.setClipToPadding(false);
        return scroll;
    }

    private LinearLayout pageRoot() {
        LinearLayout root = linear(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(22), dp(18), dp(28));
        return root;
    }

    private TextView pageTitle(String title, String subtitle) {
        TextView t = tv(title, 28, c.text, true);
        t.setPadding(dp(4), 0, 0, 0);
        return t;
    }

    private TextView sectionHeader(String title) {
        TextView t = tv(title, 13, c.accent, true);
        LinearLayout.LayoutParams p = matchWrap();
        p.topMargin = dp(18);
        p.bottomMargin = dp(8);
        p.leftMargin = dp(4);
        t.setLayoutParams(p);
        return t;
    }

    private void addDivider(LinearLayout parent) {
        View v = new View(this);
        v.setBackgroundColor(c.divider);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1)));
        p.topMargin = dp(2);
        p.bottomMargin = dp(2);
        parent.addView(v, p);
    }

    private Switch makeSwitch(boolean checked, CompoundButton.OnCheckedChangeListener listener) {
        Switch sw = new Switch(this);
        sw.setChecked(checked);
        sw.setShowText(false);
        int[][] states = new int[][]{new int[]{android.R.attr.state_checked}, new int[]{}};
        sw.setThumbTintList(new ColorStateList(states, new int[]{c.accent, c.muted}));
        sw.setTrackTintList(new ColorStateList(states, new int[]{c.accentSoft, c.divider}));
        if (listener != null) sw.setOnCheckedChangeListener(listener);
        return sw;
    }

    private CheckBox makeCheckBox(String label, boolean checked, CompoundButton.OnCheckedChangeListener l) {
        CheckBox cb = new CheckBox(this);
        cb.setText(label);
        cb.setTextSize(15);
        cb.setTextColor(c.text);
        cb.setChecked(checked);
        cb.setPadding(0, dp(4), 0, dp(4));
        int[][] states = new int[][]{new int[]{android.R.attr.state_checked}, new int[]{}};
        cb.setButtonTintList(new ColorStateList(states, new int[]{c.accent, c.muted}));
        if (l != null) cb.setOnCheckedChangeListener(l);
        return cb;
    }

    private static final class Row {
        LinearLayout view;
        TextView title;
        TextView subtitle;
    }

    private Row makeRow(String icon, int iconBg, String title, String subtitle, View right, final Runnable onClick) {
        Row row = new Row();
        row.view = linear(LinearLayout.HORIZONTAL);
        row.view.setGravity(Gravity.CENTER_VERTICAL);
        row.view.setPadding(0, dp(11), 0, dp(11));

        TextView iconView = tv(icon, 19, c.text, false);
        iconView.setGravity(Gravity.CENTER);
        iconView.setBackground(round(iconBg, 20));
        row.view.addView(iconView, new LinearLayout.LayoutParams(dp(40), dp(40)));

        LinearLayout mid = linear(LinearLayout.VERTICAL);
        mid.setPadding(dp(12), 0, dp(8), 0);
        row.view.addView(mid, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.title = tv(title, 16, c.text, true);
        mid.addView(row.title);
        row.subtitle = tv(subtitle, 12, c.muted, false);
        LinearLayout.LayoutParams subLp = matchWrap();
        subLp.topMargin = dp(2);
        mid.addView(row.subtitle, subLp);

        if (right != null) {
            row.view.addView(right);
        } else {
            TextView chevron = tv("›", 24, c.muted, false);
            chevron.setPadding(dp(6), 0, dp(2), 0);
            row.view.addView(chevron);
        }
        if (onClick != null) {
            row.view.setClickable(true);
            row.view.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    onClick.run();
                }
            });
        }
        return row;
    }

    private int iconBg(int idx) {
        return ICON_BG[idx % ICON_BG.length];
    }

    // ====================================================================== ui build
    private View buildUi() {
        LinearLayout root = linear(LinearLayout.VERTICAL);
        root.setBackgroundColor(c.bg);
        root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                int left = 0, top = 0, right = 0, bottom = 0;
                if (Build.VERSION.SDK_INT >= 30) {
                    android.graphics.Insets bars = insets.getInsets(
                            WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                    left = bars.left;
                    top = bars.top;
                    right = bars.right;
                    bottom = bars.bottom;
                }
                v.setPadding(left, top, right, bottom);
                return insets;
            }
        });

        pageHost = new FrameLayout(this);
        LinearLayout.LayoutParams hostLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        root.addView(pageHost, hostLp);

        // ---- 首页 ----
        homePage = newPage();
        LinearLayout homeRoot = pageRoot();
        homePage.addView(homeRoot);
        buildHomePage(homeRoot);
        pageHost.addView(homePage, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // ---- 任务页 ----
        taskPage = newPage();
        LinearLayout taskRoot = pageRoot();
        taskPage.addView(taskRoot);
        buildTaskPage(taskRoot);
        pageHost.addView(taskPage, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // ---- 日志页 ----
        logPage = newPage();
        LinearLayout logRoot = pageRoot();
        logPage.addView(logRoot);
        buildLogPage(logRoot);
        pageHost.addView(logPage, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // ---- 设置页 ----
        settingsPage = newPage();
        LinearLayout settingsRoot = pageRoot();
        settingsPage.addView(settingsRoot);
        buildSettingsPage(settingsRoot);
        pageHost.addView(settingsPage, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // ---- 运行状态子页 ----
        runStatePage = newPage();
        LinearLayout runRoot = pageRoot();
        runStatePage.addView(runRoot);
        buildRunStatePage(runRoot);
        pageHost.addView(runStatePage, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // ---- 底部导航 ----
        View navDivider = new View(this);
        navDivider.setBackgroundColor(c.cardEdge);
        root.addView(navDivider, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));
        LinearLayout navBar = linear(LinearLayout.HORIZONTAL);
        navBar.setBackgroundColor(c.card);
        navBar.setPadding(dp(8), dp(6), dp(8), dp(8));
        String[] icons = {"🏠", "📋", "📄", "⚙"};
        String[] labels = {"首页", "任务", "日志", "设置"};
        for (int i = 0; i < 4; i++) {
            final int index = i;
            LinearLayout item = linear(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER);
            item.setClickable(true);
            item.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    selectTab(index);
                }
            });
            TextView iconView = tv(icons[i], 17, c.muted, false);
            iconView.setGravity(Gravity.CENTER);
            iconView.setPadding(dp(16), dp(4), dp(16), dp(4));
            item.addView(iconView);
            TextView label = tv(labels[i], 11, c.muted, false);
            label.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams labelLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            labelLp.topMargin = dp(2);
            item.addView(label, labelLp);
            navIcons[i] = iconView;
            navLabels[i] = label;
            navBar.addView(item, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        root.addView(navBar, matchWrap());

        return root;
    }

    private void selectTab(int index) {
        currentTab = index;
        runStateVisible = false;
        homePage.setVisibility(index == 0 ? View.VISIBLE : View.GONE);
        taskPage.setVisibility(index == 1 ? View.VISIBLE : View.GONE);
        logPage.setVisibility(index == 2 ? View.VISIBLE : View.GONE);
        settingsPage.setVisibility(index == 3 ? View.VISIBLE : View.GONE);
        runStatePage.setVisibility(View.GONE);
        updateNavStyles();
        refresh();
    }

    private void showRunStatePage() {
        runStateVisible = true;
        homePage.setVisibility(View.GONE);
        taskPage.setVisibility(View.GONE);
        logPage.setVisibility(View.GONE);
        settingsPage.setVisibility(View.GONE);
        runStatePage.setVisibility(View.VISIBLE);
        refresh();
    }

    private void updateNavStyles() {
        for (int i = 0; i < 4; i++) {
            boolean selected = i == currentTab;
            navIcons[i].setBackground(selected ? round(c.accentSoft, 14) : null);
            navIcons[i].setTextColor(selected ? c.accent : c.muted);
            navLabels[i].setTextColor(selected ? c.accent : c.muted);
            navLabels[i].setTypeface(selected ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        }
    }

    // ---------------- 首页 ----------------
    private void buildHomePage(LinearLayout root) {
        root.addView(pageTitle("蓝色", "蓝色星原 · 旅谣 · 自动日常"));
        TextView sub = tv("蓝色星原 · 旅谣 · 自动日常", 13, c.muted, false);
        sub.setPadding(dp(4), dp(2), 0, dp(4));
        root.addView(sub);

        LinearLayout statusCard = card();
        statusCard.addView(tv("当前状态", 12, c.muted, false));
        stateView = tv("空闲", 20, c.text, true);
        stateView.setPadding(0, dp(5), 0, 0);
        statusCard.addView(stateView);
        hintView = tv("点开始后，蓝色会自己启动游戏并完成选中的任务。", 12, c.muted, false);
        hintView.setPadding(0, dp(6), 0, 0);
        statusCard.addView(hintView);
        root.addView(statusCard, topMargin(12));

        LinearLayout actions = linear(LinearLayout.HORIZONTAL);
        startButton = new Button(this);
        startButton.setText("开始今日日常");
        startButton.setTextSize(16);
        startButton.setTextColor(c.white);
        startButton.setAllCaps(false);
        startButton.setStateListAnimator(null);
        startButton.setBackground(round(c.accent, 16));
        startButton.setMinHeight(dp(50));
        startButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startRun();
            }
        });
        stopButton = new Button(this);
        stopButton.setText("停止");
        stopButton.setTextSize(16);
        stopButton.setTextColor(c.text);
        stopButton.setAllCaps(false);
        stopButton.setStateListAnimator(null);
        stopButton.setBackground(roundStroke(c.card, 16, c.cardEdge));
        stopButton.setMinHeight(dp(50));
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
        root.addView(actions, topMargin(14));

        skipButton = new Button(this);
        skipButton.setText("跳过卡住的任务并继续");
        skipButton.setTextSize(14);
        skipButton.setTextColor(c.warn);
        skipButton.setAllCaps(false);
        skipButton.setStateListAnimator(null);
        skipButton.setBackground(roundStroke(c.card, 14, c.cardEdge));
        skipButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                skipFailedTask();
            }
        });
        skipButton.setVisibility(View.GONE);
        root.addView(skipButton, topMargin(10));

        // 虚拟屏预览
        LinearLayout previewCard = card();
        previewCard.addView(tv("虚拟屏画面", 12, c.muted, false));
        previewView = new ImageView(this);
        previewView.setAdjustViewBounds(true);
        previewView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        previewView.setBackgroundColor(c.previewBg);
        int previewHeight = Math.round(
                (getResources().getDisplayMetrics().widthPixels - dp(80)) * 1260f / 2800f);
        LinearLayout.LayoutParams previewLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(previewHeight, dp(120)));
        previewLp.topMargin = dp(8);
        previewCard.addView(previewView, previewLp);
        previewHint = tv("虚拟屏未运行。开始后这里会显示虚拟屏里的游戏画面。", 12, c.muted, false);
        previewHint.setPadding(0, dp(8), 0, 0);
        previewCard.addView(previewHint);
        root.addView(previewCard, topMargin(12));

        // 运行方式快捷入口
        Row modeRow = makeRow("🛡", iconBg(1), "运行方式", "检查中…", null, new Runnable() {
            @Override
            public void run() {
                selectTab(3);
            }
        });
        modeSub = modeRow.subtitle;
        LinearLayout modeCard = card();
        modeCard.addView(modeRow.view);
        root.addView(modeCard, topMargin(12));

        TextView tip = tv("任务运行期间建议保持「蓝色」在前台或允许后台运行；需要在后台虚拟屏里运行时，在设置里开启并授权 Shizuku。", 12, c.muted, false);
        tip.setPadding(dp(4), dp(12), dp(4), 0);
        root.addView(tip);
    }

    // ---------------- 任务页 ----------------
    private void buildTaskPage(LinearLayout root) {
        root.addView(pageTitle("任务", "清每日 · 选择今天要做的任务"));
        TextView sub = tv("勾选要执行的任务；游记手册和日常活跃固定执行。", 13, c.muted, false);
        sub.setPadding(dp(4), dp(2), 0, dp(4));
        root.addView(sub);

        LinearLayout taskCard = card();

        swHome = makeSwitch(AppConfig.home(this), new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                if (updatingSwitches) return;
                AppConfig.setHome(MainActivity.this, isChecked);
            }
        });
        Row h = makeRow("🏠", iconBg(0), "家园收取", "家园中枢收取主篮子和牧场篮子", swHome, new Runnable() {
            @Override
            public void run() {
                swHome.toggle();
            }
        });
        taskCard.addView(h.view);
        addDivider(taskCard);

        swBuy = makeSwitch(AppConfig.buy(this), new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                if (updatingSwitches) return;
                AppConfig.setBuy(MainActivity.this, isChecked);
            }
        });
        Row b = makeRow("🛒", iconBg(2), "买菜", "栗栗花小铺买金麦种子和月麻种子", swBuy, new Runnable() {
            @Override
            public void run() {
                swBuy.toggle();
            }
        });
        taskCard.addView(b.view);
        addDivider(taskCard);

        swPlant = makeSwitch(AppConfig.plant(this), new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                if (updatingSwitches) return;
                AppConfig.setPlant(MainActivity.this, isChecked);
            }
        });
        Row p = makeRow("🌱", iconBg(1), "种菜", "清空种子仓库后按优先顺序存入，并把格子补满", swPlant, new Runnable() {
            @Override
            public void run() {
                swPlant.toggle();
            }
        });
        taskCard.addView(p.view);
        addDivider(taskCard);

        swStamina = makeSwitch(AppConfig.stamina(this), new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                if (updatingSwitches) return;
                AppConfig.setStamina(MainActivity.this, isChecked);
                updateStaminaCardEnabled();
            }
        });
        Row s = makeRow("⚡", iconBg(3), "清体力", "日常委托：够 3 倍用 3 倍，不够用 2 倍，再不够用 1 倍；不用秘虹晶", swStamina, new Runnable() {
            @Override
            public void run() {
                swStamina.toggle();
            }
        });
        taskCard.addView(s.view);
        root.addView(taskCard, topMargin(12));

        // 种菜优先顺序（勾选先后即先后顺序，果树种子固定最后）
        LinearLayout priorityCard = card();
        LinearLayout priorityHeader = linear(LinearLayout.HORIZONTAL);
        priorityHeader.setGravity(Gravity.CENTER_VERTICAL);
        priorityHeader.setClickable(true);
        priorityHeader.setPadding(0, dp(2), 0, dp(6));
        priorityHeader.addView(tv("种菜优先种子", 16, c.text, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        priorityArrow = tv("▸", 18, c.muted, false);
        priorityHeader.addView(priorityArrow);
        priorityCard.addView(priorityHeader);
        prioritySummary = tv("", 12, c.accent, false);
        priorityCard.addView(prioritySummary);
        TextView priorityHint = tv(
                "按勾选先后排优先级，选中后可以用 ↑ / ↓ 调整顺序（果树也可以调到前面）。选中的会先去商店买，再按这个顺序最先种进仓库。其余格子用背包里现有的种子补满；还补不满就去商店把所有能买的种子都买下来。",
                11, c.muted, false);
        priorityHint.setPadding(0, dp(4), 0, dp(2));
        priorityCard.addView(priorityHint);
        priorityList = linear(LinearLayout.VERTICAL);
        priorityList.setPadding(dp(4), dp(4), 0, 0);
        priorityCard.addView(priorityList);
        for (final String seed : AppConfig.SEED_OPTIONS) {
            LinearLayout row = linear(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            final CheckBox cb = makeCheckBox(seed, false, new CompoundButton.OnCheckedChangeListener() {
                @Override
                public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                    if (updatingSwitches) return;
                    onPriorityToggled();
                }
            });
            row.addView(cb, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            final TextView up = tv("↑", 18, c.accent, false);
            up.setPadding(dp(10), dp(5), dp(10), dp(5));
            up.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    movePriority(seed, -1);
                }
            });
            row.addView(up);
            final TextView down = tv("↓", 18, c.accent, false);
            down.setPadding(dp(10), dp(5), dp(10), dp(5));
            down.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    movePriority(seed, 1);
                }
            });
            row.addView(down);
            priorityBoxes.put(seed, cb);
            priorityUp.put(seed, up);
            priorityDown.put(seed, down);
            priorityList.addView(row);
        }
        Button clearPriority = new Button(this);
        clearPriority.setText("清空优先顺序");
        clearPriority.setTextSize(13);
        clearPriority.setAllCaps(false);
        clearPriority.setStateListAnimator(null);
        clearPriority.setTextColor(c.muted);
        clearPriority.setBackground(roundStroke(c.card, 14, c.cardEdge));
        clearPriority.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                AppConfig.setPlantPriority(MainActivity.this, new ArrayList<String>());
                updatePriorityUi();
            }
        });
        priorityList.addView(clearPriority, topMargin(6));
        priorityHeader.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                priorityExpanded = !priorityExpanded;
                updatePriorityUi();
            }
        });
        root.addView(priorityCard, topMargin(12));

        // 清体力委托（二级 / 三级菜单）
        LinearLayout questCard = card();
        questCard.addView(tv("清体力委托（可多选，循环刷）", 12, c.muted, false));
        TextView note0 = tv("多选的委托会按「基础 → 武器」顺序一个一个轮流挑战，直到体力不足。", 11, c.muted, false);
        note0.setPadding(0, dp(4), 0, dp(6));
        questCard.addView(note0);

        // 二级：基础材料
        baseSummary = tv("", 12, c.muted, false);
        baseArrow = tv("▾", 18, c.muted, false);
        LinearLayout baseHeader = linear(LinearLayout.HORIZONTAL);
        baseHeader.setGravity(Gravity.CENTER_VERTICAL);
        baseHeader.setClickable(true);
        baseHeader.setPadding(0, dp(8), 0, dp(8));
        TextView baseTitle = tv("基础材料", 16, c.text, true);
        baseHeader.addView(baseTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        baseHeader.addView(baseArrow);
        questCard.addView(baseHeader);
        baseSummary.setPadding(dp(4), 0, 0, dp(2));
        questCard.addView(baseSummary);
        baseList = linear(LinearLayout.VERTICAL);
        baseList.setPadding(dp(20), dp(2), 0, dp(4));
        questCard.addView(baseList);
        for (final String q : AppConfig.BASE_QUESTS) {
            final CheckBox cb = makeCheckBox(q, AppConfig.baseQuests(this).contains(q),
                    new CompoundButton.OnCheckedChangeListener() {
                        @Override
                        public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                            if (updatingSwitches) return;
                            saveQuestSelection();
                        }
                    });
            baseBoxes.put(q, cb);
            baseList.addView(cb);
        }
        baseHeader.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                baseExpanded = !baseExpanded;
                baseList.setVisibility(baseExpanded ? View.VISIBLE : View.GONE);
                baseArrow.setText(baseExpanded ? "▾" : "▸");
            }
        });
        addDivider(questCard);

        // 二级：武备获取
        weaponSummary = tv("", 12, c.muted, false);
        weaponArrow = tv("▾", 18, c.muted, false);
        LinearLayout weaponHeader = linear(LinearLayout.HORIZONTAL);
        weaponHeader.setGravity(Gravity.CENTER_VERTICAL);
        weaponHeader.setClickable(true);
        weaponHeader.setPadding(0, dp(8), 0, dp(8));
        TextView weaponTitle = tv("武备获取", 16, c.text, true);
        weaponHeader.addView(weaponTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        weaponHeader.addView(weaponArrow);
        questCard.addView(weaponHeader);
        weaponSummary.setPadding(dp(4), 0, 0, dp(2));
        questCard.addView(weaponSummary);
        TextView swipeHint = tv("游戏里这个列表一次只显示四五张卡，需要左右滑动才能选到后面的委托；脚本会自动滑动。", 11, c.muted, false);
        swipeHint.setPadding(dp(4), 0, 0, dp(2));
        questCard.addView(swipeHint);
        weaponList = linear(LinearLayout.VERTICAL);
        weaponList.setPadding(dp(20), dp(2), 0, dp(4));
        questCard.addView(weaponList);
        for (final String q : AppConfig.WEAPON_QUESTS) {
            final CheckBox cb = makeCheckBox(q, AppConfig.weaponQuests(this).contains(q),
                    new CompoundButton.OnCheckedChangeListener() {
                        @Override
                        public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                            if (updatingSwitches) return;
                            saveQuestSelection();
                        }
                    });
            weaponBoxes.put(q, cb);
            weaponList.addView(cb);
        }
        weaponHeader.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                weaponExpanded = !weaponExpanded;
                weaponList.setVisibility(weaponExpanded ? View.VISIBLE : View.GONE);
                weaponArrow.setText(weaponExpanded ? "▾" : "▸");
            }
        });
        root.addView(questCard, topMargin(12));

        LinearLayout infoCard = linear(LinearLayout.VERTICAL);
        infoCard.setBackground(round(c.accentSoft, 16));
        int pad = dp(14);
        infoCard.setPadding(pad, pad, pad, pad);
        infoCard.addView(tv("「游记手册」和「日常活跃」固定最后执行，不单独做开关。", 12, c.text, false));
        infoCard.addView(spacer(dp(4)));
        infoCard.addView(tv("体力规则：够 3 倍就 3 倍，不够 3 倍但够 2 倍就 2 倍，都不够就 1 倍；1 倍都不够时使用凝萃原初水滴，没有就结束清体力；绝不使用红色秘虹晶。", 12, c.text, false));
        root.addView(infoCard, topMargin(12));

        updateQuestSummaries();
        updatePriorityUi();
        updateStaminaCardEnabled();
    }

    private void onPriorityToggled() {
        List<String> current = new ArrayList<>(AppConfig.plantPriority(this));
        for (Map.Entry<String, CheckBox> e : priorityBoxes.entrySet()) {
            boolean checked = e.getValue().isChecked();
            if (checked && !current.contains(e.getKey())) current.add(e.getKey());
            if (!checked) current.remove(e.getKey());
        }
        AppConfig.setPlantPriority(this, current);
        updatePriorityUi();
    }

    private void movePriority(String seed, int delta) {
        List<String> priority = new ArrayList<>(AppConfig.plantPriority(this));
        int idx = priority.indexOf(seed);
        if (idx < 0) return;
        int target = idx + delta;
        if (target < 0 || target >= priority.size()) return;
        priority.remove(idx);
        priority.add(target, seed);
        AppConfig.setPlantPriority(this, priority);
        updatePriorityUi();
    }

    private void updatePriorityUi() {
        if (prioritySummary == null || priorityList == null) return;
        List<String> priority = AppConfig.plantPriority(this);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < priority.size(); i++) {
            if (i > 0) sb.append("  ");
            sb.append(i + 1).append(". ").append(priority.get(i));
        }
        prioritySummary.setText(priority.isEmpty()
                ? "未选择优先种子（直接按背包顺序补满）"
                : "优先顺序：" + sb);
        updatingSwitches = true;
        for (Map.Entry<String, CheckBox> e : priorityBoxes.entrySet()) {
            int idx = priority.indexOf(e.getKey());
            e.getValue().setChecked(idx >= 0);
            e.getValue().setText(idx >= 0 ? (idx + 1) + ". " + e.getKey() : e.getKey());
            TextView up = priorityUp.get(e.getKey());
            TextView down = priorityDown.get(e.getKey());
            if (up != null) up.setVisibility(idx > 0 ? View.VISIBLE : View.INVISIBLE);
            if (down != null) down.setVisibility(idx >= 0 && idx < priority.size() - 1
                    ? View.VISIBLE : View.INVISIBLE);
        }
        updatingSwitches = false;
        priorityList.setVisibility(priorityExpanded ? View.VISIBLE : View.GONE);
        priorityArrow.setText(priorityExpanded ? "▾" : "▸");
    }

    private View spacer(int height) {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(height)));
        return v;
    }

    private void saveQuestSelection() {
        Set<String> base = new LinkedHashSet<>();
        for (Map.Entry<String, CheckBox> e : baseBoxes.entrySet()) {
            if (e.getValue().isChecked()) base.add(e.getKey());
        }
        Set<String> weapon = new LinkedHashSet<>();
        for (Map.Entry<String, CheckBox> e : weaponBoxes.entrySet()) {
            if (e.getValue().isChecked()) weapon.add(e.getKey());
        }
        AppConfig.setBaseQuests(this, base);
        AppConfig.setWeaponQuests(this, weapon);
        updateQuestSummaries();
    }

    private void updateQuestSummaries() {
        List<String> base = AppConfig.baseQuests(this);
        baseSummary.setText(base.isEmpty()
                ? "未选择委托，开启清体力时至少选 1 个"
                : "已选 " + base.size() + " 个：" + String.join("、", base));
        List<String> weapon = AppConfig.weaponQuests(this);
        weaponSummary.setText(weapon.isEmpty()
                ? "未选择"
                : "已选 " + weapon.size() + " 个：" + String.join("、", weapon));
        baseList.setVisibility(baseExpanded ? View.VISIBLE : View.GONE);
        weaponList.setVisibility(weaponExpanded ? View.VISIBLE : View.GONE);
        baseArrow.setText(baseExpanded ? "▾" : "▸");
        weaponArrow.setText(weaponExpanded ? "▾" : "▸");
    }

    private void updateStaminaCardEnabled() {
        float alpha = AppConfig.stamina(this) ? 1f : 0.45f;
        if (baseList != null) baseList.setEnabled(alpha > 0.5f);
        // 仅做视觉提示，不改可选状态
        if (baseSummary != null) baseSummary.setAlpha(alpha);
        if (weaponSummary != null) weaponSummary.setAlpha(alpha);
    }

    // ---------------- 日志页 ----------------
    private void buildLogPage(LinearLayout root) {
        root.addView(pageTitle("日志", "运行日志每 0.7 秒自动刷新"));
        LinearLayout logCard = card();
        logCard.setPadding(dp(12), dp(12), dp(12), dp(12));
        logScroll = new ScrollView(this);
        logScroll.setBackground(round(c.accentSoft, 14));
        logView = tv("还没有日志。", 12, c.text, false);
        logView.setTypeface(Typeface.MONOSPACE);
        logView.setTextIsSelectable(true);
        logView.setPadding(dp(12), dp(12), dp(12), dp(12));
        logScroll.addView(logView);
        LinearLayout.LayoutParams logLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(460));
        logCard.addView(logScroll, logLp);
        Button clear = new Button(this);
        clear.setText("清空日志");
        clear.setTextSize(13);
        clear.setAllCaps(false);
        clear.setStateListAnimator(null);
        clear.setTextColor(c.text);
        clear.setBackground(roundStroke(c.card, 14, c.cardEdge));
        clear.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Bridge.clearLogs();
                lastLogText = "";
                refreshLogs();
            }
        });
        LinearLayout.LayoutParams clearLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(42));
        clearLp.topMargin = dp(10);
        logCard.addView(clear, clearLp);
        root.addView(logCard, topMargin(12));
    }

    private void refreshLogs() {
        if (logView == null) return;
        String logs = Bridge.getLogsText();
        if (logs == null || logs.trim().isEmpty()) logs = "还没有日志。";
        if (!logs.equals(lastLogText)) {
            lastLogText = logs;
            logView.setText(logs);
            if (logScroll != null) {
                logScroll.post(new Runnable() {
                    @Override
                    public void run() {
                        logScroll.fullScroll(View.FOCUS_DOWN);
                    }
                });
            }
        }
    }

    // ---------------- 设置页 ----------------
    private void buildSettingsPage(LinearLayout root) {
        root.addView(pageTitle("设置", "任务、权限与外观"));

        // 游戏
        root.addView(sectionHeader("游戏"));
        LinearLayout gameCard = card();
        Row gameRow = makeRow("🎮", iconBg(2), "游戏客户端", "官服 · 检查中…", null, new Runnable() {
            @Override
            public void run() {
                showGameDialog();
            }
        });
        gameClientSub = gameRow.subtitle;
        gameCard.addView(gameRow.view);
        root.addView(gameCard, topMargin(0));

        // 权限与运行
        root.addView(sectionHeader("权限与运行"));
        LinearLayout runCard = card();

        Row permRow = makeRow("🛡", iconBg(1), "权限方式", "检查中…", null, new Runnable() {
            @Override
            public void run() {
                showPermissionDialog();
            }
        });
        permSub = permRow.subtitle;
        runCard.addView(permRow.view);
        addDivider(runCard);

        swVirtual = makeSwitch(VirtualDisplayManager.isEnabled(), null);
        swVirtual.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                if (updatingSwitches) return;
                onVirtualSwitchChanged(isChecked);
            }
        });
        Row virtRow = makeRow("🖥", iconBg(0), "后台虚拟屏", "未开启", swVirtual, new Runnable() {
            @Override
            public void run() {
                swVirtual.toggle();
            }
        });
        virtualSub = virtRow.subtitle;
        runCard.addView(virtRow.view);
        addDivider(runCard);

        swCloseScreen = makeSwitch(AppConfig.closeScreenOnReady(this),
                new CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                        if (updatingSwitches) return;
                        AppConfig.setCloseScreenOnReady(MainActivity.this, isChecked);
                        if (isChecked && !VirtualDisplayManager.isEnabled()) {
                            Toast.makeText(MainActivity.this,
                                    "需要开启后台虚拟屏后，这个选项才会生效", Toast.LENGTH_LONG).show();
                        }
                    }
                });
        Row closeRow = makeRow("📱", iconBg(4), "游戏就绪后关闭屏幕",
                "只关闭屏幕面板，系统保持唤醒，任务照常运行，结束后自动点亮。不要用电源键熄屏。",
                swCloseScreen, new Runnable() {
                    @Override
                    public void run() {
                        swCloseScreen.toggle();
                    }
                });
        runCard.addView(closeRow.view);
        addDivider(runCard);

        swMute = makeSwitch(AppConfig.muteGameOnRun(this), new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                if (updatingSwitches) return;
                AppConfig.setMuteGameOnRun(MainActivity.this, isChecked);
            }
        });
        Row muteRow = makeRow("🔇", iconBg(3), "运行时静音游戏",
                "运行时静音媒体声音，任务结束后自动恢复。", swMute, new Runnable() {
                    @Override
                    public void run() {
                        swMute.toggle();
                    }
                });
        runCard.addView(muteRow.view);
        addDivider(runCard);

        Row stateRow = makeRow("📊", iconBg(5), "运行状态", "当前没有任务在运行", null, new Runnable() {
            @Override
            public void run() {
                showRunStatePage();
            }
        });
        runStateSub = stateRow.subtitle;
        runCard.addView(stateRow.view);
        root.addView(runCard, topMargin(0));

        // 外观
        root.addView(sectionHeader("外观"));
        LinearLayout themeCard = card();
        Row themeRow = makeRow("🎨", iconBg(3), "主题", "跟随系统 / 浅色 / 深色", new View(this), null);
        themeCard.addView(themeRow.view);
        LinearLayout seg = linear(LinearLayout.HORIZONTAL);
        seg.setBackground(round(c.accentSoft, 22));
        seg.setPadding(dp(4), dp(4), dp(4), dp(4));
        LinearLayout.LayoutParams segLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        segLp.topMargin = dp(6);
        themeCard.addView(seg, segLp);
        String[] themeLabels = {"跟随系统", "浅色", "深色"};
        int themeMode = AppConfig.themeMode(this);
        for (int i = 0; i < 3; i++) {
            final int mode = i;
            TextView opt = tv(themeLabels[i], 14, themeMode == i ? c.white : c.muted, true);
            opt.setGravity(Gravity.CENTER);
            opt.setPadding(0, dp(9), 0, dp(9));
            opt.setBackground(round(themeMode == i ? c.accent : 0x00000000, 18));
            opt.setClickable(true);
            opt.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    AppConfig.setThemeMode(MainActivity.this, mode);
                    recreate();
                }
            });
            themeOpts[i] = opt;
            LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            seg.addView(opt, olp);
        }
        root.addView(themeCard, topMargin(0));

        // 系统
        root.addView(sectionHeader("系统"));
        LinearLayout sysCard = card();
        Row notifyRow = makeRow("🔔", iconBg(1), "通知", "检查中…", null, new Runnable() {
            @Override
            public void run() {
                onNotificationRowClick();
            }
        });
        notifySub = notifyRow.subtitle;
        sysCard.addView(notifyRow.view);
        addDivider(sysCard);
        Row batteryRow = makeRow("🔋", iconBg(2), "后台运行与省电", "检查中…", null, new Runnable() {
            @Override
            public void run() {
                onBatteryRowClick();
            }
        });
        batterySub = batteryRow.subtitle;
        sysCard.addView(batteryRow.view);
        root.addView(sysCard, topMargin(0));

        // 关于
        root.addView(sectionHeader("关于"));
        LinearLayout aboutCard = card();
        LinearLayout head = linear(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(0, dp(4), 0, dp(10));
        TextView appIcon = tv("蓝", 22, c.accent, true);
        appIcon.setGravity(Gravity.CENTER);
        appIcon.setBackground(round(c.accentSoft, 20));
        head.addView(appIcon, new LinearLayout.LayoutParams(dp(52), dp(52)));
        LinearLayout headMid = linear(LinearLayout.VERTICAL);
        headMid.setPadding(dp(12), 0, 0, 0);
        headMid.addView(tv("蓝色", 18, c.text, true));
        headMid.addView(tv("版本 v" + appVersion(), 12, c.muted, false));
        head.addView(headMid);
        aboutCard.addView(head);
        addDivider(aboutCard);

        Row updateRow = makeRow("⬆", iconBg(0), "应用更新", "在浏览器中打开 GitHub 发布页", null, new Runnable() {
            @Override
            public void run() {
                openUrl(RELEASES_URL);
            }
        });
        aboutCard.addView(updateRow.view);
        addDivider(aboutCard);
        Row homeRow = makeRow("🌐", iconBg(1), "项目主页", "github.com/jiaxinjiang15/blue-star-daily", null, new Runnable() {
            @Override
            public void run() {
                openUrl(PROJECT_URL);
            }
        });
        aboutCard.addView(homeRow.view);
        addDivider(aboutCard);
        Row shizukuRow = makeRow("📘", iconBg(4), "Shizuku 激活教程", "按步骤启动 Shizuku 并授权本应用", null, new Runnable() {
            @Override
            public void run() {
                showShizukuTutorial();
            }
        });
        aboutCard.addView(shizukuRow.view);
        addDivider(aboutCard);
        Row privacyRow = makeRow("🔒", iconBg(5), "隐私说明", "本应用不收集、不上传任何使用数据", null, new Runnable() {
            @Override
            public void run() {
                new AlertDialog.Builder(MainActivity.this)
                        .setTitle("隐私说明")
                        .setMessage("「蓝色」的所有任务选择、运行日志与状态都只保存在本机；不会收集、上传或分享任何使用数据。")
                        .setPositiveButton("知道了", null)
                        .show();
            }
        });
        aboutCard.addView(privacyRow.view);
        root.addView(aboutCard, topMargin(0));
    }

    private String appVersion() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "?";
        }
    }

    private void openUrl(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception e) {
            Toast.makeText(this, "没有可打开链接的浏览器", Toast.LENGTH_SHORT).show();
        }
    }

    private void showGameDialog() {
        boolean installed = gameInstalled();
        new AlertDialog.Builder(this)
                .setTitle("游戏客户端")
                .setMessage("官服：com.manjuu.promilia\n" + (installed ? "状态：已找到" : "状态：手机上未找到"))
                .setPositiveButton("应用信息", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface dialog, int which) {
                        try {
                            Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.parse("package:" + Bridge.GAME_PACKAGE));
                            startActivity(i);
                        } catch (Exception e) {
                            Toast.makeText(MainActivity.this, "打不开应用信息", Toast.LENGTH_SHORT).show();
                        }
                    }
                })
                .setNegativeButton("关闭", null)
                .show();
    }

    private void showPermissionDialog() {
        String msg = "当前权限方式：" + permissionSummary()
                + "\n\n后台虚拟屏需要 Shizuku 保持运行并授权「蓝色」。"
                + "\n无障碍服务只用来截取游戏画面和点击，不会读取其他应用的文字内容。";
        new AlertDialog.Builder(this)
                .setTitle("权限方式")
                .setMessage(msg)
                .setPositiveButton("无障碍设置", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface dialog, int which) {
                        Bridge.openAccessibilitySettings();
                    }
                })
                .setNeutralButton("Shizuku 授权", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface dialog, int which) {
                        if (!Shizuku.pingBinder()) {
                            Toast.makeText(MainActivity.this, "请先启动 Shizuku", Toast.LENGTH_LONG).show();
                            tryOpenShizukuApp();
                            return;
                        }
                        if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                            pendingVirtualPermission = true;
                            Shizuku.requestPermission(REQ_SHIZUKU);
                        } else {
                            VirtualDisplayManager.setEnabled(true);
                            VirtualDisplayManager.ensureService();
                            Toast.makeText(MainActivity.this, "Shizuku 已授权", Toast.LENGTH_SHORT).show();
                        }
                        refresh();
                    }
                })
                .setNegativeButton("关闭", null)
                .show();
    }

    private void tryOpenShizukuApp() {
        try {
            Intent i = getPackageManager().getLaunchIntentForPackage("moe.shizuku.privileged.api");
            if (i != null) startActivity(i);
            else Toast.makeText(this, "没有找到 Shizuku 应用", Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(this, "打不开 Shizuku", Toast.LENGTH_SHORT).show();
        }
    }

    private void showShizukuTutorial() {
        String text = "1. 安装 Shizuku 并打开。\n"
                + "2. 按 Shizuku 提示启动服务（无线调试 / ADB 均可）。\n"
                + "3. 在 Shizuku 的「已授权应用」中允许「蓝色」。\n"
                + "4. 回到蓝色 → 设置 → 打开「后台虚拟屏」。\n"
                + "5. 状态显示「已就绪」后，回首页开始任务即可。\n\n"
                + "任务结束后会自动释放虚拟屏；如果 Shizuku 重启，需要重新打开蓝色并授权。";
        new AlertDialog.Builder(this)
                .setTitle("Shizuku 激活教程")
                .setMessage(text)
                .setPositiveButton("知道了", null)
                .show();
    }

    private void onVirtualSwitchChanged(boolean isChecked) {
        if (Bridge.isRunning()) {
            Toast.makeText(this, "任务正在运行，等结束后再切换虚拟屏", Toast.LENGTH_SHORT).show();
            syncVirtualSwitch();
            return;
        }
        if (!isChecked) {
            pendingVirtualPermission = false;
            VirtualDisplayManager.setEnabled(false);
            refresh();
            return;
        }
        if (!Shizuku.pingBinder()) {
            Toast.makeText(this, "请先启动 Shizuku，再开启虚拟屏", Toast.LENGTH_LONG).show();
            pendingVirtualPermission = false;
            syncVirtualSwitch();
            return;
        }
        if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
            pendingVirtualPermission = true;
            Shizuku.requestPermission(REQ_SHIZUKU);
            refresh();
            return;
        }
        VirtualDisplayManager.setEnabled(true);
        VirtualDisplayManager.ensureService();
        refresh();
    }

    private void syncVirtualSwitch() {
        if (swVirtual == null) return;
        updatingSwitches = true;
        swVirtual.setChecked(pendingVirtualPermission || VirtualDisplayManager.isEnabled());
        updatingSwitches = false;
    }

    private void onNotificationRowClick() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIFICATIONS);
            return;
        }
        try {
            Intent intent = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
            intent.putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
            startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(this, "打不开通知设置", Toast.LENGTH_SHORT).show();
        }
    }

    private void onBatteryRowClick() {
        try {
            Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + getPackageName()));
            startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(this, "打不开应用信息设置", Toast.LENGTH_SHORT).show();
        }
    }

    // ---------------- 运行状态页 ----------------
    private void buildRunStatePage(LinearLayout root) {
        LinearLayout header = linear(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setClickable(true);
        TextView back = tv("‹", 32, c.text, false);
        back.setPadding(dp(2), 0, dp(10), dp(4));
        header.addView(back);
        header.addView(tv("运行状态", 26, c.text, true));
        header.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                selectTab(3);
            }
        });
        root.addView(header);

        // 本轮任务 + 步骤
        LinearLayout stepCard = card();
        LinearLayout top = linear(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView icon = tv("☑", 20, c.accent, true);
        icon.setGravity(Gravity.CENTER);
        icon.setBackground(round(c.accentSoft, 20));
        top.addView(icon, new LinearLayout.LayoutParams(dp(42), dp(42)));
        LinearLayout topMid = linear(LinearLayout.VERTICAL);
        topMid.setPadding(dp(12), 0, 0, 0);
        topMid.addView(tv("本轮任务", 12, c.muted, false));
        rsTaskSub = tv("日常", 15, c.text, true);
        topMid.addView(rsTaskSub);
        top.addView(topMid, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        rsChip = tv("等待启动", 12, c.accent, true);
        rsChip.setGravity(Gravity.CENTER);
        rsChip.setBackground(round(c.accentSoft, 12));
        rsChip.setPadding(dp(10), dp(5), dp(10), dp(5));
        top.addView(rsChip);
        stepCard.addView(top);

        String[][] steps = {
                {"准备运行环境", "启动 Python 运行时，加载文字识别模型，启动设备端服务"},
                {"启动游戏", "创建虚拟屏并在里面启动游戏，等它进入主界面"},
                {"执行任务", "按任务页的选择执行，每一步的结果见日志"},
                {"释放虚拟屏", "关闭设备端会话，恢复屏幕"},
                {"结果", "查看任务是否完成或需要接管"}
        };
        for (int i = 0; i < steps.length; i++) {
            LinearLayout step = linear(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams stepLp = matchWrap();
            stepLp.topMargin = dp(12);
            TextView num = tv(String.valueOf(i + 1), 13, c.accent, true);
            num.setGravity(Gravity.CENTER);
            num.setBackground(round(c.accentSoft, 16));
            step.addView(num, new LinearLayout.LayoutParams(dp(30), dp(30)));
            LinearLayout mid = linear(LinearLayout.VERTICAL);
            mid.setPadding(dp(12), 0, 0, 0);
            rsTitle[i] = tv(steps[i][0], 15, c.text, true);
            mid.addView(rsTitle[i]);
            mid.addView(tv(steps[i][1], 12, c.muted, false));
            step.addView(mid, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            rsNum[i] = num;
            stepCard.addView(step, stepLp);
        }
        root.addView(stepCard, topMargin(12));

        // 游戏在哪块屏幕上
        root.addView(sectionHeader("游戏在哪块屏幕上"));
        LinearLayout screenCard = card();
        LinearLayout diagram = linear(LinearLayout.HORIZONTAL);
        diagram.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout phoneCol = linear(LinearLayout.VERTICAL);
        phoneCol.setGravity(Gravity.CENTER_HORIZONTAL);
        View phoneBox = new View(this);
        phoneBox.setBackground(roundStroke(c.accentSoft, 14, c.cardEdge));
        phoneCol.addView(phoneBox, new LinearLayout.LayoutParams(dp(64), dp(120)));
        rsPhoneLabel = tv("手机屏幕", 13, c.text, true);
        rsPhoneLabel.setGravity(Gravity.CENTER_HORIZONTAL);
        rsPhoneLabel.setPadding(0, dp(6), 0, 0);
        phoneCol.addView(rsPhoneLabel);
        TextView phoneSub = tv("正常显示", 11, c.muted, false);
        phoneSub.setGravity(Gravity.CENTER_HORIZONTAL);
        phoneCol.addView(phoneSub);
        diagram.addView(phoneCol);
        TextView arrow = tv("→", 24, c.muted, false);
        arrow.setPadding(dp(12), 0, dp(12), 0);
        diagram.addView(arrow);
        LinearLayout vdCol = linear(LinearLayout.VERTICAL);
        vdCol.setGravity(Gravity.CENTER_HORIZONTAL);
        View vdBox = new View(this);
        vdBox.setBackground(roundStroke(c.accentSoft, 14, c.cardEdge));
        vdCol.addView(vdBox, new LinearLayout.LayoutParams(dp(150), dp(84)));
        LinearLayout.LayoutParams vdlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        vdCol.setLayoutParams(vdlp);
        TextView vdTitle = tv("后台虚拟屏", 13, c.text, true);
        vdTitle.setGravity(Gravity.CENTER_HORIZONTAL);
        vdTitle.setPadding(0, dp(6), 0, 0);
        vdCol.addView(vdTitle);
        rsVdLabel = tv("未创建", 11, c.muted, false);
        rsVdLabel.setGravity(Gravity.CENTER_HORIZONTAL);
        vdCol.addView(rsVdLabel);
        diagram.addView(vdCol);
        screenCard.addView(diagram);
        rsVdHint = tv("没有任务在运行。开始后，游戏会在后台虚拟屏里启动。", 12, c.muted, false);
        rsVdHint.setPadding(0, dp(10), 0, 0);
        screenCard.addView(rsVdHint);
        root.addView(screenCard, topMargin(0));

        // 明细
        root.addView(sectionHeader("明细"));
        LinearLayout detailCard = card();
        detailCard.addView(makeDetailRow(iconBg(0), "🖥", "设备端服务", "任务开始时自动启动，结束后自动退出", 0));
        addDivider(detailCard);
        detailCard.addView(makeDetailRow(iconBg(2), "📱", "虚拟屏", "游戏在这里渲染和运行", 1));
        addDivider(detailCard);
        detailCard.addView(makeDetailRow(iconBg(2), "🎮", "游戏", "当前游戏在哪块屏幕上", 2));
        addDivider(detailCard);
        detailCard.addView(makeDetailRow(iconBg(3), "📞", "手机屏幕", "任务运行时可以照常使用", 3));
        addDivider(detailCard);
        detailCard.addView(makeDetailRow(iconBg(1), "🛡", "权限方式", "Shizuku 或无障碍服务", 4));
        root.addView(detailCard, topMargin(0));
    }

    private LinearLayout makeDetailRow(int bg, String icon, String title, String desc, int idx) {
        LinearLayout row = linear(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(10), 0, dp(10));
        TextView iconView = tv(icon, 18, c.text, false);
        iconView.setGravity(Gravity.CENTER);
        iconView.setBackground(round(bg, 20));
        row.addView(iconView, new LinearLayout.LayoutParams(dp(40), dp(40)));
        LinearLayout mid = linear(LinearLayout.VERTICAL);
        mid.setPadding(dp(12), 0, dp(8), 0);
        mid.addView(tv(title, 15, c.text, true));
        TextView d = tv(desc, 12, c.muted, false);
        rsDetailPree(idx, d);
        mid.addView(d);
        row.addView(mid, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView chip = tv("—", 11, c.muted, true);
        chip.setGravity(Gravity.CENTER);
        chip.setBackground(round(c.accentSoft, 12));
        chip.setPadding(dp(8), dp(4), dp(8), dp(4));
        rsDetailChip[idx] = chip;
        row.addView(chip);
        return row;
    }

    private void rsDetailPree(int idx, TextView d) {
        if (idx == 0) rsDetailService = d;
        else if (idx == 1) rsDetailVd = d;
        else if (idx == 2) rsDetailGame = d;
        else if (idx == 3) rsDetailPhone = d;
        else rsDetailPerm = d;
    }

    private void refreshRunState(boolean running, String state) {
        if (rsTaskSub != null) rsTaskSub.setText(AppConfig.taskSummary(this));
        String phase = Bridge.getPhase();
        boolean failed = containsAny(state, "接管", "失败", "出错");
        String chip;
        int current;
        if (running) {
            if ("prepare".equals(phase)) {
                chip = "准备环境";
                current = 0;
            } else if ("launch".equals(phase)) {
                chip = "启动游戏";
                current = 1;
            } else if ("run".equals(phase)) {
                chip = "执行任务";
                current = 2;
            } else {
                chip = "运行中";
                current = 2;
            }
        } else if (failed) {
            chip = "需要接管";
            current = 4;
        } else if (state != null && state.contains("完成")) {
            chip = "已完成";
            current = 4;
        } else if (state != null && state.contains("停止")) {
            chip = "已停止";
            current = 4;
        } else {
            chip = "等待启动";
            current = 0;
        }
        if (rsChip != null) {
            rsChip.setText(chip);
            rsChip.setTextColor(failed ? c.danger : (current == 4 && !running ? c.success : c.accent));
        }
        boolean doneAll = !running && state != null && state.contains("完成");
        for (int i = 0; i < 5; i++) {
            if (rsNum[i] == null) continue;
            boolean isCurrent = running && i == current;
            boolean isDone = (!running && (doneAll || failed) && i < current) || (running && i < current);
            if (isCurrent) {
                rsNum[i].setTextColor(c.white);
                rsNum[i].setBackground(round(c.accent, 16));
                rsTitle[i].setTextColor(c.accent);
            } else if (isDone || (i == 4 && doneAll)) {
                rsNum[i].setTextColor(c.accent);
                rsNum[i].setBackground(round(c.accentSoft, 16));
                rsTitle[i].setTextColor(c.text);
            } else {
                rsNum[i].setTextColor(c.muted);
                rsNum[i].setBackground(round(c.divider, 16));
                rsTitle[i].setTextColor(c.muted);
            }
        }

        boolean vd = VirtualDisplayManager.isEnabled();
        boolean active = vd && VirtualDisplayManager.hasDisplay();
        if (rsVdLabel != null) rsVdLabel.setText(active ? "运行中" : "未创建");
        if (rsVdHint != null) {
            rsVdHint.setText(active
                    ? "游戏正在后台虚拟屏里启动和运行，手机屏幕可以照常使用。"
                    : "没有任务在运行。开始后，游戏会在后台虚拟屏里启动。");
        }
        setChip(0, vd && VirtualDisplayManager.isServiceReady() ? "运行中" : "未启动",
                vd && VirtualDisplayManager.isServiceReady());
        setChip(1, active ? "已创建" : "未创建", active);
        setChip(2, running ? (vd ? "虚拟屏运行中" : "前台运行") : "未运行", running);
        setChip(3, vd ? "可正常使用" : "正在运行", true);
        String perm = permissionSummary();
        setChip(4, perm, !perm.contains("未") && !perm.contains("等待") && !perm.contains("需要"));
    }

    private void setChip(int idx, String text, boolean ok) {
        if (rsDetailChip[idx] == null) return;
        rsDetailChip[idx].setText(text);
        rsDetailChip[idx].setTextColor(ok ? c.success : c.muted);
        rsDetailChip[idx].setBackground(round(c.accentSoft, 12));
    }

    // ====================================================================== run / state
    private void startRun() {
        startRun(null);
    }

    private void startRun(String prelude) {
        if (Bridge.isRunning()) return;
        AppConfig.exportTaskConfig(this);
        if (AppConfig.stamina(this) && !AppConfig.hasStaminaTargets(this)) {
            Toast.makeText(this, "清体力已开启，但还没有选择任何委托", Toast.LENGTH_LONG).show();
            selectTab(1);
            return;
        }
        if (VirtualDisplayManager.isEnabled()) {
            if (!VirtualDisplayManager.isServiceReady()) {
                Toast.makeText(this, "虚拟屏还没连接好，请稍等一下再点开始", Toast.LENGTH_LONG).show();
                VirtualDisplayManager.ensureService();
                return;
            }
        } else {
            if (!accessibilityEnabled()) {
                Toast.makeText(this, "请先开启「蓝色」的无障碍服务，或者在设置里开启后台虚拟屏", Toast.LENGTH_LONG).show();
                Bridge.openAccessibilitySettings();
                return;
            }
            if (!Bridge.serviceReady()) {
                Toast.makeText(this, "无障碍已经开启，正在等服务连接，请再点一次", Toast.LENGTH_LONG).show();
                return;
            }
        }
        if (!gameInstalled()) {
            Toast.makeText(this, "没有找到游戏「蓝色星原：旅谣」", Toast.LENGTH_LONG).show();
            return;
        }
        Bridge.clearLogs();
        Bridge.addLog(prelude == null ? "开始今日日常" : prelude);
        Bridge.setState("正在启动…");
        Bridge.resetCancel();
        Intent intent = new Intent(this, BotService.class);
        intent.setAction("com.blue.auto.START");
        startForegroundService(intent);
        // 趁界面还在前台先把游戏拉到前台/虚拟屏，避免后台启动 Activity 的限制。
        Bridge.launchGame();
    }

    private boolean accessibilityEnabled() {
        if (Bridge.accessibilityReady()) return true;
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

    private String permissionSummary() {
        if (VirtualDisplayManager.isEnabled()) {
            if (!Shizuku.pingBinder()) return "Shizuku · 未运行";
            if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) return "Shizuku · 未授权";
            if (VirtualDisplayManager.isServiceReady()) return "Shizuku · 已就绪";
            if (VirtualDisplayManager.isBinding()) return "Shizuku · 正在连接…";
            String err = VirtualDisplayManager.getLastError();
            return err.isEmpty() ? "Shizuku · 等待连接" : "Shizuku · " + err;
        }
        return "无障碍 · " + (accessibilityEnabled() ? "已开启" : "未开启");
    }

    private static boolean containsAny(String text, String... keys) {
        if (text == null) return false;
        for (String k : keys) if (text.contains(k)) return true;
        return false;
    }

    private void refresh() {
        boolean running = Bridge.isRunning();
        String state = Bridge.getState();
        if (state == null || state.isEmpty()) state = "空闲";
        boolean failed = containsAny(state, "接管", "失败", "出错");

        // 首页
        if (stateView != null) {
            stateView.setText(state);
            boolean canSkip = !running && failedTask() != null;
            skipButton.setVisibility(canSkip ? View.VISIBLE : View.GONE);
            startButton.setEnabled(!running);
            startButton.setAlpha(running ? 0.55f : 1f);
            stopButton.setEnabled(running);
            stopButton.setAlpha(running ? 1f : 0.45f);
            if (running) {
                startButton.setText("正在运行…");
                hintView.setText(VirtualDisplayManager.isEnabled()
                        ? "虚拟屏运行中，手机可以正常使用；需要中断可点停止。"
                        : "请让手机停在游戏画面，不要手动操作；需要中断可点停止。");
            } else if (failed) {
                startButton.setText("继续未完成任务");
                hintView.setText("你处理完以后点「继续未完成任务」，蓝色会从断点接着做。");
            } else if (state.contains("完成")) {
                startButton.setText("再检查一次");
                hintView.setText("今天已经完成过了。再点一次只会快速核对，不会重复操作。");
            } else {
                startButton.setText("开始今日日常");
                hintView.setText("点开始后，蓝色会自己启动游戏并完成选中的任务：" + AppConfig.taskSummary(this));
            }
            if (modeSub != null) modeSub.setText(permissionSummary());
        }
        refreshPreview(running && currentTab == 0 && !runStateVisible);

        // 日志
        if (currentTab == 2) refreshLogs();

        // 设置状态
        if (gameClientSub != null) {
            gameClientSub.setText(gameInstalled() ? "官服 · 已找到" : "官服 · 手机上未找到");
        }
        if (permSub != null) permSub.setText(permissionSummary());
        if (virtualSub != null) {
            String status;
            if (pendingVirtualPermission) {
                status = "请在 Shizuku 弹窗里允许「蓝色」使用 Shizuku";
            } else {
                status = VirtualDisplayManager.statusText();
            }
            if (VirtualDisplayManager.isEnabled() && !running && VirtualDisplayManager.isServiceReady()) {
                status += "（开始后生效）";
            }
            virtualSub.setText(status);
        }
        if (runStateSub != null) {
            runStateSub.setText(running ? ("正在运行：" + state) : (failed ? ("需要接管：" + state) : ("当前没有任务在运行" + (state.contains("完成") ? "（今日已完成）" : ""))));
        }
        if (swVirtual != null) {
            updatingSwitches = true;
            swVirtual.setChecked(pendingVirtualPermission || VirtualDisplayManager.isEnabled());
            swVirtual.setEnabled(!running);
            updatingSwitches = false;
        }
        if (notifySub != null) {
            boolean enabled = notificationEnabled();
            notifySub.setText(enabled ? "已允许，可以在通知栏查看进度和停止" : "未允许，点击开启");
        }
        if (batterySub != null) {
            batterySub.setText(batteryUnrestricted()
                    ? "已不受系统省电限制，可以在后台运行"
                    : "当前受系统省电限制，点击设置为无限制 / 允许后台活动并允许自启动");
        }
        // 自动重连虚拟屏服务（Shizuku 可能稍晚就绪）
        if (VirtualDisplayManager.isEnabled() && !VirtualDisplayManager.isServiceReady()
                && !VirtualDisplayManager.isBinding()
                && Shizuku.pingBinder()
                && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
                && SystemClock.elapsedRealtime() - lastBindAttempt > 3000) {
            lastBindAttempt = SystemClock.elapsedRealtime();
            VirtualDisplayManager.ensureService();
        }
        if (runStateVisible) refreshRunState(running, state);
    }

    private boolean notificationEnabled() {
        try {
            android.app.NotificationManager nm =
                    (android.app.NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            return nm != null && nm.areNotificationsEnabled();
        } catch (Exception e) {
            return false;
        }
    }

    private boolean batteryUnrestricted() {
        try {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            return pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
        } catch (Exception e) {
            return false;
        }
    }

    private void refreshPreview(boolean allowed) {
        if (previewView == null || previewHint == null) return;
        boolean canPreview = allowed && Bridge.isRunning()
                && VirtualDisplayManager.isEnabled()
                && VirtualDisplayManager.isServiceReady();
        if (!canPreview) {
            if (previewView.getDrawable() != null) previewView.setImageDrawable(null);
            previewHint.setVisibility(View.VISIBLE);
            previewHint.setText(VirtualDisplayManager.isEnabled()
                    ? "虚拟屏未运行。开始后这里会显示虚拟屏里的游戏画面。"
                    : "虚拟屏未开启。到设置里开启后台虚拟屏后，这里会显示画面。");
            return;
        }
        long now = SystemClock.elapsedRealtime();
        if (previewBusy || now - lastPreviewAt < 1000) return;
        previewBusy = true;
        lastPreviewAt = now;
        previewExecutor.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    byte[] data = VirtualDisplayManager.captureBytes();
                    BitmapFactory.Options options = new BitmapFactory.Options();
                    options.inSampleSize = 2;
                    final Bitmap bitmap = BitmapFactory.decodeByteArray(data, 0, data.length, options);
                    if (bitmap != null) {
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                if (previewView != null) {
                                    previewView.setImageBitmap(bitmap);
                                    previewHint.setVisibility(View.GONE);
                                }
                            }
                        });
                    }
                } catch (Throwable ignored) {
                } finally {
                    previewBusy = false;
                }
            }
        });
    }

    // ====================================================================== state helpers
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

    private String taskLabel(String id) {
        if ("home".equals(id)) return "家园收取";
        if ("buy".equals(id)) return "买菜";
        if ("plant".equals(id)) return "种菜";
        if ("stamina".equals(id)) return "清体力";
        if ("handbook".equals(id)) return "游记手册";
        if ("activity".equals(id)) return "日常活跃";
        return id;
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

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_NOTIFICATIONS) {
            refresh();
        }
    }
}
