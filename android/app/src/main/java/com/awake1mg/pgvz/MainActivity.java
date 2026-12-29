package com.awake1mg.pgvz;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ContentResolver;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.ArrayAdapter;
import android.widget.AdapterView;
import android.widget.CompoundButton;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 植物娘大战僵尸存档修改器 · Android 离线版 0.0.3
 *
 * Pure framework UI (no third-party libraries). The Android edition edits
 * offline user*.dat player profiles through the Storage Access Framework.
 * An experimental live page can additionally talk to the IronPython debug
 * service bundled with the Android game build (loopback only).
 */
public class MainActivity extends Activity {
    // Palette shared with the desktop editor.
    private static final int BG = 0xFFF4F6F3;
    private static final int CARD = 0xFFFFFFFF;
    private static final int SURFACE_SOFT = 0xFFF7F9F6;
    private static final int INK = 0xFF1B2A23;
    private static final int MUTED = 0xFF6C7A72;
    private static final int FAINT = 0xFF93A199;
    private static final int ACCENT = 0xFF1B7A5C;
    private static final int ACCENT_DARK = 0xFF124736;
    private static final int ACCENT_SOFT = 0xFFE8F5EF;
    private static final int ACCENT_SOFT_HOVER = 0xFFD8ECE2;
    private static final int ACCENT_BORDER = 0xFFBFE0D0;
    private static final int BORDER = 0xFFE2E8E2;
    private static final int BORDER_STRONG = 0xFFCCD8D0;
    private static final int DANGER = 0xFFB24B40;
    private static final int DANGER_SOFT = 0xFFFBECE9;
    private static final int DANGER_HOVER = 0xFFF2D7D1;
    private static final int DANGER_BORDER = 0xFFF0D1CB;
    private static final int WARN = 0xFF8A5B12;
    private static final int WARN_SOFT = 0xFFFFF7E8;
    private static final int WARN_BORDER = 0xFFF1E1BD;
    private static final int SIDEBAR = 0xFF123C2F;
    private static final int SIDEBAR_ACTIVE = 0xFF215B47;
    private static final int SIDEBAR_PRESSED = 0xFF1A4C3B;
    private static final int SIDEBAR_TEXT = 0xFFB9D1C3;
    private static final int SIDEBAR_MUTED = 0xFF7FA394;
    private static final int WHITE = 0xFFFFFFFF;
    private static final int TRANSPARENT = 0x00000000;

    private static final int STYLE_PRIMARY = 0;
    private static final int STYLE_SECONDARY = 1;
    private static final int STYLE_SOFT = 2;
    private static final int STYLE_DANGER = 3;
    private static final int STYLE_GHOST = 4;

    private static final int REQ_OPEN = 2301;
    private static final int REQ_EXPORT = 2302;
    private static final int REQ_OVERLAY = 2303;
    private static final String PREFS = "pgvz_editor_android";
    private static final String PREF_URI = "last_uri";

    private static final String[] PAGE_TITLES = {"阵容编辑器", "资源与进度", "解锁与模式", "保存方式"};

    private static final Map<String, String> NUMERIC_LABELS = new LinkedHashMap<String, String>();
    static {
        NUMERIC_LABELS.put("mCoins", "金币");
        NUMERIC_LABELS.put("mLevel", "当前冒险关卡");
        NUMERIC_LABELS.put("mFinishedAdventure", "已通关次数");
        NUMERIC_LABELS.put("mZombiesKilled", "击杀僵尸数");
        NUMERIC_LABELS.put("mMoneySpent", "累计消费金币");
        NUMERIC_LABELS.put("mPlayTimeActivePlayer", "游玩时间（活跃）");
        NUMERIC_LABELS.put("mPlayTimeInactivePlayer", "游玩时间（非活跃）");
        NUMERIC_LABELS.put("mMiniGamesUnlockable", "小游戏可解锁上限");
        NUMERIC_LABELS.put("mMiniGamesUnlocked", "小游戏已解锁数");
        NUMERIC_LABELS.put("mVasebreakerUnlocked", "解谜模式已解锁数");
        NUMERIC_LABELS.put("mIZombieUnlocked", "我是僵尸已解锁数");
    }

    private static final String[] BOOL_FIELDS = {
        "mHasUnlockedMinigames", "mHasUnlockedPuzzleMode",
        "mHasUnlockedSurvivalMode", "mAdventureModeHard",
        // Present only in newer saves (v17+/v18+); guarded on load/collect.
        "mClassicSeedChooser", "mCoinAutoCollect",
    };
    private static final String[] BOOL_LABELS = {
        "解锁迷你游戏", "解锁解谜模式", "解锁生存模式", "冒险困难模式",
        "经典选卡界面", "金币自动收集",
    };

    private float density;
    private boolean loading = true;
    private int currentPage = 0;
    private SaveFormat.ProfileSave parsed;
    private byte[] originalBytes;
    private Uri currentUri;
    private String displayName;
    private Boolean plantAllPending;
    private byte[] pendingExportBytes;

    private final Map<String, EditText> numericEdits = new LinkedHashMap<String, EditText>();
    private final Map<String, Switch> switchViews = new LinkedHashMap<String, Switch>();
    private EditText nameEdit;
    private TextView almanacValue;
    private TextView fileInfoView;
    private TextView[] navItems;
    private View[] pages;
    private View emptyState;

    private FrameLayout pageHost;
    private TextView headerMeta;
    private TextView statusText;
    private TextView[] summaryValues;
    private TextView btnReload;
    private TextView btnOpen;
    private TextView btnExport;
    private TextView btnOverwrite;
    private boolean livePolling = false;
    private boolean livePollerStarted = false;
    private boolean resumed = false;
    private Handler liveHandler;

