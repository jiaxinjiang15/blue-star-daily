package com.blue.auto;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.TimePicker;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/** 排班管理：一周概览 + 排班列表 + 添加/编辑（时间、星期、任务）。 */
public class ScheduleActivity extends Activity {
    private static final int BG = 0xFF071424;
    private static final int CARD = 0xFF10233D;
    private static final int CARD_EDGE = 0xFF1D3A5E;
    private static final int TEXT = 0xFFEAF3FF;
    private static final int MUTED = 0xFF92A9C6;
    private static final int ACCENT = 0xFF5AA9FF;
    private static final int ACCENT_DARK = 0xFF0E2340;

    private TextView weekView;
    private TextView nextView;
    private TextView exactNotice;
    private LinearLayout listBox;
    private List<ScheduleManager.Item> items = new ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setNavigationBarColor(BG);
        setContentView(buildUi());
    }

    @Override
    protected void onResume() {
        super.onResume();
        reload();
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
        view.setLineSpacing(0, 1.2f);
        return view;
    }

    private LinearLayout card() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(outlined(CARD, CARD_EDGE, 18));
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        return card;
    }

    private Button button(String label, int fill, int textColor, int edge, boolean outlined) {
        Button button = new Button(this);
        button.setText(label);
        button.setTextSize(16);
        button.setTextColor(textColor);
        button.setAllCaps(false);
        button.setStateListAnimator(null);
        button.setBackground(outlined ? outlined(fill, edge, 14) : box(fill, 14));
        button.setPadding(dp(10), 0, dp(10), 0);
        button.setMinHeight(dp(48));
        return button;
    }

    private Button smallButton(String label) {
        Button b = button(label, 0xFF1A2D45, TEXT, 0xFF365574, true);
        b.setTextSize(13);
        b.setMinHeight(dp(40));
        return b;
    }

    private LinearLayout.LayoutParams topMargin(int margin) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = margin;
        return params;
    }

    private View buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BG);
        scroll.setFillViewport(true);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(22), dp(18), dp(28));
        scroll.addView(root);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        Button back = button("‹ 返回", 0x00000000, MUTED, 0xFF294564, true);
        back.setMinHeight(dp(40));
        back.setTextSize(14);
        back.setPadding(dp(8), 0, dp(8), 0);
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        top.addView(back);
        TextView title = text("排班", 28, TEXT, true);
        title.setPadding(dp(12), 0, 0, 0);
        top.addView(title);
        root.addView(top);

        TextView intro = text("到点后自动启动游戏，按顺序运行选中的任务。时间与执行星期可以自由组合。", 12, MUTED, false);
        root.addView(intro, topMargin(dp(8)));

        exactNotice = text("", 12, 0xFFFFD6A5, false);
        exactNotice.setPadding(dp(12), dp(10), dp(12), dp(10));
        exactNotice.setBackground(outlined(0xFF2A2030, 0xFF5D3E2A, 14));
        exactNotice.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openExactAlarmSettings();
            }
        });
        root.addView(exactNotice, topMargin(dp(10)));

        LinearLayout weekCard = card();
        weekCard.addView(text("一周概览", 13, MUTED, false));
        weekView = text("", 13, TEXT, false);
        weekView.setTypeface(Typeface.MONOSPACE);
        weekView.setPadding(0, dp(8), 0, 0);
        weekCard.addView(weekView);
        nextView = text("", 14, ACCENT, true);
        nextView.setPadding(0, dp(10), 0, 0);
        weekCard.addView(nextView);
        root.addView(weekCard, topMargin(dp(12)));

        LinearLayout listCard = card();
        listCard.addView(text("已设置的排班", 13, MUTED, false));
        listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);
        listCard.addView(listBox, topMargin(dp(8)));
        Button add = button("+ 添加排班", ACCENT, 0xFF061426, ACCENT, false);
        add.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openEditDialog(new ScheduleManager.Item());
            }
        });
        listCard.addView(add, topMargin(dp(12)));
        root.addView(listCard, topMargin(dp(12)));

        TextView hint = text("说明：\n"
                + "• 同一时间、有重叠星期的排班不能同时存在。\n"
                + "• 到点时如果蓝色已经在运行任务，这一次会跳过并通知。\n"
                + "• 手机重启后会自动重新排闹钟。\n"
                + "• 建议把蓝色的电池策略设为「不限制」或允许后台运行，避免排班被系统延迟。", 12, MUTED, false);
        root.addView(hint, topMargin(dp(12)));

        Button appInfo = smallButton("打开应用信息（电池/自启动）");
        appInfo.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
                    i.setData(Uri.parse("package:" + getPackageName()));
                    startActivity(i);
                } catch (Exception e) {
                    Toast.makeText(ScheduleActivity.this, "打不开应用信息，请到系统设置里找「蓝色」", Toast.LENGTH_LONG).show();
                }
            }
        });
        root.addView(appInfo, topMargin(dp(10)));
        return scroll;
    }

    private void openExactAlarmSettings() {
        if (Build.VERSION.SDK_INT >= 31) {
            try {
                Intent i = new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM);
                i.setData(Uri.parse("package:" + getPackageName()));
                startActivity(i);
                return;
            } catch (Exception ignored) {
            }
        }
        Toast.makeText(this, "请到系统设置 → 应用 → 特别权限里允许「闹钟和提醒」", Toast.LENGTH_LONG).show();
    }

    private void reload() {
        items = ScheduleManager.load(this);
        boolean showNotice = Build.VERSION.SDK_INT >= 31 && !ScheduleManager.canExact(this);
        exactNotice.setVisibility(showNotice ? View.VISIBLE : View.GONE);
        if (showNotice) {
            exactNotice.setText("精确闹钟未授权：排班可能晚一点触发。点这里去授权「闹钟和提醒」。");
        }
        buildWeek();
        nextView.setText("下次运行：" + ScheduleManager.nextSummary(this));
        rebuildList();
        ScheduleManager.rescheduleAll(this);
    }

    private void buildWeek() {
        Calendar today = Calendar.getInstance();
        StringBuilder sb = new StringBuilder();
        for (int d = 0; d < 7; d++) {
            Calendar cal = (Calendar) today.clone();
            cal.add(Calendar.DAY_OF_YEAR, d);
            int idx = (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7;
            String day = ScheduleManager.WEEKDAY_FULL[idx]
                    + (d == 0 ? "（今天）" : "") + "  "
                    + String.format(Locale.US, "%02d-%02d", cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH));
            sb.append(day).append("\n");
            boolean any = false;
            for (ScheduleManager.Item it : items) {
                if (!it.enabled || !it.weekdays[idx]) continue;
                sb.append("   ").append(ScheduleManager.timeText(it)).append("  ").append(it.name).append("\n");
                any = true;
            }
            if (!any) sb.append("   —\n");
        }
        weekView.setText(sb.toString());
    }

    private void rebuildList() {
        listBox.removeAllViews();
        if (items.isEmpty()) {
            listBox.addView(text("还没有排班。点下面「添加排班」把每天的任务排进去。", 14, MUTED, false));
            return;
        }
        long now = System.currentTimeMillis();
        for (int i = 0; i < items.size(); i++) {
            final int index = i;
            final ScheduleManager.Item it = items.get(i);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);

            LinearLayout line1 = new LinearLayout(this);
            line1.setOrientation(LinearLayout.HORIZONTAL);
            line1.setGravity(Gravity.CENTER_VERTICAL);
            final CheckBox enable = new CheckBox(this);
            enable.setText(ScheduleManager.timeText(it) + "  " + it.name);
            enable.setTextSize(17);
            enable.setTextColor(TEXT);
            enable.setChecked(it.enabled);
            enable.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
                @Override
                public void onCheckedChanged(android.widget.CompoundButton buttonView, boolean isChecked) {
                    it.enabled = isChecked;
                    ScheduleManager.save(ScheduleActivity.this, items);
                    ScheduleManager.rescheduleAll(ScheduleActivity.this);
                    buildWeek();
                    nextView.setText("下次运行：" + ScheduleManager.nextSummary(ScheduleActivity.this));
                }
            });
            line1.addView(enable, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            long at = it.enabled ? ScheduleManager.nextAt(it, now) : -1;
            TextView next = text(it.enabled ? (at > 0 ? "下次：" + ScheduleManager.formatWhen(at, now) : "") : "已暂停",
                    12, MUTED, false);
            line1.addView(next);
            row.addView(line1);

            TextView detail = text(ScheduleManager.weekdayText(it) + " · " + ScheduleManager.tasksText(it), 13, MUTED, false);
            detail.setPadding(dp(8), 0, 0, dp(4));
            row.addView(detail);

            LinearLayout btns = new LinearLayout(this);
            btns.setOrientation(LinearLayout.HORIZONTAL);
            Button edit = smallButton("编辑");
            edit.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openEditDialog(it);
                }
            });
            btns.addView(edit, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            Button up = smallButton("上移");
            up.setEnabled(i > 0);
            up.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (index <= 0) return;
                    ScheduleManager.Item a = items.remove(index);
                    items.add(index - 1, a);
                    ScheduleManager.save(ScheduleActivity.this, items);
                    reload();
                }
            });
            LinearLayout.LayoutParams lpUp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lpUp.leftMargin = dp(6);
            btns.addView(up, lpUp);

            Button down = smallButton("下移");
            down.setEnabled(i < items.size() - 1);
            down.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (index >= items.size() - 1) return;
                    ScheduleManager.Item a = items.remove(index);
                    items.add(index + 1, a);
                    ScheduleManager.save(ScheduleActivity.this, items);
                    reload();
                }
            });
            LinearLayout.LayoutParams lpDown = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lpDown.leftMargin = dp(6);
            btns.addView(down, lpDown);

            Button del = smallButton("删除");
            del.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    new AlertDialog.Builder(ScheduleActivity.this)
                            .setTitle("删除排班")
                            .setMessage("确定删除「" + it.name + "」吗？")
                            .setPositiveButton("删除", new android.content.DialogInterface.OnClickListener() {
                                @Override
                                public void onClick(android.content.DialogInterface dialog, int which) {
                                    items.remove(it);
                                    ScheduleManager.save(ScheduleActivity.this, items);
                                    reload();
                                }
                            })
                            .setNegativeButton("取消", null)
                            .show();
                }
            });
            LinearLayout.LayoutParams lpDel = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lpDel.leftMargin = dp(6);
            btns.addView(del, lpDel);
            row.addView(btns);

            listBox.addView(row);
            if (i < items.size() - 1) {
                View line = new View(this);
                line.setBackgroundColor(CARD_EDGE);
                LinearLayout.LayoutParams lpLine = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
                lpLine.topMargin = dp(8);
                lpLine.bottomMargin = dp(8);
                listBox.addView(line, lpLine);
            }
        }
    }

    private void openEditDialog(ScheduleManager.Item source) {
        final ScheduleManager.Item edit = source.copy();
        final boolean existing;
        boolean found = false;
        for (ScheduleManager.Item it : items) {
            if (it.id.equals(edit.id)) {
                found = true;
                break;
            }
        }
        existing = found;
        final boolean[] initialTasks = new boolean[ScheduleManager.TASK_IDS.length];
        for (int i = 0; i < initialTasks.length; i++) {
            initialTasks[i] = edit.tasks.isEmpty() || edit.tasks.contains(ScheduleManager.TASK_IDS[i]);
        }
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(18);
        col.setPadding(pad, dp(10), pad, dp(4));

        col.addView(text("名称", 13, MUTED, false));
        final EditText name = new EditText(this);
        name.setText(edit.name);
        name.setHint("例如：日常");
        name.setTextColor(TEXT);
        name.setHintTextColor(MUTED);
        col.addView(name);

        col.addView(text("启动时间", 13, MUTED, false));
        final TimePicker time = new TimePicker(this);
        time.setIs24HourView(true);
        time.setHour(edit.hour);
        time.setMinute(edit.minute);
        col.addView(time);

        col.addView(text("执行星期", 13, MUTED, false));
        final CheckBox[] weekdays = new CheckBox[7];
        LinearLayout row1 = new LinearLayout(this);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < 7; i++) {
            CheckBox cb = new CheckBox(this);
            cb.setText(ScheduleManager.WEEKDAY_FULL[i]);
            cb.setTextColor(TEXT);
            cb.setChecked(edit.weekdays[i]);
            weekdays[i] = cb;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i < 4) row1.addView(cb, lp);
            else row2.addView(cb, lp);
        }
        col.addView(row1);
        col.addView(row2);
        Button everyday = smallButton("每天（全部选中）");
        everyday.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                for (CheckBox cb : weekdays) cb.setChecked(true);
            }
        });
        col.addView(everyday);

        col.addView(text("任务（按固定顺序执行）", 13, MUTED, false));
        final CheckBox[] taskChecks = new CheckBox[ScheduleManager.TASK_IDS.length];
        for (int i = 0; i < ScheduleManager.TASK_IDS.length; i++) {
            CheckBox cb = new CheckBox(this);
            cb.setText(ScheduleManager.TASK_TITLES[i]);
            cb.setTextColor(TEXT);
            cb.setChecked(initialTasks[i]);
            taskChecks[i] = cb;
            col.addView(cb);
        }

        final CheckBox enabled = new CheckBox(this);
        enabled.setText("启用");
        enabled.setTextColor(TEXT);
        enabled.setChecked(edit.enabled);
        col.addView(enabled);

        ScrollView sv = new ScrollView(this);
        sv.addView(col);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(existing ? "编辑排班" : "添加排班")
                .setView(sv)
                .setPositiveButton("保存", null)
                .setNegativeButton("取消", null)
                .create();
        dialog.setOnShowListener(new android.content.DialogInterface.OnShowListener() {
            @Override
            public void onShow(android.content.DialogInterface d) {
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        String nm = name.getText().toString().trim();
                        if (nm.isEmpty()) nm = "日常";
                        boolean[] w = new boolean[7];
                        boolean anyDay = false;
                        for (int i = 0; i < 7; i++) {
                            w[i] = weekdays[i].isChecked();
                            anyDay |= w[i];
                        }
                        if (!anyDay) {
                            Toast.makeText(ScheduleActivity.this, "至少选择一个执行星期", Toast.LENGTH_SHORT).show();
                            return;
                        }
                        List<String> tasks = new ArrayList<>();
                        for (int i = 0; i < taskChecks.length; i++) {
                            if (taskChecks[i].isChecked()) tasks.add(ScheduleManager.TASK_IDS[i]);
                        }
                        if (tasks.isEmpty()) {
                            Toast.makeText(ScheduleActivity.this, "至少选择一个任务", Toast.LENGTH_SHORT).show();
                            return;
                        }
                        edit.name = nm;
                        edit.hour = time.getHour();
                        edit.minute = time.getMinute();
                        edit.weekdays = w;
                        edit.tasks = tasks;
                        edit.enabled = enabled.isChecked();
                        ScheduleManager.Item conflict = ScheduleManager.conflict(items, edit);
                        if (conflict != null) {
                            Toast.makeText(ScheduleActivity.this,
                                    "和排班「" + conflict.name + "」时间重叠（" + ScheduleManager.weekdayText(conflict)
                                            + " " + ScheduleManager.timeText(conflict) + "）",
                                    Toast.LENGTH_LONG).show();
                            return;
                        }
                        boolean replaced = false;
                        for (int i = 0; i < items.size(); i++) {
                            if (items.get(i).id.equals(edit.id)) {
                                items.set(i, edit);
                                replaced = true;
                                break;
                            }
                        }
                        if (!replaced) items.add(edit);
                        ScheduleManager.save(ScheduleActivity.this, items);
                        dialog.dismiss();
                        reload();
                    }
                });
            }
        });
        dialog.show();
    }
}
