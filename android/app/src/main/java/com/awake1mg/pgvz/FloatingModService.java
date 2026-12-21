package com.awake1mg.pgvz;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 悬浮版“阵容编辑器”。和主界面共用 LiveBridge / live_agent.py：
 * 四个持续开关、10 槽阵容与模仿者、保存阵容、整行整列种植、自定义出怪与清除。
 * 展开时获取焦点以便使用下拉框；收起时只保留可拖动的“修”悬浮球。
 */
public class FloatingModService extends Service {
    static volatile boolean running = false;
    private static final int ACCENT = 0xFF1B7A5C, ACCENT_DARK = 0xFF124736;
    private static final int ACCENT_SOFT = 0xFFE8F5EF, ACCENT_BORDER = 0xFFBFE0D0;
    private static final int INK = 0xFF1B2A23, MUTED = 0xFF6C7A72, DANGER = 0xFFB24B40;
    private static final int WARN = 0xFF8A5B12, WARN_SOFT = 0xFFFFF7E8, WARN_BORDER = 0xFFF1E1BD;
    private static final int WHITE = 0xFFFFFFFF, BORDER = 0xFFE2E8E2, BORDER_STRONG = 0xFFCCD8D0;
    private static final int SURFACE_SOFT = 0xFFF7F9F6;

    private WindowManager windowManager;
    private LinearLayout root, panel;
    private ScrollView scroll;
    private TextView bubble, statusView, resultView;
    private Switch[] switches = new Switch[4];
    private Spinner targetSpinner, batchPlant, batchRow, batchCol, zombieSpinner, patternSpinner, zombieRow, zombieCount;
    private Spinner[] slotSpinners = new Spinner[10];
    private ArrayAdapter<String>[] slotAdapters = new ArrayAdapter[10];
    private int[] displayedSeed = new int[10];
    private WindowManager.LayoutParams params;
    private Handler handler;
    private boolean polling = false, busy = false, syncing = false, expanded = false;
    private int targetSeed = 0, widthDp = 532;
    private float density;
    private final int[] quickPlants = {1, 0, 5, 7, 4, 3, 6, 20, 30};

    private final Runnable poller = new Runnable() {
        @Override public void run() {
            if (!running) return;
            if (!polling && !busy) {
                polling = true;
                new Thread(new Runnable() {
                    @Override public void run() {
                        final LiveBridge.Snapshot snap = LiveBridge.snapshot(1700);
                        handler.post(new Runnable() { @Override public void run() { polling = false; if (running) applySnapshot(snap); } });
                    }
                }, "pgvz-float-poll").start();
            }
            handler.postDelayed(this, 1500);
        }
    };

