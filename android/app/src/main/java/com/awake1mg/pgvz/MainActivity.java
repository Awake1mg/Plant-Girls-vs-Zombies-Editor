package com.awake1mg.pgvz;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ContentResolver;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Color;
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
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.ArrayAdapter;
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
import java.nio.charset.StandardCharsets;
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

    private static final String[] PAGE_TITLES = {"资源与进度", "解锁与模式", "保存与导出", "实时注入"};

    private static final Map<String, String> NUMERIC_LABELS = new LinkedHashMap<String, String>();
    static {
        NUMERIC_LABELS.put("mCoins", "金币");
        NUMERIC_LABELS.put("mLevel", "当前冒险关卡");
        NUMERIC_LABELS.put("mFinishedAdventure", "已通关次数");
        NUMERIC_LABELS.put("mZombiesKilled", "击杀僵尸数");
        NUMERIC_LABELS.put("mMoneySpent", "累计消费金币");
        NUMERIC_LABELS.put("mMiniGamesUnlockable", "小游戏可解锁上限");
        NUMERIC_LABELS.put("mMiniGamesUnlocked", "小游戏已解锁数");
        NUMERIC_LABELS.put("mVasebreakerUnlocked", "解谜模式已解锁数");
        NUMERIC_LABELS.put("mIZombieUnlocked", "我是僵尸已解锁数");
    }

    private static final String[] BOOL_FIELDS = {
        "mHasUnlockedMinigames", "mHasUnlockedPuzzleMode",
        "mHasUnlockedSurvivalMode", "mAdventureModeHard",
    };
    private static final String[] BOOL_LABELS = {
        "解锁迷你游戏", "解锁解谜模式", "解锁生存模式", "冒险困难模式",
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
    private TextView liveConnectionView;
    private TextView liveStateView;
    private TextView liveLineupView;
    private TextView liveResultView;
    private TextView btnLiveSun;
    private TextView btnLiveSlot;
    private TextView btnOverlay;
    private Spinner liveSlotSpinner;
    private Spinner livePlantSpinner;
    private boolean liveBusy = false;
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
            btnOverlay.setText(FloatingModService.running ? "关闭悬浮修改窗" : "开启悬浮修改窗");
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
        TextView brandTitle = label("植物娘大战僵尸", 14.5f, WHITE, true);
        brandTitle.setSingleLine(true);
        brandText.addView(brandTitle);
        brandText.addView(label("存档修改器 · Android", 11, SIDEBAR_MUTED, false), lp(-2, -2, 0, 2, 0, 0));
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
        side.addView(label("v0.0.3 · 离线编辑 / 实时注入", 11, SIDEBAR_MUTED, false), lp(-2, -2, 0, 3, 0, 0));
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
            buildResourcesPage(), buildUnlocksPage(), buildSavePage(), buildLivePage(),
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
        body.setPadding(dp(24), dp(18), dp(24), dp(20));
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
        TextView desc = label("先选择从游戏存档目录取出的 userN.dat 做离线编辑。\n运行游戏后，也可到左侧“实时注入”实验页修改当前对局内存。", 14, MUTED, false);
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
        };
        for (int rowIndex = 0; rowIndex < 3; rowIndex++) {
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
        addHeading(body, "保存与导出", "这里只处理离线存档文件；实时内存修改在左侧“实时注入”页，仅影响本次对局。");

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

        TextView footnote = label("Android 的“实时注入”为实验功能，目前支持阳光数值与当前关卡种子包替换，不写入存档文件；更多实时开关仍由 Windows 版提供。", 12, FAINT, false);
        footnote.setLineSpacing(0, 1.1f);
        body.addView(footnote, lp(-1, -2, 0, 9, 0, 0));
        return newScrollPage(body);
    }

    // ------------------------------------------------------------------
    // Experimental live injection through the game's built-in Python bridge
    // ------------------------------------------------------------------
    private View buildLivePage() {
        LinearLayout body = new LinearLayout(this);
        addHeading(body, "实时注入（实验）", "通过游戏内置的本机调试通道直接修改运行中的对象；仅本次对局内存生效，不写入存档文件。");

        LinearLayout stateCard = softCard();
        stateCard.setPadding(dp(18), dp(11), dp(18), dp(12));
        liveConnectionView = label("连接状态：检测中…", 15.5f, MUTED, true);
        stateCard.addView(liveConnectionView);
        liveStateView = label("正在检测游戏进程中的调试服务…", 13, MUTED, false);
        liveStateView.setLineSpacing(0, 1.1f);
        stateCard.addView(liveStateView, lp(-1, -2, 0, 5, 0, 0));
        body.addView(stateCard, lp(-1, -2, 0, 0, 0, 9));

        LinearLayout sunCard = softCard();
        sunCard.setPadding(dp(18), dp(11), dp(18), dp(12));
        sunCard.addView(label("内存注入 · 无限阳光", 15.5f, INK, true));
        TextView sunDesc = label("直接改写当前对局 Board 对象的阳光字段为 9990，游戏下一帧立即显示新数值。", 12.5f, MUTED, false);
        sunDesc.setLineSpacing(0, 1.1f);
        sunCard.addView(sunDesc, lp(-1, -2, 0, 3, 0, 7));
        btnLiveSun = pill("写入无限阳光 9990", STYLE_PRIMARY, 40, 13.5f);
        btnLiveSun.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { liveInjectSun(); }
        });
        sunCard.addView(btnLiveSun, lp(-2, dp(40), 0, 0, 0, 0));
        body.addView(sunCard, lp(-1, -2, 0, 0, 0, 9));

        LinearLayout lineupCard = softCard();
        lineupCard.setPadding(dp(18), dp(11), dp(18), dp(12));
        lineupCard.addView(label("阵容修改 · 当前关卡卡槽", 15.5f, INK, true));
        TextView lineupDesc = label("选择当前关卡已有的卡槽和植物，立即替换该种子包的植物类型；无需前置、阳光或冷却。", 12.5f, MUTED, false);
        lineupDesc.setLineSpacing(0, 1.1f);
        lineupCard.addView(lineupDesc, lp(-1, -2, 0, 3, 0, 6));
        liveLineupView = label("当前实时卡槽：—", 13, ACCENT_DARK, true);
        liveLineupView.setLineSpacing(0, 1.1f);
        lineupCard.addView(liveLineupView, lp(-1, -2, 0, 0, 0, 7));

        LinearLayout selectors = new LinearLayout(this);
        selectors.setOrientation(LinearLayout.HORIZONTAL);
        selectors.setGravity(Gravity.CENTER_VERTICAL);
        selectors.addView(label("卡槽", 13.5f, INK, true));
        liveSlotSpinner = new Spinner(this);
        List<String> slots = new ArrayList<String>();
        for (int i = 1; i <= 10; i++) slots.add("第 " + i + " 槽");
        ArrayAdapter<String> slotAdapter = new ArrayAdapter<String>(this, android.R.layout.simple_spinner_item, slots);
        slotAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        liveSlotSpinner.setAdapter(slotAdapter);
        liveSlotSpinner.setBackground(rounded(WHITE, 9, 1, BORDER_STRONG));
        liveSlotSpinner.setPadding(dp(6), dp(2), dp(6), dp(2));
        LinearLayout.LayoutParams slotLp = new LinearLayout.LayoutParams(dp(128), dp(44));
        slotLp.setMargins(dp(8), 0, dp(16), 0);
        selectors.addView(liveSlotSpinner, slotLp);
        selectors.addView(label("植物", 13.5f, INK, true));
        livePlantSpinner = new Spinner(this);
        List<String> plants = new ArrayList<String>();
        for (String name : LiveBridge.PLANT_NAMES) plants.add(name);
        ArrayAdapter<String> plantAdapter = new ArrayAdapter<String>(this, android.R.layout.simple_spinner_item, plants);
        plantAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        livePlantSpinner.setAdapter(plantAdapter);
        livePlantSpinner.setBackground(rounded(WHITE, 9, 1, BORDER_STRONG));
        livePlantSpinner.setPadding(dp(6), dp(2), dp(6), dp(2));
        LinearLayout.LayoutParams plantLp = new LinearLayout.LayoutParams(0, dp(44), 1f);
        plantLp.setMargins(dp(8), 0, dp(12), 0);
        selectors.addView(livePlantSpinner, plantLp);
        btnLiveSlot = pill("写入所选卡槽", STYLE_SOFT, 40, 13.5f);
        btnLiveSlot.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { liveReplacePacket(); }
        });
        selectors.addView(btnLiveSlot, lp(-2, dp(40), 0, 0, 0, 0));
        lineupCard.addView(selectors, lp(-1, -2, 0, 0, 0, 0));
        body.addView(lineupCard, lp(-1, -2, 0, 0, 0, 9));

        liveResultView = label("操作结果会显示在这里。", 13, MUTED, true);
        liveResultView.setLineSpacing(0, 1.12f);
        liveResultView.setBackground(rounded(0xFFEDF5F0, 11, 1, ACCENT_BORDER));
        liveResultView.setPadding(dp(14), dp(9), dp(14), dp(9));
        body.addView(liveResultView, lp(-1, -2, 0, 0, 0, 9));

        btnOverlay = pill("开启悬浮修改窗", STYLE_SECONDARY, 40, 13.5f);
        btnOverlay.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { toggleFloatingOverlay(); }
        });
        body.addView(btnOverlay, lp(-2, dp(40), 0, 0, 0, 9));

        TextView note = label("依赖 Android 游戏包自带的 IronPython 调试服务（127.0.0.1:8080/Py）：游戏未运行、该包不提供调试服务或服务被关闭时会显示未连接。本页不申请 root、不附加 ptrace，也不改动游戏安装包或存档。", 12, FAINT, false);
        note.setLineSpacing(0, 1.1f);
        body.addView(note, lp(-1, -2, 0, 0, 0, 0));
        return newScrollPage(body);
    }

    private void startLivePoller() {
        if (livePollerStarted) return;
        livePollerStarted = true;
        liveHandler.postDelayed(new Runnable() {
            @Override public void run() {
                if (resumed && currentPage == 3 && !liveBusy && !livePolling) {
                    livePolling = true;
                    new Thread(new Runnable() {
                        @Override public void run() {
                            final LiveBridge.Snapshot snap = LiveBridge.snapshot(1700);
                            liveHandler.post(new Runnable() {
                                @Override public void run() {
                                    livePolling = false;
                                    if (liveConnectionView != null) updateLiveUi(snap);
                                }
                            });
                        }
                    }, "pgvz-live-poll").start();
                }
                liveHandler.postDelayed(this, 1400);
            }
        }, 500);
    }

    private String sceneName(String scene) {
        if ("Playing".equals(scene)) return "对局中";
        if ("Menu".equals(scene)) return "主菜单";
        if ("LevelIntro".equals(scene)) return "关卡开场";
        if ("Loading".equals(scene)) return "加载中";
        if ("Award".equals(scene)) return "奖励页";
        if ("Challenge".equals(scene)) return "挑战页";
        return scene == null || scene.isEmpty() ? "未知" : scene;
    }

    private void updateLiveUi(LiveBridge.Snapshot snap) {
        if (!snap.available) {
            liveConnectionView.setText("连接状态：未连接");
            liveConnectionView.setTextColor(DANGER);
            liveStateView.setText("请先启动 Android 游戏并进入任意关卡，本页会自动检测本机调试服务。\n" + snap.error);
            liveLineupView.setText("当前实时卡槽：—");
            return;
        }
        liveConnectionView.setText("连接状态：已连接 · " + sceneName(snap.scene));
        liveConnectionView.setTextColor(ACCENT);
        if (!snap.board) {
            liveStateView.setText("金币 " + formatLong(snap.coins) + " · 游戏已在运行，但尚未进入关卡。\n请先进入任意关卡，再回来写入阳光或修改卡槽。");
            liveLineupView.setText("当前实时卡槽：—");
            return;
        }
        liveStateView.setText("当前对局：阳光 " + formatLong(snap.sun) + " · 植物 " + snap.plants + " · 僵尸 " + snap.zombies + " · 玩家金币 " + formatLong(snap.coins));
        if (snap.packets.isEmpty()) {
            liveLineupView.setText("当前实时卡槽：这个关卡没有可读取的固定种子银行。");
        } else {
            StringBuilder sb = new StringBuilder("当前实时卡槽：");
            for (int i = 0; i < snap.packets.size(); i++) {
                if (i > 0) sb.append("  ·  ");
                sb.append(i + 1).append(" ").append(LiveBridge.plantName(snap.packets.get(i)));
            }
            liveLineupView.setText(sb.toString());
        }
    }

    private void setLiveBusy(boolean busy) {
        liveBusy = busy;
        btnLiveSun.setEnabled(!busy);
        btnLiveSlot.setEnabled(!busy);
        btnLiveSun.setAlpha(busy ? 0.55f : 1f);
        btnLiveSlot.setAlpha(busy ? 0.55f : 1f);
    }

    private String liveError(String raw) {
        if (raw == null) return "未知错误";
        if (raw.contains("NO_BOARD")) return "还没有进入关卡：当前没有可写的 Board 对象。请先在游戏中进入任意关卡。";
        if (raw.contains("NO_BANK")) return "当前关卡没有可用的种子银行，不能修改卡槽。";
        if (raw.contains("SLOT_EMPTY")) return "所选卡槽在当前关卡不存在或为空，请按上面列出的实时卡槽数量选择。";
        return raw;
    }

    private void setLiveResult(String text, int color) {
        liveResultView.setText(text);
        liveResultView.setTextColor(color);
    }

    private void liveInjectSun() {
        if (liveBusy) return;
        setLiveBusy(true);
        setLiveResult("正在向游戏进程写入阳光数值…", WARN);
        new Thread(new Runnable() {
            @Override public void run() {
                final LiveBridge.Result result = LiveBridge.injectSun(9990);
                liveHandler.post(new Runnable() {
                    @Override public void run() {
                        setLiveBusy(false);
                        if (result.ok) {
                            setLiveResult("✓ 内存注入成功：当前对局阳光已写为 " + result.text + "（仅本次对局，未写入存档）。", ACCENT_DARK);
                            liveStateView.setText("写入成功，切回游戏即可看到阳光数值已更新。");
                        } else {
                            setLiveResult("注入失败：" + liveError(result.text), DANGER);
                        }
                        livePolling = true;
                        new Thread(new Runnable() {
                            @Override public void run() {
                                final LiveBridge.Snapshot snap = LiveBridge.snapshot(1700);
                                liveHandler.post(new Runnable() {
                                    @Override public void run() { livePolling = false; updateLiveUi(snap); }
                                });
                            }
                        }, "pgvz-live-refresh").start();
                    }
                });
            }
        }, "pgvz-live-sun").start();
    }

    private void liveReplacePacket() {
        if (liveBusy) return;
        final int slot = liveSlotSpinner.getSelectedItemPosition();
        final int seed = livePlantSpinner.getSelectedItemPosition();
        if (slot < 0 || seed < 0) return;
        setLiveBusy(true);
        setLiveResult("正在写入第 " + (slot + 1) + " 槽 → " + LiveBridge.PLANT_NAMES[seed] + " …", WARN);
        new Thread(new Runnable() {
            @Override public void run() {
                final LiveBridge.Result result = LiveBridge.setSeedPacket(slot, seed);
                liveHandler.post(new Runnable() {
                    @Override public void run() {
                        setLiveBusy(false);
                        if (result.ok) {
                            setLiveResult("✓ 阵容修改成功：第 " + (slot + 1) + " 槽已写为 " + LiveBridge.PLANT_NAMES[seed] + "。切回游戏即可看到卡槽图标变化。", ACCENT_DARK);
                        } else {
                            setLiveResult("写入失败：" + liveError(result.text), DANGER);
                        }
                        livePolling = true;
                        new Thread(new Runnable() {
                            @Override public void run() {
                                final LiveBridge.Snapshot snap = LiveBridge.snapshot(1700);
                                liveHandler.post(new Runnable() {
                                    @Override public void run() { livePolling = false; updateLiveUi(snap); }
                                });
                            }
                        }, "pgvz-live-refresh").start();
                    }
                });
            }
        }, "pgvz-live-seed").start();
    }

    private void toggleFloatingOverlay() {
        if (FloatingModService.running) {
            stopService(new Intent(this, FloatingModService.class));
            btnOverlay.setText("开启悬浮修改窗");
            setLiveResult("悬浮修改窗已关闭。", MUTED);
            return;
        }
        if (!Settings.canDrawOverlays(this)) {
            Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()));
            try {
                startActivityForResult(intent, REQ_OVERLAY);
            } catch (ActivityNotFoundException ex) {
                setLiveResult("系统没有可用的悬浮窗授权页面。", DANGER);
            }
            return;
        }
        startFloatingService();
    }

    private void startFloatingService() {
        Intent service = new Intent(this, FloatingModService.class);
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(service); else startService(service);
        btnOverlay.setText("关闭悬浮修改窗");
        setLiveResult("✓ 已请求开启悬浮修改窗。切到游戏后，拖动“修”悬浮球即可展开便携面板：自动检测运行、写入无限阳光、切换目标植物并一键改写全部实时卡槽。", ACCENT_DARK);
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
        boolean live = index == 3;
        for (int i = 0; i < pages.length; i++) {
            pages[i].setVisibility((parsed != null || i == 3) && i == index ? View.VISIBLE : View.GONE);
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
                entry.getValue().setChecked(parsed.getBool(entry.getKey()));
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
                for (Map.Entry<String, Switch> entry : switchViews.entrySet()) entry.getValue().setChecked(parsed.getBool(entry.getKey()));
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
            else setLiveResult("未授予“显示在其他应用上层”权限，悬浮修改窗无法开启。", DANGER);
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
