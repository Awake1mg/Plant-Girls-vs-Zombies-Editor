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
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Optional landscape-friendly floating panel: a draggable bubble above the
 * running game that can inject sun and rewrite the whole live seed lineup
 * through the same IronPython bridge used by the experimental live page.
 */
public class FloatingModService extends Service {
    static volatile boolean running = false;

    private static final int ACCENT = 0xFF1B7A5C;
    private static final int ACCENT_DARK = 0xFF124736;
    private static final int ACCENT_SOFT = 0xFFE8F5EF;
    private static final int ACCENT_BORDER = 0xFFBFE0D0;
    private static final int INK = 0xFF1B2A23;
    private static final int MUTED = 0xFF6C7A72;
    private static final int DANGER = 0xFFB24B40;
    private static final int WARN = 0xFF8A5B12;
    private static final int WARN_SOFT = 0xFFFFF7E8;
    private static final int WARN_BORDER = 0xFFF1E1BD;
    private static final int WHITE = 0xFFFFFFFF;

    private static final int[] QUICK_PLANTS = {1, 0, 5, 7, 4, 3, 6, 20, 30};
    private static final String[] QUICK_NAMES = {"向日葵", "豌豆射手", "寒冰射手", "双发射手", "土豆雷", "坚果墙", "大嘴花", "火爆辣椒", "南瓜壳"};

    private WindowManager windowManager;
    private LinearLayout root;
    private LinearLayout panel;
    private TextView bubble;
    private TextView statusView;
    private TextView resultView;
    private TextView plantButton;
    private WindowManager.LayoutParams params;
    private Handler handler;
    private boolean polling = false;
    private boolean busy = false;
    private int quickIndex = 0;
    private float density;

    private final Runnable poller = new Runnable() {
        @Override public void run() {
            if (!running) return;
            if (!polling && !busy) {
                polling = true;
                new Thread(new Runnable() {
                    @Override public void run() {
                        final LiveBridge.Snapshot snap = LiveBridge.snapshot(1700);
                        handler.post(new Runnable() {
                            @Override public void run() {
                                polling = false;
                                applySnapshot(snap);
                            }
                        });
                    }
                }, "pgvz-float-poll").start();
            }
            handler.postDelayed(this, 1500);
        }
    };

    private int dp(float v) {
        return Math.round(v * density);
    }

    private GradientDrawable rounded(int fill, float radiusDp, float strokeDp, int strokeColor) {
        GradientDrawable shape = new GradientDrawable();
        shape.setShape(GradientDrawable.RECTANGLE);
        shape.setColor(fill);
        shape.setCornerRadius(dp(radiusDp));
        if (strokeDp > 0f) shape.setStroke(Math.max(1, dp(strokeDp)), strokeColor);
        return shape;
    }