    private int dp(float v) { return Math.round(v * density); }
    private GradientDrawable rounded(int fill, float radiusDp, float strokeDp, int strokeColor) {
        GradientDrawable shape = new GradientDrawable(); shape.setColor(fill); shape.setCornerRadius(dp(radiusDp));
        if (strokeDp > 0) shape.setStroke(Math.max(1, dp(strokeDp)), strokeColor); return shape;
    }
    private StateListDrawable pressBg(int normal, int pressed, float radiusDp, float strokeDp, int strokeColor) {
        StateListDrawable s = new StateListDrawable(); s.addState(new int[]{android.R.attr.state_pressed}, rounded(pressed, radiusDp, strokeDp, strokeColor)); s.addState(new int[]{}, rounded(normal, radiusDp, strokeDp, strokeColor)); return s;
    }
    private TextView text(String value, float sizeSp, int color, boolean bold) {
        TextView v = new TextView(this); v.setText(value); v.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp); v.setTextColor(color); v.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT); return v;
    }
    private LinearLayout.LayoutParams lp(int w, int h, int l, int t, int r, int b) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h); p.setMargins(dp(l), dp(t), dp(r), dp(b)); return p;
    }
    private TextView button(String value, int normal, int pressed, int fg, int strokeColor, int heightDp) {
        TextView v = text(value, 12.2f, fg, true); v.setGravity(Gravity.CENTER); v.setSingleLine(true); v.setIncludeFontPadding(false);
        v.setPadding(dp(9), 0, dp(9), 0); v.setBackground(pressBg(normal, pressed, 8, 1, strokeColor)); v.setClickable(true); v.setFocusable(true); return v;
    }
    private TextView smallButton(String value, int style) {
        int normal, pressed, fg, stroke;
        if (style == 0) { normal = ACCENT; pressed = 0xFF16654C; fg = WHITE; stroke = ACCENT; }
        else if (style == 1) { normal = WARN_SOFT; pressed = 0xFFF6EBCB; fg = WARN; stroke = WARN_BORDER; }
        else { normal = ACCENT_SOFT; pressed = 0xFFD8ECE2; fg = ACCENT_DARK; stroke = ACCENT_BORDER; }
        return button(value, normal, pressed, fg, stroke, 31);
    }
    private ArrayAdapter<String> adapter(String[] values, final float sizeSp) {
        return new ArrayAdapter<String>(this, android.R.layout.simple_spinner_item, values) {
            @Override public View getView(int position, View convertView, ViewGroup parent) {
                TextView tv = (TextView) super.getView(position, convertView, parent); tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp); tv.setTextColor(INK); tv.setSingleLine(true); tv.setEllipsize(android.text.TextUtils.TruncateAt.END); tv.setPadding(0, 0, 0, 0); return tv;
            }
            @Override public View getDropDownView(int position, View convertView, ViewGroup parent) {
                TextView tv = (TextView) super.getDropDownView(position, convertView, parent); tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14); tv.setTextColor(INK); tv.setPadding(dp(12), dp(8), dp(12), dp(8)); return tv;
            }
        };
    }
    private Spinner spinner(String[] values, int selected, int widthDp, float sizeSp) {
        Spinner s = new Spinner(this); ArrayAdapter<String> a = adapter(values, sizeSp); a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        s.setAdapter(a); s.setSelection(selected, false); s.setBackground(rounded(WHITE, 6, 1, BORDER_STRONG)); s.setPadding(dp(4), 0, dp(2), 0);
        s.setLayoutParams(new LinearLayout.LayoutParams(widthDp < 0 ? ViewGroup.LayoutParams.WRAP_CONTENT : dp(widthDp), dp(30))); return s;
    }
    private String[] arrows(String[] values) { String[] out = new String[values.length]; for (int i = 0; i < values.length; i++) out[i] = values[i] + " ▾"; return out; }
    private String[] range(int from, int to) { String[] out = new String[to - from + 1]; for (int i = from; i <= to; i++) out[i - from] = String.valueOf(i); return out; }

    @Override public void onCreate() {
        super.onCreate(); running = true; density = getResources().getDisplayMetrics().density; handler = new Handler(Looper.getMainLooper());
        LiveBridge.init(this); windowManager = (WindowManager) getSystemService(WINDOW_SERVICE); startInForeground(); addOverlay(); handler.post(poller);
    }

    private void startInForeground() {
        String id = "pgvz_floating";
        if (Build.VERSION.SDK_INT >= 26) { NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE); NotificationChannel ch = new NotificationChannel(id, "悬浮修改窗", NotificationManager.IMPORTANCE_LOW); ch.setDescription("保持悬浮阵容编辑器在游戏上方运行"); nm.createNotificationChannel(ch); }
        Intent open = new Intent(this, MainActivity.class); open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, id) : new Notification.Builder(this);
        b.setSmallIcon(R.drawable.pgvz_icon).setContentTitle("植物娘存档修改器 · 悬浮窗").setContentText("点按返回编辑器；拖动摇杆或“修”球可移动").setContentIntent(PendingIntent.getActivity(this, 23, open, flags)).setOngoing(true);
        startForeground(0x5056, b.build());
    }

    private void addOverlay() {
        root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL); root.setGravity(Gravity.END); root.setPadding(dp(5), dp(5), dp(5), dp(5));
        panel = new LinearLayout(this); panel.setOrientation(LinearLayout.VERTICAL); panel.setPadding(dp(12), dp(8), dp(12), dp(8));
        panel.setBackground(rounded(0xF7FFFFFF, 16, 1.5f, ACCENT_BORDER)); panel.setLayoutParams(new LinearLayout.LayoutParams(dp(widthDp), ViewGroup.LayoutParams.WRAP_CONTENT)); panel.setVisibility(View.GONE);
        LinearLayout head = new LinearLayout(this); head.setOrientation(LinearLayout.HORIZONTAL); head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text("阵容编辑器 · 悬浮窗", 15.5f, ACCENT_DARK, true); head.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        statusView = text("自动检测中…", 11.8f, MUTED, true); statusView.setSingleLine(true); statusView.setEllipsize(android.text.TextUtils.TruncateAt.END); head.addView(statusView, new LinearLayout.LayoutParams(dp(215), ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView collapse = text("收起", 12.5f, MUTED, true); collapse.setPadding(dp(10), dp(3), dp(2), dp(3)); collapse.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { togglePanel(false); } }); head.addView(collapse); panel.addView(head);

        scroll = new ScrollView(this); scroll.setVerticalScrollBarEnabled(false); scroll.setOverScrollMode(View.OVER_SCROLL_NEVER); scroll.setFillViewport(true); scroll.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(420))); panel.addView(scroll);
        LinearLayout body = new LinearLayout(this); body.setOrientation(LinearLayout.VERTICAL); scroll.addView(body, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 4 个持续开关（同主界面的标题与说明）
        String[][] feats = {{"紫卡免前置", "升级卡同样生效，并免除阳光消耗与冷却"}, {"无限阳光", "阳光数量持续锁定为 9990"}, {"南瓜壳自动加梯", "陆路行上新出现的南瓜壳自动带上梯子"}, {"整行复制模式", "手动种下 1 株后，自动补齐同一行"}};
        for (int r = 0; r < 2; r++) {
            LinearLayout row = new LinearLayout(this); row.setOrientation(LinearLayout.HORIZONTAL);
            for (int c = 0; c < 2; c++) {
                final int index = r * 2 + c; LinearLayout card = new LinearLayout(this); card.setOrientation(LinearLayout.HORIZONTAL); card.setGravity(Gravity.CENTER_VERTICAL); card.setBackground(rounded(WHITE, 8, 1, BORDER)); card.setPadding(dp(9), dp(2), dp(4), dp(2));
                LinearLayout texts = new LinearLayout(this); texts.setOrientation(LinearLayout.VERTICAL); texts.addView(text(feats[index][0], 13.2f, INK, true)); TextView cap = text(feats[index][1], 10.5f, MUTED, false); cap.setSingleLine(true); cap.setEllipsize(android.text.TextUtils.TruncateAt.END); texts.addView(cap); card.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                Switch sw = new Switch(this); sw.setShowText(false); sw.setText(""); sw.setPadding(0, 0, 0, 0); sw.setMinimumWidth(dp(44)); sw.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() { @Override public void onCheckedChanged(CompoundButton b, boolean on) { if (!syncing) sendToggles(); } }); switches[index] = sw; card.addView(sw, new LinearLayout.LayoutParams(dp(47), dp(34)));
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, dp(46), 1f); clp.setMargins(c == 0 ? 0 : dp(3), r == 0 ? 0 : dp(3), c == 0 ? dp(3) : 0, 0); row.addView(card, clp);
            }
            body.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        // 阵容标题、模仿者目标、保存按钮
        LinearLayout lineupHead = new LinearLayout(this); lineupHead.setOrientation(LinearLayout.HORIZONTAL); lineupHead.setGravity(Gravity.CENTER_VERTICAL); lineupHead.setPadding(0, dp(6), 0, dp(3));
        lineupHead.addView(text("卡槽阵容", 14.5f, INK, true)); lineupHead.addView(text("选择即修改当前对局", 10.8f, MUTED, false), lp(-2, -2, 6, 0, 0, 0)); View sp0 = new View(this); lineupHead.addView(sp0, new LinearLayout.LayoutParams(0, 1, 1f));
        lineupHead.addView(text("模仿者", 10.8f, MUTED, false)); String[] plants = arrows(LiveBridge.PLANT_NAMES); targetSpinner = spinner(plants, 0, 108, 11.2f); targetSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() { @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) { if (!syncing) targetSeed = pos; } @Override public void onNothingSelected(AdapterView<?> p) { } }); lineupHead.addView(targetSpinner);
        TextView save = smallButton("保存当前阵容", 2); save.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { work("正在备份玩家文件并保存当前阵容…", new Work() { @Override public LiveBridge.Result run() { return LiveBridge.saveLineup(); } }); } }); lineupHead.addView(save, lp(-2, dp(31), 5, 0, 0, 0)); body.addView(lineupHead);

        // 5×2 实时卡槽
        Arrays.fill(displayedSeed, -1);
        for (int r = 0; r < 2; r++) {
            LinearLayout row = new LinearLayout(this); row.setOrientation(LinearLayout.HORIZONTAL);
            for (int c = 0; c < 5; c++) {
                final int index = r * 5 + c; LinearLayout card = new LinearLayout(this); card.setOrientation(LinearLayout.VERTICAL); card.setBackground(rounded(SURFACE_SOFT, 7, 1, BORDER)); card.setPadding(dp(4), dp(2), dp(4), dp(4)); card.addView(text("卡槽 " + (index + 1), 9.5f, MUTED, false));
                final Spinner s = new Spinner(this); ArrayAdapter<String> a = adapter(plants, 11.0f); a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item); s.setAdapter(a); s.setBackground(rounded(WHITE, 5, 1, BORDER_STRONG)); s.setPadding(dp(2), 0, dp(0), 0); s.setEnabled(false); s.setAlpha(0.55f);
                s.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() { @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) { if (syncing || displayedSeed[index] < 0 || pos == displayedSeed[index]) return; displayedSeed[index] = pos; changeSlot(index, pos, pos == 53 ? targetSeed : -1); } @Override public void onNothingSelected(AdapterView<?> p) { } });
                slotSpinners[index] = s; slotAdapters[index] = a; card.addView(s, lp(-1, dp(30), 0, 1, 0, 0));
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f); clp.setMargins(c == 0 ? 0 : dp(2), r == 0 ? 0 : dp(3), c == 4 ? 0 : dp(2), 0); row.addView(card, clp);
            }
            body.addView(row);
        }

        // 批量种植 + 自定义出怪
        LinearLayout tools = new LinearLayout(this); tools.setOrientation(LinearLayout.VERTICAL); tools.setBackground(rounded(SURFACE_SOFT, 8, 1, BORDER)); tools.setPadding(dp(8), dp(5), dp(8), dp(5));
        LinearLayout br = new LinearLayout(this); br.setOrientation(LinearLayout.HORIZONTAL); br.setGravity(Gravity.CENTER_VERTICAL); br.addView(text("批量种植", 12.2f, INK, true));
        batchPlant = spinner(plants, 1, 110, 11.2f); br.addView(batchPlant, lp(-2, dp(30), 5, 0, 0, 0)); br.addView(text("第", 11.2f, MUTED, false), lp(-2, -2, 5, 0, 2, 0)); batchRow = spinner(range(1, 6), 0, 54, 11.5f); br.addView(batchRow); br.addView(text("行", 11.2f, MUTED, false), lp(-2, -2, 3, 0, 3, 0));
        TextView fillRow = smallButton("种满整行", 1); fillRow.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { plantLine(true); } }); br.addView(fillRow);
        br.addView(text("第", 11.2f, MUTED, false), lp(-2, -2, 8, 0, 2, 0)); batchCol = spinner(range(1, 9), 4, 54, 11.5f); br.addView(batchCol); br.addView(text("列", 11.2f, MUTED, false), lp(-2, -2, 3, 0, 3, 0));
        TextView fillCol = smallButton("种满整列", 1); fillCol.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { plantLine(false); } }); br.addView(fillCol); tools.addView(br, lp(-1, -2, 0, 0, 0, 4));

        LinearLayout zr = new LinearLayout(this); zr.setOrientation(LinearLayout.HORIZONTAL); zr.setGravity(Gravity.CENTER_VERTICAL); zr.addView(text("自定义出怪", 12.2f, INK, true)); zombieSpinner = spinner(arrows(LiveBridge.ZOMBIE_NAMES), 0, 155, 11.2f); zr.addView(zombieSpinner, lp(-2, dp(30), 5, 0, 0, 0)); zr.addView(text("分布", 11.2f, MUTED, false), lp(-2, -2, 6, 0, 3, 0)); patternSpinner = spinner(new String[]{"指定单行", "各行均匀", "随机行"}, 0, 102, 11.2f); zr.addView(patternSpinner); patternSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() { @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) { if (zombieRow != null) { zombieRow.setEnabled(pos == 0); zombieRow.setAlpha(pos == 0 ? 1f : 0.45f); } } @Override public void onNothingSelected(AdapterView<?> p) { } }); tools.addView(zr);

        LinearLayout zr2 = new LinearLayout(this); zr2.setOrientation(LinearLayout.HORIZONTAL); zr2.setGravity(Gravity.CENTER_VERTICAL); zr2.setPadding(0, dp(4), 0, 0); zr2.addView(text("目标行", 11.2f, MUTED, false)); zombieRow = spinner(range(1, 6), 0, 58, 11.5f); zr2.addView(zombieRow, lp(-2, dp(30), 5, 0, 0, 0)); zr2.addView(text("数量", 11.2f, MUTED, false), lp(-2, -2, 8, 0, 4, 0)); zombieCount = spinner(range(1, 50), 5, 60, 11.5f); zr2.addView(zombieCount); View spacer = new View(this); zr2.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));
        TextView spawn = smallButton("生成僵尸", 0); spawn.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { spawnZombies(); } }); zr2.addView(spawn); TextView clear = button("清除僵尸", 0xFFFBECE9, 0xFFF2D7D1, DANGER, 0xFFF0D1CB, 31); clear.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { work("正在清除全部僵尸…", new Work() { @Override public LiveBridge.Result run() { return LiveBridge.clearZombies(); } }); } }); zr2.addView(clear, lp(-2, dp(31), 5, 0, 0, 0)); tools.addView(zr2);
        body.addView(tools, lp(-1, -2, 0, 5, 0, 0));

        resultView = text("自动检测游戏运行，无需手动连接。", 11.7f, MUTED, false); resultView.setLineSpacing(0, 1.05f); resultView.setBackground(rounded(0xFFEDF5F0, 7, 0, 0)); resultView.setPadding(dp(8), dp(5), dp(8), dp(5)); resultView.setMinHeight(dp(28)); body.addView(resultView, lp(-1, -2, 0, 5, 0, 0));

        bubble = text("修", 20, WHITE, true); bubble.setGravity(Gravity.CENTER); bubble.setIncludeFontPadding(false); bubble.setBackground(pressBg(ACCENT, 0xFF16654C, 24, 1.5f, 0xFF7FD2B5)); bubble.setElevation(dp(5)); LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(dp(48), dp(48)); bp.gravity = Gravity.END; bp.setMargins(0, dp(6), 0, 0); bubble.setLayoutParams(bp); root.addView(panel); root.addView(bubble);

        params = new WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT); params.gravity = Gravity.TOP | Gravity.START; params.x = dp(10); params.y = dp(260);
        bubble.setOnTouchListener(new View.OnTouchListener() {
            float downX, downY; int startX, startY; boolean moved;
            @Override public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN: downX = e.getRawX(); downY = e.getRawY(); startX = params.x; startY = params.y; moved = false; return true;
                    case MotionEvent.ACTION_MOVE: float dx = e.getRawX() - downX, dy = e.getRawY() - downY; if (Math.abs(dx) > dp(5) || Math.abs(dy) > dp(5)) moved = true; if (moved) { params.x = Math.max(0, startX + (int) dx); params.y = Math.max(0, startY + (int) dy); windowManager.updateViewLayout(root, params); } return true;
                    case MotionEvent.ACTION_UP: if (!moved) togglePanel(!expanded); return true; default: return false;
                }
            }
        });
        windowManager.addView(root, params);
    }

    private void togglePanel(boolean show) {
        expanded = show; panel.setVisibility(show ? View.VISIBLE : View.GONE);
        params.flags = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | (show ? 0 : WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
        if (show) { params.x = dp(8); params.y = dp(18); resultView.setText("自动检测游戏中，所有操作与主界面“阵容编辑器”同步。"); }
        windowManager.updateViewLayout(root, params);
    }

    private void applySnapshot(LiveBridge.Snapshot snap) {
        if (!running || statusView == null) return;
        syncing = true;
        if (!snap.available) {
            statusView.setText("自动检测：等待游戏运行…"); statusView.setTextColor(MUTED);
            for (Switch sw : switches) if (sw != null) sw.setChecked(false);
            for (int i = 0; i < 10; i++) markUnavailable(i); syncing = false; return;
        }
        boolean any = false; for (int i = 0; i < 10; i++) if (snap.packetSeed[i] >= 0) any = true;
        statusView.setText(snap.board && any ? "已自动连接 · 关卡内 · 阳光 " + snap.sun : "已检测到游戏 · " + (snap.board ? "等待进入对局" : "请进入关卡"));
        statusView.setTextColor(snap.board && any ? ACCENT : WARN);
        for (int i = 0; i < 4; i++) if (switches[i] != null && switches[i].isChecked() != snap.flags[i]) switches[i].setChecked(snap.flags[i]);
        for (int i = 0; i < 10; i++) {
            int seed = snap.packetSeed[i]; Spinner s = slotSpinners[i];
            if (seed >= 0 && seed < LiveBridge.PLANT_NAMES.length) {
                if (!Boolean.TRUE.equals(s.getTag())) { s.setAdapter(slotAdapters[i]); s.setTag(Boolean.TRUE); }
                if (displayedSeed[i] != seed) { s.setSelection(seed, false); displayedSeed[i] = seed; }
                s.setEnabled(true); s.setAlpha(1f);
            } else markUnavailable(i);
        }
        syncing = false;
    }
    private void markUnavailable(int i) {
        Spinner s = slotSpinners[i]; if (s == null) return;
        if (!Boolean.FALSE.equals(s.getTag())) { ArrayAdapter<String> a = new ArrayAdapter<String>(this, android.R.layout.simple_spinner_item, new String[]{"未进入关卡"}); s.setAdapter(a); s.setTag(Boolean.FALSE); }
        s.setEnabled(false); s.setAlpha(0.55f); displayedSeed[i] = -1;
    }

    private void showResult(final String value, final int color) { handler.post(new Runnable() { @Override public void run() { if (resultView != null) { resultView.setText(value); resultView.setTextColor(color); } } }); }
    private interface Work { LiveBridge.Result run(); }
    private void work(final String pending, final Work w) {
        if (busy) return; busy = true; bubble.setAlpha(0.6f); showResult(pending, WARN);
        new Thread(new Runnable() { @Override public void run() {
            final LiveBridge.Result r = w.run();
            handler.post(new Runnable() { @Override public void run() { busy = false; bubble.setAlpha(1f); showResult(r.ok ? r.text : "操作失败：" + r.text, r.ok ? ACCENT_DARK : DANGER); polling = true; new Thread(new Runnable() { @Override public void run() { final LiveBridge.Snapshot snap = LiveBridge.snapshot(1700); handler.post(new Runnable() { @Override public void run() { polling = false; if (running) applySnapshot(snap); } }); } }).start(); } });
        } }).start();
    }
    private void sendToggles() { if (syncing || busy) return; final boolean p = switches[0].isChecked(), sun = switches[1].isChecked(), ladder = switches[2].isChecked(), row = switches[3].isChecked(); work("正在同步实时开关…", new Work() { @Override public LiveBridge.Result run() { return LiveBridge.setToggles(p, sun, ladder, row); } }); }
    private void changeSlot(final int slot, final int seed, final int imitate) { work("正在修改卡槽 " + (slot + 1) + " …", new Work() { @Override public LiveBridge.Result run() { return LiveBridge.setSeedSlot(slot, seed, imitate); } }); }
    private void plantLine(final boolean row) {
        final int seed = batchPlant.getSelectedItemPosition(), imitate = seed == 53 ? targetSeed : -1; final int line = row ? batchRow.getSelectedItemPosition() : batchCol.getSelectedItemPosition();
        work(row ? "正在种满整行…" : "正在种满整列…", new Work() { @Override public LiveBridge.Result run() { return row ? LiveBridge.plantRow(line, seed, imitate) : LiveBridge.plantColumn(line, seed, imitate); } });
    }
    private void spawnZombies() {
        final int z = zombieSpinner.getSelectedItemPosition(), pat = patternSpinner.getSelectedItemPosition(), row = zombieRow.getSelectedItemPosition(), count = zombieCount.getSelectedItemPosition() + 1; final String[] ids = {"single", "uniform", "random"}; final String pattern = ids[Math.max(0, Math.min(2, pat))];
        work("正在生成自定义僵尸…", new Work() { @Override public LiveBridge.Result run() { return LiveBridge.spawnZombies(z, count, pattern, row); } });
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) { return START_STICKY; }
    @Override public IBinder onBind(Intent intent) { return null; }
    @Override public void onDestroy() {
        running = false; if (handler != null) handler.removeCallbacksAndMessages(null); if (windowManager != null && root != null) { try { windowManager.removeView(root); } catch (Exception ignored) { } } super.onDestroy();
    }
}