    // ------------------------------------------------------------------
    // Lifecycle
    // ------------------------------------------------------------------
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        density = getResources().getDisplayMetrics().density;
        LiveBridge.init(this);
        Window window = getWindow();
        window.setStatusBarColor(SIDEBAR);
        window.setNavigationBarColor(BG);
        int flags = window.getDecorView().getSystemUiVisibility();
        flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
        flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        window.getDecorView().setSystemUiVisibility(flags);
        liveHandler = new Handler(Looper.getMainLooper());
        setContentView(buildRoot());
        restoreRecent();
        startLivePoller();
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        if (btnOverlay != null) {
            btnOverlay.setText(FloatingModService.running ? "关闭悬浮窗" : "开启悬浮窗");
        }
    }

    @Override
    protected void onPause() {
        resumed = false;
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (liveHandler != null) liveHandler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    // ------------------------------------------------------------------
    // Small view helpers
    // ------------------------------------------------------------------
    private int dp(float value) {
        return Math.round(value * density);
    }

    private GradientDrawable rounded(int fill, float radiusDp, float strokeDp, int strokeColor) {
        GradientDrawable shape = new GradientDrawable();
        shape.setShape(GradientDrawable.RECTANGLE);
        shape.setColor(fill);
        shape.setCornerRadius(dp(radiusDp));
        if (strokeDp > 0f) shape.setStroke(Math.max(1, dp(strokeDp)), strokeColor);
        return shape;
    }

    private StateListDrawable stateBg(int normal, int pressed, float radiusDp, float strokeDp, int strokeColor) {
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_pressed}, rounded(pressed, radiusDp, strokeDp, strokeColor));
        states.addState(new int[]{}, rounded(normal, radiusDp, strokeDp, strokeColor));
        return states;
    }

    private TextView label(String text, float sizeSp, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp);
        view.setTextColor(color);
        view.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        return view;
    }

    private LinearLayout.LayoutParams lp(int width, int height) {
        return new LinearLayout.LayoutParams(width, height);
    }

    private LinearLayout.LayoutParams lp(int width, int height, int l, int t, int r, int b) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(width, height);
        p.setMargins(dp(l), dp(t), dp(r), dp(b));
        return p;
    }

    private LinearLayout.LayoutParams weighted(float weight, int height) {
        return new LinearLayout.LayoutParams(0, height, weight);
    }

    private TextView pill(String text, int style, float heightDp, float textSp) {
        int normal, pressed, fg, strokeColor = 0;
        float strokeDp = 0f;
        switch (style) {
            case STYLE_PRIMARY:
                normal = ACCENT; pressed = 0xFF16654C; fg = WHITE; break;
            case STYLE_SECONDARY:
                normal = WHITE; pressed = 0xFFEDF5F0; fg = INK; strokeColor = BORDER_STRONG; strokeDp = 1f; break;
            case STYLE_SOFT:
                normal = ACCENT_SOFT; pressed = ACCENT_SOFT_HOVER; fg = ACCENT_DARK; strokeColor = ACCENT_BORDER; strokeDp = 1f; break;
            case STYLE_DANGER:
                normal = DANGER_SOFT; pressed = DANGER_HOVER; fg = DANGER; strokeColor = DANGER_BORDER; strokeDp = 1f; break;
            default:
                normal = TRANSPARENT; pressed = 0xFFE8F0EA; fg = MUTED; break;
        }
        TextView button = new TextView(this);
        button.setText(text);
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, textSp);
        button.setTypeface(Typeface.DEFAULT_BOLD);
        button.setTextColor(fg);
        button.setGravity(Gravity.CENTER);
        button.setSingleLine(true);
        button.setIncludeFontPadding(false);
        button.setPadding(dp(17), 0, dp(17), 0);
        button.setBackground(stateBg(normal, pressed, heightDp / 2f, strokeDp, strokeColor));
        button.setClickable(true);
        button.setFocusable(true);
        button.setLayoutParams(new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, dp(heightDp)));
        return button;
    }

    private void styleNavItem(TextView item, boolean active) {
        if (active) {
            item.setBackground(rounded(SIDEBAR_ACTIVE, 10, 0, 0));
            item.setTextColor(WHITE);
        } else {
            item.setBackground(stateBg(TRANSPARENT, SIDEBAR_PRESSED, 10, 0, 0));
            item.setTextColor(SIDEBAR_TEXT);
        }
    }

    // ------------------------------------------------------------------
    // Root layout: dark sidebar + light landscape workspace
    // ------------------------------------------------------------------
    private View buildRoot() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setBackgroundColor(BG);
        root.addView(buildSidebar());
        root.addView(buildMain());
        return root;
    }

    private View buildSidebar() {
        LinearLayout side = new LinearLayout(this);
        side.setOrientation(LinearLayout.VERTICAL);
        side.setBackgroundColor(SIDEBAR);
        side.setPadding(dp(14), dp(22), dp(14), dp(18));
        side.setLayoutParams(new LinearLayout.LayoutParams(dp(204), ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout brand = new LinearLayout(this);
        brand.setOrientation(LinearLayout.HORIZONTAL);
        brand.setGravity(Gravity.CENTER_VERTICAL);
        TextView mark = label("植", 20, WHITE, true);
        mark.setGravity(Gravity.CENTER);
        mark.setIncludeFontPadding(false);
        mark.setBackground(rounded(0xFF2B9B78, 12, 0, 0));
        brand.addView(mark, new LinearLayout.LayoutParams(dp(40), dp(40)));

        LinearLayout brandText = new LinearLayout(this);
        brandText.setOrientation(LinearLayout.VERTICAL);
        brandText.setPadding(dp(10), 0, 0, 0);
        brandText.setLayoutParams(new LinearLayout.LayoutParams(dp(136), ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView brandTitle = label("植物娘大战僵尸", 14.5f, WHITE, true);
        brandTitle.setSingleLine(true);
        brandText.addView(brandTitle);
        brandText.addView(label("存档修改器", 11, SIDEBAR_MUTED, false), lp(-2, -2, 0, 2, 0, 0));
        brand.addView(brandText);
        brand.setLayoutParams(lp(-1, -2, 0, 0, 0, 22));
        side.addView(brand);

        navItems = new TextView[PAGE_TITLES.length];
        for (int i = 0; i < PAGE_TITLES.length; i++) {
            final int page = i;
            TextView item = label(PAGE_TITLES[i], 14, SIDEBAR_TEXT, true);
            item.setGravity(Gravity.CENTER_VERTICAL);
            item.setPadding(dp(18), 0, dp(10), 0);
            item.setClickable(true);
            item.setFocusable(true);
            item.setLayoutParams(lp(-1, dp(46), 0, 0, 0, 6));
            item.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { showPage(page); }
            });
            navItems[i] = item;
            side.addView(item);
        }

        View spacer = new View(this);
        side.addView(spacer, new LinearLayout.LayoutParams(1, 0, 1f));
        side.addView(label("PGVZ Editor", 12.5f, 0xFFDCEFE5, true));
        side.addView(label("v0.0.3 · 仅在本机运行", 11, SIDEBAR_MUTED, false), lp(-2, -2, 0, 3, 0, 0));
        return side;
    }

    private View buildMain() {
        LinearLayout main = new LinearLayout(this);
        main.setOrientation(LinearLayout.VERTICAL);
        main.setBackgroundColor(BG);
        main.setPadding(dp(20), dp(13), dp(20), dp(12));
        main.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        headerMeta = label("尚未打开存档 · 请选择 userN.dat", 12.5f, MUTED, false);
        headerMeta.setSingleLine(true);
        headerMeta.setEllipsize(android.text.TextUtils.TruncateAt.END);
        top.addView(headerMeta, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        btnReload = pill("重新读取原档", STYLE_GHOST, 38, 13);
        btnReload.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { reloadCurrent(); }
        });
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(38));
        rlp.setMargins(0, 0, dp(6), 0);
        top.addView(btnReload, rlp);
        btnOpen = pill("打开其他存档…", STYLE_SECONDARY, 38, 13);
        btnOpen.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { requestOpen(); }
        });
        top.addView(btnOpen);
        main.addView(top, lp(-1, -2, 0, 0, 0, 9));

        main.addView(buildSummary(), lp(-1, -2, 0, 0, 0, 10));

        pageHost = new FrameLayout(this);
        pageHost.setBackground(rounded(CARD, 14, 1, BORDER));
        main.addView(pageHost, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        buildPages();

        LinearLayout footer = new LinearLayout(this);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setGravity(Gravity.CENTER_VERTICAL);
        statusText = label("尚未打开存档 · 请先点击“打开存档…”", 13, ACCENT_DARK, true);
        statusText.setMaxLines(2);
        statusText.setLineSpacing(0, 1.08f);
        footer.addView(statusText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        btnExport = pill("导出修改副本…", STYLE_PRIMARY, 42, 13.5f);
        btnExport.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { requestExport(); }
        });
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(42));
        elp.setMargins(dp(8), 0, dp(7), 0);
        footer.addView(btnExport, elp);
        btnOverwrite = pill("备份并覆盖原档…", STYLE_DANGER, 42, 13.5f);
        btnOverwrite.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { confirmOverwrite(); }
        });
        footer.addView(btnOverwrite);
        main.addView(footer, lp(-1, -2, 0, 10, 0, 0));
        updateActionButtons();
        return main;
    }

    private View buildSummary() {
        LinearLayout strip = new LinearLayout(this);
        strip.setOrientation(LinearLayout.HORIZONTAL);
        strip.setGravity(Gravity.CENTER_VERTICAL);
        strip.setBackground(rounded(CARD, 12, 1, BORDER));
        String[] captions = {"当前玩家", "存档槽", "金币", "冒险进度", "格式校验"};
        summaryValues = new TextView[captions.length];
        for (int i = 0; i < captions.length; i++) {
            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setPadding(dp(16), dp(9), dp(10), dp(10));
            cell.addView(label(captions[i], 11.5f, MUTED, false));
            TextView value = label("—", 20, i == 4 ? ACCENT : INK, true);
            value.setSingleLine(true);
            value.setEllipsize(android.text.TextUtils.TruncateAt.END);
            cell.addView(value, lp(-1, -2, 0, 2, 0, 0));
            summaryValues[i] = value;
            strip.addView(cell, weighted(1f, ViewGroup.LayoutParams.WRAP_CONTENT));
            if (i < captions.length - 1) {
                View sep = new View(this);
                sep.setBackgroundColor(BORDER);
                LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(dp(1), dp(34));
                sp.gravity = Gravity.CENTER_VERTICAL;
                strip.addView(sep, sp);
            }
        }
        return strip;
    }

    // ------------------------------------------------------------------
    // Pages
    // ------------------------------------------------------------------
    private void buildPages() {
        pages = new View[]{
            buildLivePage(), buildResourcesPage(), buildUnlocksPage(), buildSavePage(),
        };
        emptyState = buildEmptyState();
        pageHost.addView(emptyState, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        for (int i = 0; i < pages.length; i++) {
            pages[i].setVisibility(View.GONE);
            pageHost.addView(pages[i], new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        showPage(0);
    }

    private ScrollView newScrollPage(LinearLayout body) {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setBackgroundColor(TRANSPARENT);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(24), dp(10), dp(24), dp(10));
        scroll.addView(body, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return scroll;
    }

    private void addHeading(LinearLayout body, String title, String subtitle) {
        body.addView(label(title, 23, INK, true));
        TextView sub = label(subtitle, 12.5f, MUTED, false);
        sub.setLineSpacing(0, 1.08f);
        body.addView(sub, lp(-1, -2, 0, 3, 0, 12));
    }

    private View buildEmptyState() {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setGravity(Gravity.CENTER);
        wrap.setBackgroundColor(TRANSPARENT);
        TextView badge = label("存", 28, ACCENT_DARK, true);
        badge.setGravity(Gravity.CENTER);
        badge.setIncludeFontPadding(false);
        badge.setBackground(rounded(ACCENT_SOFT, 36, 1.5f, ACCENT_BORDER));
        wrap.addView(badge, new LinearLayout.LayoutParams(dp(72), dp(72)));
        TextView title = label("打开一份玩家存档", 22, INK, true);
        wrap.addView(title, lp(-2, -2, 0, 16, 0, 0));
        TextView desc = label("先选择从游戏存档目录取出的 userN.dat 做离线编辑。\n运行游戏后，也可到左侧“阵容编辑器”修改当前对局内存。", 14, MUTED, false);
        desc.setGravity(Gravity.CENTER);
        desc.setLineSpacing(0, 1.25f);
        wrap.addView(desc, lp(-2, -2, 0, 8, 0, 0));
        TextView choose = pill("选择存档文件", STYLE_PRIMARY, 44, 14.5f);
        choose.setPadding(dp(26), 0, dp(26), 0);
        choose.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { requestOpen(); }
        });
        wrap.addView(choose, lp(-2, dp(44), 0, 18, 0, 0));
        TextView note = label("所有修改先保留在内存草稿中，原文件不会立即改变。", 12.5f, FAINT, false);
        wrap.addView(note, lp(-2, -2, 0, 12, 0, 0));
        return wrap;
    }

    private GradientDrawable inputNormal() {
        return rounded(WHITE, 9, 1, BORDER_STRONG);
    }

    private GradientDrawable inputFocus() {
        return rounded(WHITE, 9, 1.5f, ACCENT);
    }

    private EditText makeInput(final String field, boolean numeric, boolean centered) {
        final EditText edit = new EditText(this);
        edit.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
        edit.setTypeface(Typeface.DEFAULT_BOLD);
        edit.setTextColor(INK);
        edit.setHintTextColor(FAINT);
        edit.setSingleLine(true);
        edit.setIncludeFontPadding(false);
        edit.setGravity(centered ? Gravity.CENTER : Gravity.CENTER_VERTICAL | Gravity.START);
        edit.setPadding(dp(12), dp(8), dp(12), dp(8));
        edit.setMinHeight(dp(46));
        edit.setBackground(inputNormal());
        edit.setSelectAllOnFocus(false);
        edit.setInputType(numeric
            ? InputType.TYPE_CLASS_NUMBER
            : InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        edit.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean hasFocus) {
                edit.setBackground(hasFocus ? inputFocus() : inputNormal());
            }
        });
        edit.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { }
            @Override public void afterTextChanged(Editable s) {
                if (!loading) refreshStatus();
            }
        });
        if (!"mName".equals(field)) numericEdits.put(field, edit);
        return edit;
    }

    private LinearLayout softCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(rounded(SURFACE_SOFT, 12, 1, BORDER));
        return card;
    }

    private View buildResourcesPage() {
        LinearLayout body = new LinearLayout(this);
        addHeading(body, "资源与进度", "修改会先保存在内存草稿中，点击底部保存按钮才会写入文件。");
        String[][] fields = {
            {"mName", "玩家名称", "1–32 个字符"},
            {"mCoins", "金币", "0 – 999,999"},
            {"mLevel", "当前冒险关卡", "1 – 50 · 第 50 关为最终关"},
            {"mFinishedAdventure", "已通关次数", "每完整通关一轮 +1，不会补发奖励"},
            {"mZombiesKilled", "击杀僵尸数", "64 位整数统计值"},
            {"mMoneySpent", "累计消费金币", "不影响当前持有的金币"},
            {"mPlayTimeActivePlayer", "游玩时间（活跃）", "游戏内部计数，单位以游戏为准"},
            {"mPlayTimeInactivePlayer", "游玩时间（非活跃）", "游戏内部计数，单位以游戏为准"},
        };
        for (int rowIndex = 0; rowIndex < 4; rowIndex++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setBaselineAligned(false);
            for (int col = 0; col < 2; col++) {
                String[] spec = fields[rowIndex * 2 + col];
                LinearLayout card = softCard();
                card.setPadding(dp(16), dp(10), dp(16), dp(10));
                card.addView(label(spec[1], 14, INK, true));
                EditText edit = makeInput(spec[0], !"mName".equals(spec[0]), false);
                if ("mName".equals(spec[0])) nameEdit = edit;
                card.addView(edit, lp(-1, -2, 0, 6, 0, 0));
                TextView hint = label(spec[2], 12, MUTED, false);
                card.addView(hint, lp(-1, -2, 0, 4, 0, 0));
                LinearLayout.LayoutParams cp = weighted(1f, ViewGroup.LayoutParams.WRAP_CONTENT);
                if (col == 0) cp.setMargins(0, 0, dp(5), dp(9));
                else cp.setMargins(dp(5), 0, 0, dp(9));
                row.addView(card, cp);
            }
            body.addView(row, lp(-1, -2, 0, 0, 0, 0));
        }
        LinearLayout tip = new LinearLayout(this);
        tip.setOrientation(LinearLayout.HORIZONTAL);
        tip.setBackground(rounded(WARN_SOFT, 11, 1, WARN_BORDER));
        tip.setPadding(dp(15), dp(10), dp(15), dp(10));
        TextView tipTitle = label("提示", 13, WARN, true);
        tip.addView(tipTitle);
        TextView tipBody = label("关卡与通关次数独立，修改后不会补发奖励、最高分或成就；相关解锁请在“解锁与模式”中调整。", 12.5f, WARN, false);
        tipBody.setLineSpacing(0, 1.1f);
        LinearLayout.LayoutParams tipBodyLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tipBodyLp.setMargins(dp(9), 0, 0, 0);
        tip.addView(tipBody, tipBodyLp);
        body.addView(tip, lp(-1, -2, 0, 2, 0, 0));
        return newScrollPage(body);
    }

    private View buildUnlocksPage() {
        LinearLayout body = new LinearLayout(this);
        addHeading(body, "解锁与模式", "模式入口、解锁计数与植物图鉴可以分别调整；其余进度保持原样。");
        LinearLayout columns = new LinearLayout(this);
        columns.setOrientation(LinearLayout.HORIZONTAL);
        columns.setBaselineAligned(false);

        LinearLayout left = softCard();
        left.setPadding(dp(18), dp(13), dp(16), dp(12));
        left.addView(label("模式入口", 16, INK, true));
        left.addView(label("按需开启对应玩法入口。", 12, MUTED, false), lp(-1, -2, 0, 2, 0, 6));
        for (int i = 0; i < BOOL_FIELDS.length; i++) {
            final Switch toggle = new Switch(this);
            toggle.setText(BOOL_LABELS[i]);
            toggle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            toggle.setTextColor(INK);
            toggle.setTypeface(Typeface.DEFAULT);
            toggle.setPadding(0, 0, 0, 0);
            toggle.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(42)));
            toggle.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
                @Override public void onCheckedChanged(android.widget.CompoundButton buttonView, boolean isChecked) {
                    if (!loading) refreshStatus();
                }
            });
            switchViews.put(BOOL_FIELDS[i], toggle);
            left.addView(toggle);
        }
        LinearLayout.LayoutParams leftLp = weighted(1f, ViewGroup.LayoutParams.WRAP_CONTENT);
        leftLp.setMargins(0, 0, dp(5), 0);
        columns.addView(left, leftLp);

        LinearLayout right = softCard();
        right.setPadding(dp(16), dp(13), dp(16), dp(12));
        right.addView(label("解锁计数", 16, INK, true));
        right.addView(label("可分别设置可解锁上限与已解锁数量。", 12, MUTED, false), lp(-1, -2, 0, 2, 0, 4));
        right.addView(counterRow("小游戏可解锁上限", "mMiniGamesUnlockable"), lp(-1, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 1, 0, 0));
        right.addView(counterRow("小游戏已解锁数", "mMiniGamesUnlocked"), lp(-1, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, 0));
        TextView fillMini = pill("一键补满", STYLE_SOFT, 32, 12.5f);
        fillMini.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                numericEdits.get("mMiniGamesUnlockable").setText("20");
                numericEdits.get("mMiniGamesUnlocked").setText("20");
            }
        });
        right.addView(wrapRight(fillMini), lp(-1, -2, 0, 2, 0, 2));
        right.addView(counterRow("解谜模式已解锁数", "mVasebreakerUnlocked"), lp(-1, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, 0));
        right.addView(counterRow("我是僵尸已解锁数", "mIZombieUnlocked"), lp(-1, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, 0));
        TextView fillPuzzle = pill("两项补满", STYLE_SOFT, 32, 12.5f);
        fillPuzzle.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                numericEdits.get("mVasebreakerUnlocked").setText("10");
                numericEdits.get("mIZombieUnlocked").setText("10");
            }
        });
        right.addView(wrapRight(fillPuzzle), lp(-1, -2, 0, 2, 0, 0));
        LinearLayout.LayoutParams rightLp = weighted(1f, ViewGroup.LayoutParams.WRAP_CONTENT);
        rightLp.setMargins(dp(5), 0, 0, 0);
        columns.addView(right, rightLp);
        body.addView(columns, lp(-1, -2, 0, 0, 0, 0));

        LinearLayout almanac = softCard();
        almanac.setOrientation(LinearLayout.HORIZONTAL);
        almanac.setGravity(Gravity.CENTER_VERTICAL);
        almanac.setPadding(dp(18), dp(10), dp(16), dp(11));
        LinearLayout textCol = new LinearLayout(this);
        textCol.setOrientation(LinearLayout.VERTICAL);
        textCol.addView(label("植物图鉴", 15.5f, INK, true));
        almanacValue = label("已发现 — / 49", 18, ACCENT_DARK, true);
        textCol.addView(almanacValue, lp(-1, -2, 0, 2, 0, 1));
        textCol.addView(label("只写入图鉴标记，不影响已购卡槽、花园植物或挑战分数。", 12, MUTED, false));
        almanac.addView(textCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView fillAlmanac = pill("一键全开", STYLE_SOFT, 34, 13);
        fillAlmanac.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { fillAlmanac(); }
        });
        almanac.addView(fillAlmanac);
        body.addView(almanac, lp(-1, -2, 0, 9, 0, 0));

        return newScrollPage(body);
    }

    private View wrapRight(TextView button) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.END);
        row.addView(button);
        return row;
    }

    private View counterRow(String text, String field) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(2), 0, dp(2));
        TextView name = label(text, 13.5f, INK, true);
        row.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        EditText edit = makeInput(field, true, true);
        edit.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        edit.setPadding(dp(4), dp(6), dp(4), dp(6));
        edit.setMinHeight(dp(38));
        edit.setLayoutParams(new LinearLayout.LayoutParams(dp(62), dp(38)));
        row.addView(edit);
        return row;
    }

    private View buildSavePage() {
        LinearLayout body = new LinearLayout(this);
        addHeading(body, "保存方式", "这里只处理离线存档文件；实时内存修改在左侧“阵容编辑器”页，仅影响本次对局。");

        LinearLayout exportCard = new LinearLayout(this);
        exportCard.setOrientation(LinearLayout.VERTICAL);
        exportCard.setBackground(rounded(ACCENT_SOFT, 12, 1, ACCENT_BORDER));
        exportCard.setPadding(dp(18), dp(11), dp(18), dp(12));
        exportCard.addView(label("导出修改副本（推荐）", 15.5f, ACCENT_DARK, true));
        TextView exportDesc = label("保留原文件不动，通过系统文件选择器另存为新的 .dat 文件；可以同时修改玩家名称。导出后会立即回读校验。", 12.5f, ACCENT_DARK, false);
        exportDesc.setLineSpacing(0, 1.12f);
        exportCard.addView(exportDesc, lp(-1, -2, 0, 3, 0, 0));
        body.addView(exportCard, lp(-1, -2, 0, 0, 0, 0));

        LinearLayout overwriteCard = new LinearLayout(this);
        overwriteCard.setOrientation(LinearLayout.VERTICAL);
        overwriteCard.setBackground(rounded(WARN_SOFT, 12, 1, WARN_BORDER));
        overwriteCard.setPadding(dp(18), dp(10), dp(18), dp(11));
        overwriteCard.addView(label("备份并覆盖原档", 15.5f, WARN, true));
        TextView overDesc = label("先把原文件备份到应用专属备份目录，再替换并通过完整存档校验回读。仅在原档可写时可用，不能同时修改玩家名；请先完全退出游戏。", 12.5f, WARN, false);
        overDesc.setLineSpacing(0, 1.12f);
        overwriteCard.addView(overDesc, lp(-1, -2, 0, 3, 0, 0));
        body.addView(overwriteCard, lp(-1, -2, 0, 8, 0, 0));

        LinearLayout fileCard = softCard();
        fileCard.setPadding(dp(18), dp(10), dp(18), dp(11));
        fileCard.addView(label("当前文件", 14.5f, INK, true));
        fileInfoView = label("尚未打开存档", 12, MUTED, false);
        fileInfoView.setTypeface(Typeface.MONOSPACE);
        fileInfoView.setLineSpacing(0, 1.13f);
        fileCard.addView(fileInfoView, lp(-1, -2, 0, 4, 0, 0));
        body.addView(fileCard, lp(-1, -2, 0, 9, 0, 0));

        TextView footnote = label("实时修改在“阵容编辑器”页完成，只作用于当前运行中的游戏；离线草稿与实时内存互不写入对方的文件。", 12, FAINT, false);
        footnote.setLineSpacing(0, 1.1f);
        body.addView(footnote, lp(-1, -2, 0, 9, 0, 0));
        return newScrollPage(body);
    }

    // ------------------------------------------------------------------
    // 阵容编辑器：Windows 版的 Android 移植（实时内存功能）
    // ------------------------------------------------------------------
    private TextView liveResultView;
    private TextView liveConnectionView;
    private TextView btnOverlay;
    private Switch[] liveToggleSwitches;
    private Spinner[] liveSlotSpinners;
    private ArrayAdapter<String>[] liveSlotAdapters;
    private ArrayAdapter<String>[] liveUnavailableAdapters;
    private int[] liveDisplayedSeed;
    private Spinner liveImitaterTargetSpinner;
    private Spinner liveBatchPlantSpinner;
    private Spinner liveBatchRowSpinner;
    private Spinner liveBatchColSpinner;
    private Spinner liveZombieSpinner;
    private Spinner livePatternSpinner;
    private Spinner liveZombieRowSpinner;
    private Spinner liveZombieCountSpinner;
    private int liveActionCount = 0;
    private String lastLiveConnectionKey = "";
    private int liveTargetSeed = 0;
    private boolean liveSyncing = false;

    private interface LiveWork { LiveBridge.Result run(); }

    private Spinner liveSpinner(String[] items, int selected, int widthDp, int heightDp, float textSp) {
        Spinner spinner = new Spinner(this);
        ArrayAdapter<String> adapter = new ArrayAdapter<String>(this, android.R.layout.simple_spinner_item, items);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);
        spinner.setSelection(selected, false);
        spinner.setBackground(rounded(WHITE, 7, 1, BORDER_STRONG));
        spinner.setPadding(dp(5), 0, dp(3), 0);
        spinner.setLayoutParams(new LinearLayout.LayoutParams(widthDp < 0 ? ViewGroup.LayoutParams.WRAP_CONTENT : dp(widthDp), dp(heightDp)));
        if (spinner.getChildAt(0) instanceof TextView) {
            ((TextView) spinner.getChildAt(0)).setTextSize(TypedValue.COMPLEX_UNIT_SP, textSp);
            ((TextView) spinner.getChildAt(0)).setTextColor(INK);
            ((TextView) spinner.getChildAt(0)).setSingleLine(true);
        }
        return spinner;
    }

    private String[] withArrow(String[] names) {
        String[] out = new String[names.length];
        for (int i = 0; i < names.length; i++) out[i] = names[i] + "  ▾";
        return out;
    }

    private String[] rangeLabels(int from, int to) {
        String[] out = new String[to - from + 1];
        for (int i = from; i <= to; i++) out[i - from] = String.valueOf(i);
        return out;
    }

    private void liveSetStatus(String text, int color) {
        if (liveResultView == null) return;
        liveResultView.setText(text);
        liveResultView.setTextColor(color);
    }

    private View buildLivePage() {
        liveSyncing = true;
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);

        body.addView(label("阵容编辑器", 22.5f, INK, true));
        TextView sub = label("连接游戏后可实时修改当前关卡；不会直接改写磁盘上的存档。", 12.5f, MUTED, false);
        body.addView(sub, lp(-1, -2, 0, 2, 0, 6));

        // Windows 的“路径 / 选择游戏 / 启动游戏并启用 / 已连接”栏在 Android 上对应
        // 固定的游戏包、启动游戏、悬浮窗和自动检测状态。
        LinearLayout connection = new LinearLayout(this);
        connection.setOrientation(LinearLayout.HORIZONTAL);
        connection.setGravity(Gravity.CENTER_VERTICAL);
        connection.setBackground(rounded(SURFACE_SOFT, 10, 1, BORDER));
        connection.setPadding(dp(10), dp(5), dp(10), dp(5));
        TextView pkg = label("Android 游戏 · net.pvz.pgvz.zbcteam", 12.5f, MUTED, false);
        pkg.setGravity(Gravity.CENTER_VERTICAL);
        pkg.setSingleLine(true);
        pkg.setEllipsize(android.text.TextUtils.TruncateAt.END);
        pkg.setPadding(dp(11), 0, dp(8), 0);
        pkg.setBackground(rounded(WHITE, 7, 1, BORDER));
        connection.addView(pkg, new LinearLayout.LayoutParams(0, dp(36), 1f));
        TextView launch = pill("启动游戏", STYLE_PRIMARY, 36, 12.5f);
        launch.setPadding(dp(13), 0, dp(13), 0);
        launch.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { liveLaunchGame(); } });
        LinearLayout.LayoutParams launchLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36)); launchLp.setMargins(dp(7), 0, 0, 0); connection.addView(launch, launchLp);
        btnOverlay = pill(FloatingModService.running ? "关闭悬浮窗" : "开启悬浮窗", STYLE_SECONDARY, 36, 12.5f);
        btnOverlay.setPadding(dp(12), 0, dp(12), 0);
        btnOverlay.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { toggleFloatingOverlay(); } });
        LinearLayout.LayoutParams overlayLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36)); overlayLp.setMargins(dp(6), 0, 0, 0); connection.addView(btnOverlay, overlayLp);
        liveConnectionView = label("自动检测中…", 12.5f, ACCENT, true);
        liveConnectionView.setSingleLine(true);
        LinearLayout.LayoutParams statusLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT); statusLp.setMargins(dp(10), 0, dp(3), 0); connection.addView(liveConnectionView, statusLp);
        body.addView(connection, lp(-1, dp(45), 0, 0, 0, 4));

        // 2×2 switch cards，与 Windows 版四个开关同标题、同说明。
        final String[][] features = {
            {"紫卡免前置", "升级卡同样生效，并免除阳光消耗与冷却"},
            {"无限阳光", "阳光数量持续锁定为 9990"},
            {"南瓜壳自动加梯", "陆路行上新出现的南瓜壳自动带上梯子"},
            {"整行复制模式", "手动种下 1 株后，自动补齐同一行"},
        };
        liveToggleSwitches = new Switch[4];
        for (int r = 0; r < 2; r++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int c = 0; c < 2; c++) {
                final int index = r * 2 + c;
                LinearLayout card = new LinearLayout(this);
                card.setOrientation(LinearLayout.HORIZONTAL);
                card.setGravity(Gravity.CENTER_VERTICAL);
                card.setBackground(rounded(WHITE, 9, 1, BORDER));
                card.setPadding(dp(12), dp(4), dp(8), dp(4));
                LinearLayout texts = new LinearLayout(this);
                texts.setOrientation(LinearLayout.VERTICAL);
                texts.addView(label(features[index][0], 14.5f, INK, true));
                TextView caption = label(features[index][1], 11.3f, MUTED, false);
                caption.setSingleLine(true);
                caption.setEllipsize(android.text.TextUtils.TruncateAt.END);
                texts.addView(caption, lp(-1, -2, 0, 1, 0, 0));
                card.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                Switch sw = new Switch(this);
                sw.setShowText(false);
                sw.setText("");
                sw.setPadding(0, 0, 0, 0);
                sw.setMinimumWidth(dp(48));
                sw.setChecked(false);
                sw.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                    @Override public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) { if (!liveSyncing) liveSendToggles(); }
                });
                liveToggleSwitches[index] = sw;
                card.addView(sw, new LinearLayout.LayoutParams(dp(52), dp(40)));
                LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(0, dp(54), 1f);
                cardLp.setMargins(c == 0 ? 0 : dp(4), 0, c == 0 ? dp(4) : 0, 0);
                row.addView(card, cardLp);
            }
            body.addView(row, lp(-1, dp(54), 0, r == 0 ? 0 : 3, 0, 0));
        }

        // 卡槽阵容 header：标题、说明、模仿者目标、保存按钮。
        LinearLayout lineupHeader = new LinearLayout(this);
        lineupHeader.setOrientation(LinearLayout.HORIZONTAL);
        lineupHeader.setGravity(Gravity.CENTER_VERTICAL);
        lineupHeader.addView(label("卡槽阵容", 15.5f, INK, true));
        lineupHeader.addView(label("选择即修改当前对局", 11.5f, MUTED, false), lp(-2, -2, 7, 0, 0, 0));
        View headerSpacer = new View(this);
        lineupHeader.addView(headerSpacer, new LinearLayout.LayoutParams(0, dp(1), 1f));
        lineupHeader.addView(label("模仿者目标", 11.5f, MUTED, false), lp(-2, -2, 0, 0, 5, 0));
        liveImitaterTargetSpinner = liveSpinner(withArrow(LiveBridge.PLANT_NAMES), 0, 126, 32, 12.2f);
        liveImitaterTargetSpinner.setMinimumWidth(dp(126));
        liveImitaterTargetSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) { if (!liveSyncing) liveTargetSeed = position; }
            @Override public void onNothingSelected(AdapterView<?> parent) { }
        });
        lineupHeader.addView(liveImitaterTargetSpinner);
        TextView saveLineup = pill("保存当前阵容到游戏存档", STYLE_SOFT, 34, 12.2f);
        saveLineup.setPadding(dp(12), 0, dp(12), 0);
        saveLineup.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                runLiveWork("正在备份玩家文件，并让游戏保存当前阵容…", new LiveWork() { @Override public LiveBridge.Result run() { return LiveBridge.saveLineup(); } });
            }
        });
        LinearLayout.LayoutParams saveLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(34)); saveLp.setMargins(dp(8), 0, 0, 0); lineupHeader.addView(saveLineup, saveLp);
        body.addView(lineupHeader, lp(-1, dp(34), 0, 5, 0, 4));

        // 5 columns × 2 rows，选择即修改当前对局。
        liveSlotSpinners = new Spinner[10];
        liveSlotAdapters = new ArrayAdapter[10];
        liveUnavailableAdapters = new ArrayAdapter[10];
        liveDisplayedSeed = new int[10];
        Arrays.fill(liveDisplayedSeed, -1);
        final String[] plant_labels = withArrow(LiveBridge.PLANT_NAMES);
        for (int r = 0; r < 2; r++) {
            LinearLayout gridRow = new LinearLayout(this);
            gridRow.setOrientation(LinearLayout.HORIZONTAL);
            for (int c = 0; c < 5; c++) {
                final int index = r * 5 + c;
                LinearLayout slotCard = new LinearLayout(this);
                slotCard.setOrientation(LinearLayout.VERTICAL);
                slotCard.setBackground(rounded(SURFACE_SOFT, 8, 1, BORDER));
                slotCard.setPadding(dp(9), dp(3), dp(9), dp(5));
                slotCard.addView(label("卡槽 " + (index + 1), 10.2f, MUTED, false));
                final Spinner spinner = new Spinner(this);
                ArrayAdapter<String> adapter = new ArrayAdapter<String>(this, android.R.layout.simple_spinner_item, plant_labels);
                adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
                spinner.setAdapter(adapter);
                spinner.setBackground(rounded(WHITE, 6, 1, BORDER_STRONG));
                spinner.setPadding(dp(4), 0, dp(2), 0);
                spinner.setEnabled(false);
                spinner.setAlpha(0.55f);
                spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                    @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                        if (liveSyncing || liveDisplayedSeed[index] < 0 || position == liveDisplayedSeed[index]) return;
                        if (position < 0 || position >= LiveBridge.PLANT_NAMES.length) return;
                        liveDisplayedSeed[index] = position;
                        int imitate = position == 53 ? liveTargetSeed : -1;
                        liveChangeSlot(index, position, imitate);
                    }
                    @Override public void onNothingSelected(AdapterView<?> parent) { }
                });
                liveSlotSpinners[index] = spinner;
                liveSlotAdapters[index] = adapter;
                slotCard.addView(spinner, lp(-1, dp(31), 0, 2, 0, 0));
                LinearLayout.LayoutParams slotLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                slotLp.setMargins(c == 0 ? 0 : dp(2), 0, c == 4 ? 0 : dp(2), 0);
                gridRow.addView(slotCard, slotLp);
            }
            body.addView(gridRow, lp(-1, -2, 0, r == 0 ? 0 : 3, 0, 0));
        }

        // Quick tools：批量种植 + 自定义出怪，与 Windows 同一行布局。
        LinearLayout tools = new LinearLayout(this);
        tools.setOrientation(LinearLayout.VERTICAL);
        tools.setBackground(rounded(SURFACE_SOFT, 9, 1, BORDER));
        tools.setPadding(dp(12), dp(5), dp(12), dp(5));

        LinearLayout batchRow = new LinearLayout(this);
        batchRow.setOrientation(LinearLayout.HORIZONTAL);
        batchRow.setGravity(Gravity.CENTER_VERTICAL);
        batchRow.addView(label("批量种植", 13.2f, INK, true));
        liveBatchPlantSpinner = liveSpinner(plant_labels, 1, 128, 32, 12.5f);
        LinearLayout.LayoutParams p1 = new LinearLayout.LayoutParams(dp(128), dp(32)); p1.setMargins(dp(8), 0, 0, 0); batchRow.addView(liveBatchPlantSpinner, p1);
        batchRow.addView(label("第", 12.5f, MUTED, false), lp(-2, -2, 8, 0, 3, 0));
        liveBatchRowSpinner = liveSpinner(rangeLabels(1, 6), 0, 62, 32, 12.5f);
        batchRow.addView(liveBatchRowSpinner);
        batchRow.addView(label("行", 12.5f, MUTED, false), lp(-2, -2, 4, 0, 4, 0));
        TextView fillRow = pill("种满整行", STYLE_SECONDARY, 32, 12.5f);
        fillRow.setPadding(dp(12), 0, dp(12), 0);
        fillRow.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { livePlantLine(true); } });
        batchRow.addView(fillRow);
        batchRow.addView(label("第", 12.5f, MUTED, false), lp(-2, -2, 10, 0, 3, 0));
        liveBatchColSpinner = liveSpinner(rangeLabels(1, 9), 4, 62, 32, 12.5f);
        batchRow.addView(liveBatchColSpinner);
        batchRow.addView(label("列", 12.5f, MUTED, false), lp(-2, -2, 4, 0, 4, 0));
        TextView fillCol = pill("种满整列", STYLE_SECONDARY, 32, 12.5f);
        fillCol.setPadding(dp(12), 0, dp(12), 0);
        fillCol.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { livePlantLine(false); } });
        batchRow.addView(fillCol);
        tools.addView(batchRow, lp(-1, -2, 0, 0, 0, 3));

        LinearLayout spawnRow = new LinearLayout(this);
        spawnRow.setOrientation(LinearLayout.HORIZONTAL);
        spawnRow.setGravity(Gravity.CENTER_VERTICAL);
        spawnRow.addView(label("自定义出怪", 13.2f, INK, true));
        liveZombieSpinner = liveSpinner(withArrow(LiveBridge.ZOMBIE_NAMES), 0, 150, 32, 12.2f);
        LinearLayout.LayoutParams z1 = new LinearLayout.LayoutParams(dp(150), dp(32)); z1.setMargins(dp(8), 0, 0, 0); spawnRow.addView(liveZombieSpinner, z1);
        spawnRow.addView(label("分布", 12.2f, MUTED, false), lp(-2, -2, 7, 0, 3, 0));
        livePatternSpinner = liveSpinner(new String[]{"指定单行", "各行均匀", "随机行"}, 0, 101, 32, 12.2f);
        spawnRow.addView(livePatternSpinner);
        spawnRow.addView(label("行", 12.2f, MUTED, false), lp(-2, -2, 6, 0, 3, 0));
        liveZombieRowSpinner = liveSpinner(rangeLabels(1, 6), 0, 58, 32, 12.2f);
        spawnRow.addView(liveZombieRowSpinner);
        spawnRow.addView(label("数量", 12.2f, MUTED, false), lp(-2, -2, 6, 0, 3, 0));
        liveZombieCountSpinner = liveSpinner(rangeLabels(1, 50), 5, 58, 32, 12.2f);
        spawnRow.addView(liveZombieCountSpinner);
        TextView spawn = pill("生成僵尸", STYLE_SECONDARY, 32, 12.5f);
        spawn.setPadding(dp(10), 0, dp(10), 0);
        spawn.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { liveSpawnZombies(); } });
        LinearLayout.LayoutParams spawnLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(32)); spawnLp.setMargins(dp(7), 0, 0, 0); spawnRow.addView(spawn, spawnLp);
        TextView clear = pill("清除僵尸", STYLE_DANGER, 32, 12.5f);
        clear.setPadding(dp(10), 0, dp(10), 0);
        clear.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { runLiveWork("正在清除场上全部僵尸…", new LiveWork() { @Override public LiveBridge.Result run() { return LiveBridge.clearZombies(); } }); }
        });
        LinearLayout.LayoutParams clearLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(32)); clearLp.setMargins(dp(6), 0, 0, 0); spawnRow.addView(clear, clearLp);
        tools.addView(spawnRow, lp(-1, -2, 0, 0, 0, 0));
        body.addView(tools, lp(-1, -2, 0, 3, 0, 0));

        livePatternSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (liveZombieRowSpinner != null) {
                    liveZombieRowSpinner.setEnabled(position == 0);
                    liveZombieRowSpinner.setAlpha(position == 0 ? 1f : 0.45f);
                }
            }
            @Override public void onNothingSelected(AdapterView<?> parent) { }
        });

        liveResultView = label("正在自动检测运行中的游戏…", 12.5f, MUTED, false);
        liveResultView.setLineSpacing(0, 1.08f);
        liveResultView.setBackground(rounded(0xFFEDF5F0, 8, 0, 0));
        liveResultView.setPadding(dp(12), dp(4), dp(12), dp(4));
        liveResultView.setMinimumHeight(dp(26));
        body.addView(liveResultView, lp(-1, -2, 0, 5, 0, 0));
        lastLiveConnectionKey = "";
        liveSyncing = false;
        return newScrollPage(body);
    }

    private void startLivePoller() {
        if (livePollerStarted) return;
        livePollerStarted = true;
        liveHandler.postDelayed(new Runnable() {
            @Override public void run() {
                if (resumed && currentPage == 0 && liveActionCount == 0 && !livePolling) liveRefreshNow();
                liveHandler.postDelayed(this, 1100);
            }
        }, 450);
    }

    private void liveRefreshNow() {
        if (livePolling || liveHandler == null) return;
        livePolling = true;
        new Thread(new Runnable() {
            @Override public void run() {
                final LiveBridge.Snapshot snap = LiveBridge.snapshot(2600);
                liveHandler.post(new Runnable() {
                    @Override public void run() { livePolling = false; if (liveResultView != null) updateLiveUi(snap); }
                });
            }
        }, "pgvz-live-status").start();
    }

    private String sceneName(String scene) {
        if ("Playing".equals(scene)) return "关卡内";
        if ("Menu".equals(scene)) return "主菜单";
        if ("LevelIntro".equals(scene)) return "选卡/开场";
        if ("Loading".equals(scene)) return "加载中";
        if ("Award".equals(scene)) return "奖励页";
        if ("Challenge".equals(scene)) return "挑战页";
        return scene == null || scene.isEmpty() ? "未知" : scene;
    }

    private void updateLiveUi(LiveBridge.Snapshot snap) {
        if (liveConnectionView == null) return;
        liveSyncing = true;
        if (!snap.available) {
            liveConnectionView.setText("未连接");
            liveConnectionView.setTextColor(DANGER);
            if (liveToggleSwitches != null) for (Switch sw : liveToggleSwitches) if (sw != null) sw.setChecked(false);
            for (int i = 0; i < 10; i++) liveShowUnavailableSlot(i);
            if (!"off".equals(lastLiveConnectionKey)) {
                boolean installed = false;
                try { installed = getPackageManager().getPackageInfo(LiveBridge.GAME_PACKAGE, 0) != null; } catch (Exception ignored) { }
                liveSetStatus(installed ? "已检测到游戏已安装，但实时服务未连接。请点“启动游戏”，并进入任意关卡。" : "未检测到已安装的 Android 游戏，也无法连接实时服务。", installed ? WARN : DANGER);
            }
            lastLiveConnectionKey = "off";
            liveSyncing = false;
            return;
        }
        boolean hasPackets = false;
        for (int i = 0; i < 10; i++) if (snap.packetSeed[i] >= 0) hasPackets = true;
        boolean inGame = snap.board && hasPackets;
        liveConnectionView.setText(inGame ? "已连接 · 关卡内" : "已连接 · " + sceneName(snap.scene));
        liveConnectionView.setTextColor(inGame ? ACCENT : WARN);
        for (int i = 0; i < 4; i++) {
            Switch sw = liveToggleSwitches[i];
            if (sw != null && sw.isChecked() != snap.flags[i]) sw.setChecked(snap.flags[i]);
        }
        for (int i = 0; i < 10; i++) {
            int seed = snap.packetSeed[i];
            Spinner spinner = liveSlotSpinners[i];
            if (seed >= 0 && seed < LiveBridge.PLANT_NAMES.length) {
                if (!Boolean.TRUE.equals(spinner.getTag())) { spinner.setAdapter(liveSlotAdapters[i]); spinner.setTag(Boolean.TRUE); }
                if (liveDisplayedSeed[i] != seed) { liveSyncing = true; spinner.setSelection(seed, false); liveSyncing = true; liveDisplayedSeed[i] = seed; }
                spinner.setEnabled(true);
                spinner.setAlpha(1f);
            } else {
                liveShowUnavailableSlot(i);
            }
        }
        liveSyncing = false;
        String key = inGame ? "game" : (snap.board ? "intro" : "wait");
        if (!key.equals(lastLiveConnectionKey)) {
            lastLiveConnectionKey = key;
            if (inGame) liveSetStatus("已检测到已安装的 Android 游戏，并自动连接主线程组件，可以开始修改阵容。", MUTED);
            else if (snap.board) liveSetStatus("已检测到游戏对局，等待进入战斗…", MUTED);
            else liveSetStatus("已检测到游戏，请启动并进入任意关卡。", MUTED);
        }
    }

    private void liveShowUnavailableSlot(int i) {
        Spinner spinner = liveSlotSpinners[i];
        if (spinner == null) return;
        if (!Boolean.FALSE.equals(spinner.getTag())) {
            liveUnavailableAdapters[i] = new ArrayAdapter<String>(this, android.R.layout.simple_spinner_item, new String[]{"未进入关卡"});
            liveUnavailableAdapters[i].setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
            spinner.setAdapter(liveUnavailableAdapters[i]);
            spinner.setTag(Boolean.FALSE);
        }
        spinner.setEnabled(false);
        spinner.setAlpha(0.55f);
        liveDisplayedSeed[i] = -1;
    }

    private void runLiveWork(final String pending, final LiveWork work) {
        liveActionCount++;
        liveSetStatus(pending, WARN);
        new Thread(new Runnable() {
            @Override public void run() {
                final LiveBridge.Result result = work.run();
                if (liveHandler == null) return;
                liveHandler.post(new Runnable() {
                    @Override public void run() {
                        liveActionCount = Math.max(0, liveActionCount - 1);
                        if (result.ok) liveSetStatus(result.text, ACCENT_DARK);
                        else liveSetStatus("操作失败：" + result.text, DANGER);
                        liveRefreshNow();
                    }
                });
            }
        }, "pgvz-live-action").start();
    }

    private void liveSendToggles() {
        if (liveSyncing || liveToggleSwitches == null) return;
        final boolean p = liveToggleSwitches[0].isChecked(), sun = liveToggleSwitches[1].isChecked();
        final boolean ladder = liveToggleSwitches[2].isChecked(), row = liveToggleSwitches[3].isChecked();
        runLiveWork("正在同步实时开关…", new LiveWork() {
            @Override public LiveBridge.Result run() { return LiveBridge.setToggles(p, sun, ladder, row); }
        });
    }

    private void liveChangeSlot(final int slot, final int seed, final int imitate) {
        runLiveWork("正在修改卡槽 " + (slot + 1) + " …", new LiveWork() {
            @Override public LiveBridge.Result run() { return LiveBridge.setSeedSlot(slot, seed, imitate); }
        });
    }

    private void livePlantLine(final boolean row) {
        final int seed = liveBatchPlantSpinner.getSelectedItemPosition();
        final int imitater = seed == 53 ? liveTargetSeed : -1;
        final int line = row ? liveBatchRowSpinner.getSelectedItemPosition() : liveBatchColSpinner.getSelectedItemPosition();
        final int index = Math.max(0, line);
        runLiveWork(row ? "正在种满整行…" : "正在种满整列…", new LiveWork() {
            @Override public LiveBridge.Result run() { return row ? LiveBridge.plantRow(index, seed, imitater) : LiveBridge.plantColumn(index, seed, imitater); }
        });
    }

    private void liveSpawnZombies() {
        final int zombie = liveZombieSpinner.getSelectedItemPosition();
        final int pattern = livePatternSpinner.getSelectedItemPosition();
        final String[] ids = {"single", "uniform", "random"};
        final String patternId = pattern >= 0 && pattern < ids.length ? ids[pattern] : "single";
        final int row = liveZombieRowSpinner.getSelectedItemPosition();
        final int count = liveZombieCountSpinner.getSelectedItemPosition() + 1;
        runLiveWork("正在生成自定义僵尸…", new LiveWork() {
            @Override public LiveBridge.Result run() { return LiveBridge.spawnZombies(zombie, count, patternId, row); }
        });
    }

    private void liveLaunchGame() {
        try {
            Intent launch = getPackageManager().getLaunchIntentForPackage(LiveBridge.GAME_PACKAGE);
            if (launch == null) {
                launch = new Intent();
                launch.setClassName(LiveBridge.GAME_PACKAGE, LiveBridge.GAME_ACTIVITY);
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            }
            startActivity(launch);
            liveSetStatus("正在启动已安装的 Android 游戏…进入关卡后会自动连接实时服务。", ACCENT_DARK);
        } catch (Exception ex) {
            liveSetStatus("已检测到游戏但无法启动：" + ex.getClass().getSimpleName() + "。请确认游戏已安装且未被禁用。", DANGER);
        }
    }

    private void toggleFloatingOverlay() {
        if (FloatingModService.running) {
            stopService(new Intent(this, FloatingModService.class));
            btnOverlay.setText("开启悬浮窗");
            liveSetStatus("悬浮修改窗已关闭。", MUTED);
            return;
        }
        if (!Settings.canDrawOverlays(this)) {
            Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()));
            try { startActivityForResult(intent, REQ_OVERLAY); }
            catch (ActivityNotFoundException ex) { liveSetStatus("系统没有可用的悬浮窗授权页面。", DANGER); }
            return;
        }
        startFloatingService();
    }

    private void startFloatingService() {
        Intent service = new Intent(this, FloatingModService.class);
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(service); else startService(service);
        btnOverlay.setText("关闭悬浮窗");
        liveSetStatus("已开启悬浮窗：可拖动“修”悬浮球，在游戏上方快捷修改。", ACCENT_DARK);
    }

    // ------------------------------------------------------------------
    // Navigation, saving state and status
    // ------------------------------------------------------------------
    private void showPage(int index) {
        currentPage = index;
        if (navItems != null) {
            for (int i = 0; i < navItems.length; i++) styleNavItem(navItems[i], i == index);
        }
        if (pages == null) return;
        boolean live = index == 0;
        for (int i = 0; i < pages.length; i++) {
            pages[i].setVisibility((parsed != null || i == 0) && i == index ? View.VISIBLE : View.GONE);
        }
        if (emptyState != null) emptyState.setVisibility(parsed == null && !live ? View.VISIBLE : View.GONE);
    }

    private void setStatus(String text, int color) {
        statusText.setText(text);
        statusText.setTextColor(color);
    }

    private void updateActionButtons() {
        boolean ready = parsed != null;
        btnExport.setEnabled(ready);
        btnExport.setAlpha(ready ? 1f : 0.45f);
        btnOverwrite.setEnabled(ready);
        btnOverwrite.setAlpha(ready ? 1f : 0.45f);
        btnReload.setEnabled(ready);
        btnReload.setAlpha(ready ? 1f : 0.45f);
    }

    private void setPlaceholderSummary() {
        for (int i = 0; i < 4; i++) summaryValues[i].setText("—");
        summaryValues[4].setText("—");
        headerMeta.setText("尚未打开存档 · 请选择 userN.dat");
        fileInfoView.setText("尚未打开存档");
    }

    private static final class Changes {
        final Map<String, Object> values = new LinkedHashMap<String, Object>();
        final List<String> errors = new ArrayList<String>();
    }

    private Changes collectChanges() {
        Changes out = new Changes();
        if (parsed == null) return out;
        String name = nameEdit.getText().toString();
        if (!name.equals(parsed.name())) {
            try {
                SaveFormat.checkName(name);
                out.values.put("mName", name);
            } catch (SaveFormat.SaveFormatException ex) {
                out.errors.add(ex.getMessage());
            }
        }
        for (Map.Entry<String, EditText> entry : numericEdits.entrySet()) {
            String field = entry.getKey();
            String label = NUMERIC_LABELS.get(field);
            String raw = entry.getValue().getText().toString().trim().replace(",", "");
            if (!raw.matches("[+-]?\\d+")) {
                out.errors.add(label + "：请输入整数");
                continue;
            }
            BigInteger big;
            try {
                big = new BigInteger(raw);
            } catch (NumberFormatException ex) {
                out.errors.add(label + "：请输入整数");
                continue;
            }
            long[] range = SaveFormat.NUMERIC_RANGES.get(field);
            if (big.compareTo(BigInteger.valueOf(range[0])) < 0 || big.compareTo(BigInteger.valueOf(range[1])) > 0) {
                out.errors.add(label + "：范围 " + String.format(Locale.US, "%,d", range[0]) + " – " + String.format(Locale.US, "%,d", range[1]));
                continue;
            }
            long value = big.longValue();
            if (value != parsed.getLong(field)) out.values.put(field, Long.valueOf(value));
        }
        for (Map.Entry<String, Switch> entry : switchViews.entrySet()) {
            if (!parsed.fields.containsKey(entry.getKey())) continue;
            boolean value = entry.getValue().isChecked();
            if (value != parsed.getBool(entry.getKey())) out.values.put(entry.getKey(), Boolean.valueOf(value));
        }
        if (plantAllPending != null) {
            boolean target = plantAllPending.booleanValue();
            boolean differs = false;
            for (boolean current : parsed.plantTypesUsed) if (current != target) { differs = true; break; }
            if (differs) out.values.put("mPlantTypesUsed", Boolean.valueOf(target));
        }
        if (out.errors.isEmpty()) {
            long limit = parsed.getLong("mMiniGamesUnlockable");
            long unlocked = parsed.getLong("mMiniGamesUnlocked");
            Object changedLimit = out.values.get("mMiniGamesUnlockable");
            Object changedUnlocked = out.values.get("mMiniGamesUnlocked");
            if (changedLimit instanceof Number) limit = ((Number) changedLimit).longValue();
            if (changedUnlocked instanceof Number) unlocked = ((Number) changedUnlocked).longValue();
            if (unlocked > limit) out.errors.add("小游戏已解锁数不能大于可解锁上限");
        }
        return out;
    }

    private void refreshStatus() {
        if (parsed == null) {
            setStatus("尚未打开存档 · 请点击“打开存档…”", ACCENT_DARK);
            return;
        }
        Changes changes = collectChanges();
        if (!changes.errors.isEmpty()) {
            String more = changes.errors.size() > 1 ? "（另有 " + (changes.errors.size() - 1) + " 项）" : "";
            setStatus("请先修正：" + changes.errors.get(0) + more, DANGER);
        } else if (!changes.values.isEmpty()) {
            setStatus("有 " + changes.values.size() + " 项修改尚未保存 · 原文件未改动", WARN);
        } else {
            setStatus("已通过结构校验 · 当前没有修改", ACCENT_DARK);
        }
    }

    private void refreshAlmanac() {
        if (parsed == null) {
            almanacValue.setText("已发现 — / 49");
            return;
        }
        int found = 0;
        for (boolean value : parsed.plantTypesUsed) if (value) found++;
        if (Boolean.TRUE.equals(plantAllPending) && found < 49) {
            almanacValue.setText("待写入 49 / 49（当前 " + found + " / 49）");
        } else if (Boolean.FALSE.equals(plantAllPending) && found > 0) {
            almanacValue.setText("待写入 0 / 49");
        } else {
            almanacValue.setText("已发现 " + found + " / 49");
        }
    }

    private void fillAlmanac() {
        if (parsed == null) return;
        boolean all = true;
        for (boolean value : parsed.plantTypesUsed) if (!value) { all = false; break; }
        plantAllPending = all ? null : Boolean.TRUE;
        refreshAlmanac();
        refreshStatus();
    }

    private void populateFields() {
        loading = true;
        try {
            nameEdit.setText(parsed.name());
            for (Map.Entry<String, EditText> entry : numericEdits.entrySet()) {
                entry.getValue().setText(String.valueOf(parsed.getLong(entry.getKey())));
            }
            for (Map.Entry<String, Switch> entry : switchViews.entrySet()) {
                entry.getValue().setChecked(
                    parsed.fields.containsKey(entry.getKey())
                        && parsed.getBool(entry.getKey()));
            }
        } finally {
            loading = false;
        }
        refreshAlmanac();
        refreshStatus();
    }

    private static String formatLong(long value) {
        return String.format(Locale.US, "%,d", value);
    }

    private static String sha256(byte[] data) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] out = digest.digest(data);
            StringBuilder sb = new StringBuilder(out.length * 2);
            for (byte b : out) sb.append(String.format(Locale.US, "%02x", b & 0xFF));
            return sb.toString();
        } catch (Exception ex) {
            return "";
        }
    }

    private void updateSummaryFromParsed() {
        summaryValues[0].setText(parsed.name());
        summaryValues[1].setText(displayName);
        summaryValues[2].setText(formatLong(parsed.getLong("mCoins")));
        summaryValues[3].setText("第 " + parsed.getLong("mLevel") + " 关");
        summaryValues[4].setText("✓ 校验通过");
        String digest = sha256(originalBytes);
        headerMeta.setText("已载入 " + displayName + " · " + formatLong(originalBytes.length) + " 字节 · SHA-256 " + digest.substring(0, 16) + "…");
        String kind = parsed.version == 16 ? "旧版玩家存档" : "新版玩家存档";
        fileInfoView.setText(
            "名称  " + displayName + "\n" +
            "大小  " + formatLong(originalBytes.length) + " 字节\n" +
            "结构  " + kind + " · 结尾校验 " + SaveFormat.FINAL_CHECK + " ✓\n" +
            "SHA-256  " + digest);
    }

    // ------------------------------------------------------------------
    // File loading (SAF)
    // ------------------------------------------------------------------
    private String queryDisplayName(Uri uri) {
        Cursor cursor = null;
        try {
            cursor = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null);
            if (cursor != null && cursor.moveToFirst()) {
                int index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (index >= 0) {
                    String value = cursor.getString(index);
                    if (value != null && !value.isEmpty()) return value;
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (cursor != null) cursor.close();
        }
        String last = uri.getLastPathSegment();
        return last == null ? "user.dat" : last;
    }

    private byte[] readUri(Uri uri) throws IOException {
        ContentResolver resolver = getContentResolver();
        InputStream input = resolver.openInputStream(uri);
        if (input == null) throw new IOException("无法打开文件输入流");
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int read;
            while ((read = input.read(buffer)) != -1) {
                out.write(buffer, 0, read);
                if (out.size() > 16 * 1024 * 1024) throw new IOException("文件过大，不是玩家存档");
            }
            return out.toByteArray();
        } finally {
            try { input.close(); } catch (IOException ignored) { }
        }
    }

    private void writeUri(Uri uri, byte[] data, String mode) throws IOException {
        OutputStream output = getContentResolver().openOutputStream(uri, mode);
        if (output == null) throw new IOException("文件提供方不支持写入");
        try {
            output.write(data);
            output.flush();
        } finally {
            try { output.close(); } catch (IOException ignored) { }
        }
    }

    private void loadBytes(byte[] raw, String name, Uri uri) throws SaveFormat.SaveFormatException {
        SaveFormat.ProfileSave newParsed = SaveFormat.parse(raw);
        originalBytes = raw;
        parsed = newParsed;
        displayName = name == null || name.isEmpty() ? "user.dat" : name;
        currentUri = uri;
        plantAllPending = null;
        updateSummaryFromParsed();
        updateActionButtons();
        populateFields();
        showPage(currentPage);
    }

    private void loadFromUri(Uri uri, boolean showDialogOnError) {
        try {
            byte[] raw = readUri(uri);
            String name = queryDisplayName(uri);
            loadBytes(raw, name, uri);
            SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
            prefs.edit().putString(PREF_URI, uri.toString()).apply();
        } catch (Exception ex) {
            String message = ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage();
            if (showDialogOnError) {
                new AlertDialog.Builder(this)
                    .setTitle("无法载入这个文件")
                    .setMessage(message)
                    .setPositiveButton("知道了", null)
                    .show();
            }
        }
    }

    private void restoreRecent() {
        setPlaceholderSummary();
        updateActionButtons();
        refreshStatus();
        showPage(0);
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        String saved = prefs.getString(PREF_URI, null);
        if (saved == null) return;
        try {
            Uri uri = Uri.parse(saved);
            byte[] raw = readUri(uri);
            loadBytes(raw, queryDisplayName(uri), uri);
        } catch (Exception ex) {
            prefs.edit().remove(PREF_URI).apply();
        }
    }

    private void requestOpen() {
        if (parsed != null) {
            Changes changes = collectChanges();
            if (!changes.values.isEmpty() || !changes.errors.isEmpty()) {
                new AlertDialog.Builder(this)
                    .setTitle("放弃当前修改？")
                    .setMessage("当前有尚未保存的修改。打开其他存档会丢弃这些内存中的草稿，原文件不受影响。继续吗？")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("继续打开", new android.content.DialogInterface.OnClickListener() {
                        @Override public void onClick(android.content.DialogInterface dialog, int which) { launchOpenPicker(); }
                    }).show();
                return;
            }
        }
        launchOpenPicker();
    }

    private void launchOpenPicker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        try {
            startActivityForResult(intent, REQ_OPEN);
        } catch (ActivityNotFoundException ex) {
            Toast.makeText(this, "系统没有可用的文件选择器", Toast.LENGTH_LONG).show();
        }
    }

    private void reloadCurrent() {
        if (currentUri == null) return;
        try {
            byte[] raw = readUri(currentUri);
            loadBytes(raw, queryDisplayName(currentUri), currentUri);
            Toast.makeText(this, "已重新读取原档，未保存的草稿已清除", Toast.LENGTH_SHORT).show();
        } catch (Exception ex) {
            new AlertDialog.Builder(this).setTitle("重新读取失败").setMessage(String.valueOf(ex.getMessage())).setPositiveButton("知道了", null).show();
        }
    }

    // ------------------------------------------------------------------
    // Export / overwrite
    // ------------------------------------------------------------------
    private byte[] buildWorking() throws SaveFormat.SaveFormatException {
        if (parsed == null || originalBytes == null) throw new SaveFormat.SaveFormatException("尚未载入玩家存档。");
        Changes changes = collectChanges();
        if (!changes.errors.isEmpty()) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < changes.errors.size(); i++) {
                if (i > 0) sb.append("\n• ");
                sb.append(changes.errors.get(i));
            }
            throw new SaveFormat.SaveFormatException(sb.toString());
        }
        return SaveFormat.applyChanges(originalBytes, changes.values);
    }

    private void showWarning(String title, String message) {
        new AlertDialog.Builder(this).setTitle(title).setMessage(message).setPositiveButton("知道了", null).show();
    }

    private String exportName() {
        String base = displayName == null ? "user.dat" : displayName;
        if (base.toLowerCase(Locale.ROOT).endsWith(".dat")) base = base.substring(0, base.length() - 4);
        return base + "-修改副本.dat";
    }

    private void requestExport() {
        if (parsed == null) return;
        try {
            pendingExportBytes = buildWorking();
        } catch (SaveFormat.SaveFormatException ex) {
            showWarning("还不能导出", ex.getMessage());
            return;
        }
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/octet-stream");
        intent.putExtra(Intent.EXTRA_TITLE, exportName());
        try {
            startActivityForResult(intent, REQ_EXPORT);
        } catch (ActivityNotFoundException ex) {
            pendingExportBytes = null;
            showWarning("无法导出", "系统没有可用的文件保存界面。");
        }
    }

    private void finishExport(Uri uri) {
        if (pendingExportBytes == null) return;
        try {
            writeUri(uri, pendingExportBytes, "w");
            byte[] readBack = readUri(uri);
            if (!Arrays.equals(readBack, pendingExportBytes)) throw new IOException("导出后回读内容不一致。");
            String name = queryDisplayName(uri);
            String message = "✓ 已导出副本：" + name + " · 已回读校验 · 原文件未改动";
            setStatus(message, ACCENT_DARK);
            new AlertDialog.Builder(this)
                .setTitle("副本已导出")
                .setMessage("已保存并回读校验：\n" + name + "\n\n原始存档没有被改动。\n可以将这个 .dat 副本放回游戏存档目录后使用。")
                .setPositiveButton("好的", null).show();
            pendingExportBytes = null;
        } catch (Exception ex) {
            setStatus("导出失败：" + ex.getMessage(), DANGER);
            showWarning("导出失败", String.valueOf(ex.getMessage()));
        }
    }

    private String describeBool(String field, boolean value) {
        if ("mPlantTypesUsed".equals(field)) return value ? "全部 49 / 49" : "0 / 49";
        return value ? "开启" : "关闭";
    }

    private String changePreview(Map<String, Object> changes) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Object> entry : changes.entrySet()) {
            String field = entry.getKey();
            Object value = entry.getValue();
            String label;
            if ("mName".equals(field)) label = "玩家名称";
            else if ("mPlantTypesUsed".equals(field)) label = "植物图鉴";
            else if (NUMERIC_LABELS.containsKey(field)) label = NUMERIC_LABELS.get(field);
            else label = BOOL_FIELDS[Math.max(0, Arrays.asList(BOOL_FIELDS).indexOf(field))];
            String oldText;
            String newText;
            if ("mName".equals(field)) {
                oldText = parsed.name();
                newText = String.valueOf(value);
            } else if ("mPlantTypesUsed".equals(field)) {
                oldText = "部分已发现";
                newText = describeBool(field, Boolean.TRUE.equals(value));
            } else if (value instanceof Boolean) {
                oldText = describeBool(field, parsed.getBool(field));
                newText = describeBool(field, ((Boolean) value).booleanValue());
            } else {
                long oldValue = parsed.getLong(field);
                oldText = "mLevel".equals(field) ? String.valueOf(oldValue) : formatLong(oldValue);
                long newValue = ((Number) value).longValue();
                newText = "mLevel".equals(field) ? String.valueOf(newValue) : formatLong(newValue);
            }
            sb.append("  · ").append(label).append("：").append(oldText).append("  →  ").append(newText).append("\n");
        }
        return sb.toString();
    }

    private File backupOriginal() throws IOException {
        String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date());
        File base = getExternalFilesDir(android.os.Environment.DIRECTORY_DOCUMENTS);
        if (base == null) base = getFilesDir();
        File directory = new File(new File(base, "backups"), stamp);
        if (!directory.exists() && !directory.mkdirs()) throw new IOException("无法创建备份目录");
        String safe = displayName == null ? "user.dat" : displayName.replaceAll("[\\\\/:*?\"<>|]", "_");
        File backup = new File(directory, safe);
        FileOutputStream output = new FileOutputStream(backup);
        try {
            output.write(originalBytes);
            output.flush();
        } finally {
            output.close();
        }
        byte[] verify = new byte[(int) backup.length()];
        java.io.FileInputStream input = new java.io.FileInputStream(backup);
        try {
            int offset = 0;
            while (offset < verify.length) {
                int count = input.read(verify, offset, verify.length - offset);
                if (count < 0) break;
                offset += count;
            }
            if (offset != originalBytes.length) throw new IOException("备份写入不完整");
        } finally {
            input.close();
        }
        if (!Arrays.equals(verify, originalBytes)) throw new IOException("备份回读校验失败");
        return backup;
    }

    private void confirmOverwrite() {
        if (parsed == null || currentUri == null) return;
        final byte[] working;
        try {
            working = buildWorking();
        } catch (SaveFormat.SaveFormatException ex) {
            showWarning("还不能保存", ex.getMessage());
            return;
        }
        Changes changes = collectChanges();
        if (changes.values.isEmpty()) {
            showWarning("没有需要写入的修改", "当前没有修改，无需覆盖原文件。");
            return;
        }
        if (changes.values.containsKey("mName")) {
            showWarning("覆盖原档不支持改名", "直接覆盖不能同时修改玩家名，否则游戏档案索引可能与存档不一致。\n请保留原玩家名后再覆盖，或使用“导出修改副本…”保存改名后的新文件。");
            return;
        }
        try {
            byte[] currentDisk = readUri(currentUri);
            if (!Arrays.equals(currentDisk, originalBytes)) {
                showWarning("原文件已在磁盘上变化", "载入之后，这个存档已经被其他程序更新。\n为避免用旧数据覆盖新进度，请点击“重新读取原档”，再重新修改。");
                return;
            }
        } catch (Exception ex) {
            showWarning("无法读取原文件", String.valueOf(ex.getMessage()));
            return;
        }
        final String preview = changePreview(changes.values);
        final AlertDialog dialog = new AlertDialog.Builder(this)
            .setTitle("确认备份并覆盖原档？")
            .setMessage("即将直接覆盖：\n" + displayName + "\n\n将写入以下 " + changes.values.size() + " 项修改：\n" + preview +
                "\n覆盖前会把原文件备份到应用专属备份目录，随后替换并回读校验。\n玩家名称不会改变，其余未列字段逐字节保留。\n\n警告：确认后原文件会立即被新数据替换，请确保游戏已完全退出。")
            .setNegativeButton("取消", null)
            .setPositiveButton("备份并覆盖", null)
            .create();
        dialog.setOnShowListener(new android.content.DialogInterface.OnShowListener() {
            @Override public void onShow(android.content.DialogInterface d) {
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        dialog.dismiss();
                        performOverwrite(working);
                    }
                });
            }
        });
        dialog.show();
    }

    private void performOverwrite(byte[] working) {
        File backup;
        try {
            backup = backupOriginal();
        } catch (Exception ex) {
            showWarning("保存前备份失败", "未写入原文件：" + ex.getMessage());
            return;
        }
        try {
            try {
                writeUri(currentUri, working, "rwt");
            } catch (IllegalArgumentException | UnsupportedOperationException ex) {
                writeUri(currentUri, working, "wt");
            }
            byte[] readBack = readUri(currentUri);
            if (!Arrays.equals(readBack, working)) throw new IOException("写入后回读内容不一致。");
            SaveFormat.ProfileSave check = SaveFormat.parse(readBack);
            originalBytes = readBack;
            parsed = check;
            plantAllPending = null;
            updateSummaryFromParsed();
            updateActionButtons();
            loading = true;
            try {
                nameEdit.setText(parsed.name());
                for (Map.Entry<String, EditText> entry : numericEdits.entrySet()) entry.getValue().setText(String.valueOf(parsed.getLong(entry.getKey())));
                for (Map.Entry<String, Switch> entry : switchViews.entrySet()) entry.getValue().setChecked(parsed.fields.containsKey(entry.getKey()) && parsed.getBool(entry.getKey()));
            } finally {
                loading = false;
            }
            refreshAlmanac();
            String message = "✓ 已备份并覆盖原档，回读校验通过 · 备份 " + backup.getAbsolutePath();
            setStatus(message, ACCENT_DARK);
            new AlertDialog.Builder(this)
                .setTitle("原档已安全更新")
                .setMessage("已写入并回读校验：\n" + displayName + "\n\n覆盖前原文件已备份到：\n" + backup.getAbsolutePath() + "\n\n如需回滚，请先完全退出游戏，再用备份文件覆盖回原位置。")
                .setPositiveButton("好的", null).show();
        } catch (Exception ex) {
            setStatus("覆盖失败：" + ex.getMessage(), DANGER);
            showWarning("覆盖原档失败", "写入或校验没有完成：\n" + ex.getMessage() + "\n\n原文件备份位于：\n" + backup.getAbsolutePath());
        }
    }

    // ------------------------------------------------------------------
    // Activity result & back button
    // ------------------------------------------------------------------
    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_EXPORT) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null) finishExport(data.getData());
            else pendingExportBytes = null;
            return;
        }
        if (requestCode == REQ_OVERLAY) {
            if (Settings.canDrawOverlays(this)) startFloatingService();
            else liveSetStatus("未授予“显示在其他应用上层”权限，悬浮修改窗无法开启。", DANGER);
            return;
        }
        if (requestCode == REQ_OPEN) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                Uri uri = data.getData();
                int take = data.getFlags() & (Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                try {
                    if ((take & Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0) getContentResolver().takePersistableUriPermission(uri, take);
                } catch (SecurityException ignored) {
                }
                loadFromUri(uri, true);
            }
        }
    }

    @Override
    public void onBackPressed() {
        if (parsed != null) {
            Changes changes = collectChanges();
            if (!changes.values.isEmpty() || !changes.errors.isEmpty()) {
                new AlertDialog.Builder(this)
                    .setTitle("退出修改器？")
                    .setMessage("当前有尚未导出的修改。它们是内存中的草稿，退出就会丢失；原文件没有被改动。\n\n确定退出吗？")
                    .setNegativeButton("继续编辑", null)
                    .setPositiveButton("退出", new android.content.DialogInterface.OnClickListener() {
                        @Override public void onClick(android.content.DialogInterface dialog, int which) { finish(); }
                    }).show();
                return;
            }
        }
        super.onBackPressed();
    }
}