    private StateListDrawable pressBg(int normal, int pressed, float radiusDp, float strokeDp, int strokeColor) {
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_pressed}, rounded(pressed, radiusDp, strokeDp, strokeColor));
        states.addState(new int[]{}, rounded(normal, radiusDp, strokeDp, strokeColor));
        return states;
    }

    private TextView text(String value, float sizeSp, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp);
        view.setTextColor(color);
        view.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        return view;
    }

    private TextView button(String value, int normal, int pressed, int fg, int strokeColor, float heightDp) {
        TextView view = text(value, 13.5f, fg, true);
        view.setGravity(Gravity.CENTER);
        view.setSingleLine(true);
        view.setIncludeFontPadding(false);
        view.setPadding(dp(12), 0, dp(12), 0);
        view.setBackground(pressBg(normal, pressed, heightDp / 2f, 1f, strokeColor));
        view.setClickable(true);
        view.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(heightDp)));
        return view;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        running = true;
        density = getResources().getDisplayMetrics().density;
        handler = new Handler(Looper.getMainLooper());
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        startInForeground();
        addOverlay();
        handler.post(poller);
    }

    private void startInForeground() {
        String channelId = "pgvz_floating";
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            NotificationChannel channel = new NotificationChannel(channelId, "悬浮修改窗", NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("保持悬浮修改窗在游戏上方运行");
            nm.createNotificationChannel(channel);
        }
        Intent open = new Intent(this, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
        PendingIntent pending = PendingIntent.getActivity(this, 23, open, flags);
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, channelId) : new Notification.Builder(this);
        builder.setSmallIcon(R.drawable.pgvz_icon).setContentTitle("植物娘存档修改器 · 悬浮窗").setContentText("点按返回编辑器；拖动悬浮球可移动位置").setContentIntent(pending).setOngoing(true);
        startForeground(0x5056, builder.build());
    }

    private void addOverlay() {
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.END);
        root.setPadding(dp(6), dp(6), dp(6), dp(6));

        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(14), dp(11), dp(14), dp(12));
        panel.setBackground(rounded(0xF5FFFFFF, 16, 1.5f, ACCENT_BORDER));
        panel.setLayoutParams(new LinearLayout.LayoutParams(dp(288), LinearLayout.LayoutParams.WRAP_CONTENT));
        panel.setVisibility(View.GONE);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text("悬浮修改 · 实验", 15.5f, ACCENT_DARK, true);
        head.addView(title, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView close = text("收起", 12.5f, MUTED, true);
        close.setPadding(dp(8), dp(2), 0, dp(2));
        close.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { togglePanel(false); } });
        head.addView(close);
        panel.addView(head);

        statusView = text("自动检测中…", 12.5f, MUTED, true);
        statusView.setPadding(0, dp(4), 0, dp(6));
        panel.addView(statusView);

        TextView sun = button("无限阳光 · 写入 9990", ACCENT, 0xFF16654C, WHITE, ACCENT, 38);
        sun.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { quickSun(); } });
        panel.addView(sun);

        plantButton = button("目标植物：" + QUICK_NAMES[quickIndex] + " ▾", ACCENT_SOFT, 0xFFD8ECE2, ACCENT_DARK, ACCENT_BORDER, 36);
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(36));
        pp.setMargins(0, dp(7), 0, 0);
        plantButton.setLayoutParams(pp);
        plantButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                quickIndex = (quickIndex + 1) % QUICK_NAMES.length;
                plantButton.setText("目标植物：" + QUICK_NAMES[quickIndex] + " ▾");
            }
        });
        panel.addView(plantButton);

        TextView apply = button("写入全部实时卡槽", WARN_SOFT, 0xFFF6EBCB, WARN, WARN_BORDER, 38);
        LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(38));
        ap.setMargins(0, dp(6), 0, 0);
        apply.setLayoutParams(ap);
        apply.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { quickLineup(); } });
        panel.addView(apply);

        resultView = text("自动检测游戏运行，无需手动连接。", 12, MUTED, false);
        resultView.setPadding(0, dp(6), 0, 0);
        resultView.setLineSpacing(0, 1.08f);
        panel.addView(resultView);
        root.addView(panel);

        bubble = text("修", 20, WHITE, true);
        bubble.setGravity(Gravity.CENTER);
        bubble.setIncludeFontPadding(false);
        bubble.setBackground(pressBg(ACCENT, 0xFF16654C, 24, 1.5f, 0xFF7FD2B5));
        bubble.setElevation(dp(5));
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(dp(48), dp(48));
        bp.gravity = Gravity.END;
        bp.setMargins(0, dp(7), 0, 0);
        bubble.setLayoutParams(bp);
        root.addView(bubble);

        params = new WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.START;
        params.x = dp(12);
        params.y = dp(260);
        bubble.setOnTouchListener(new View.OnTouchListener() {
            private float downX, downY;
            private int startX, startY;
            private boolean moved;
            @Override public boolean onTouch(View v, MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = event.getRawX(); downY = event.getRawY();
                        startX = params.x; startY = params.y; moved = false; return true;
                    case MotionEvent.ACTION_MOVE:
                        float dx = event.getRawX() - downX, dy = event.getRawY() - downY;
                        if (Math.abs(dx) > dp(5) || Math.abs(dy) > dp(5)) moved = true;
                        if (moved) {
                            params.x = startX + (int) dx; params.y = startY + (int) dy;
                            windowManager.updateViewLayout(root, params);
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (!moved) togglePanel(panel.getVisibility() != View.VISIBLE);
                        return true;
                    default:
                        return false;
                }
            }
        });
        windowManager.addView(root, params);
    }

    private void togglePanel(boolean show) {
        panel.setVisibility(show ? View.VISIBLE : View.GONE);
        if (show) resultView.setText("自动检测游戏运行，无需手动连接。");
    }

    private void applySnapshot(LiveBridge.Snapshot snap) {
        if (!running || statusView == null) return;
        if (!snap.available) {
            statusView.setText("自动检测：等待游戏运行…");
            statusView.setTextColor(MUTED);
        } else if (!snap.board) {
            statusView.setText("已检测到游戏 · 等待进入关卡");
            statusView.setTextColor(WARN);
        } else {
            statusView.setText("已自动连接 · 对局中 · 阳光 " + snap.sun);
            statusView.setTextColor(ACCENT);
        }
    }

    private void setBusy(boolean value) {
        busy = value;
        if (bubble != null) bubble.setAlpha(value ? 0.6f : 1f);
    }

    private void showResult(final String text, final int color) {
        handler.post(new Runnable() {
            @Override public void run() {
                if (resultView != null) { resultView.setText(text); resultView.setTextColor(color); }
            }
        });
    }

    private void quickSun() {
        if (busy) return;
        setBusy(true);
        showResult("正在注入阳光…", WARN);
        new Thread(new Runnable() {
            @Override public void run() {
                final LiveBridge.Result result = LiveBridge.injectSun(9990);
                setBusy(false);
                if (result.ok) showResult("✓ 阳光已写为 " + result.text + "（仅本次对局）", ACCENT_DARK);
                else showResult(friendly(result.text), DANGER);
            }
        }, "pgvz-float-sun").start();
    }

    private void quickLineup() {
        if (busy) return;
        setBusy(true);
        final int seed = QUICK_PLANTS[quickIndex];
        final String name = QUICK_NAMES[quickIndex];
        showResult("正在写入全部卡槽 → " + name + " …", WARN);
        new Thread(new Runnable() {
            @Override public void run() {
                final LiveBridge.Result result = LiveBridge.setAllSeedPackets(seed);
                setBusy(false);
                if (result.ok) showResult("✓ 已将 " + result.text + " 个实时卡槽全部写为 " + name, ACCENT_DARK);
                else showResult(friendly(result.text), DANGER);
            }
        }, "pgvz-float-lineup").start();
    }

    private String friendly(String raw) {
        if (raw == null) return "未知错误";
        if (raw.contains("NO_BOARD")) return "尚未进入关卡，请先进入任意关卡。";
        if (raw.contains("NO_BANK") || raw.contains("SLOT_EMPTY")) return "当前关卡没有可用的固定种子银行。";
        if (raw.contains("未检测到") || raw.contains("超时")) return raw;
        return "写入失败：" + raw;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        running = false;
        if (handler != null) handler.removeCallbacksAndMessages(null);
        if (windowManager != null && root != null) {
            try { windowManager.removeView(root); } catch (Exception ignored) { }
        }
        super.onDestroy();
    }
}
