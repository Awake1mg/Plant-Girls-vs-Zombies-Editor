"""Plant Girls vs Zombies Editor (pgvz-editor) desktop application."""

from __future__ import annotations

from datetime import datetime
import hashlib
from pathlib import Path
import re
import subprocess
import sys
import tkinter as tk
from tkinter import filedialog, messagebox, ttk
from typing import Any

from ui_kit import (
    ACCENT,
    ACCENT_BORDER,
    ACCENT_DARK,
    ACCENT_SOFT,
    BG,
    BORDER,
    CARD,
    DANGER,
    FAINT,
    FONT,
    FONT_BODY_BOLD,
    FONT_BUTTON_SMALL,
    FONT_PAGE,
    FONT_SECTION,
    FONT_SMALL,
    FONT_SUMMARY_VALUE,
    FONT_TINY,
    GREEN,
    GREEN_DARK,
    INK,
    MUTED,
    SURFACE,
    SURFACE_SOFT,
    SIDEBAR,
    SIDEBAR_MUTED,
    WARN,
    WARN_BORDER,
    WARN_SOFT,
    CheckOption,
    NavItem,
    PillButton,
    _round_rect,
    configure_ttk,
    ScrollableFrame,
)

__version__ = "0.0.4"
APP_NAME = "Plant Girls vs Zombies Editor"
APP_TITLE = "植物娘大战僵尸存档修改器"

try:
    import ctypes

    ctypes.windll.shcore.SetProcessDpiAwareness(1)
except Exception:
    pass

if getattr(sys, "frozen", False):
    # In a PyInstaller build, keep backups/exports beside the EXE, not in _MEIPASS.
    APP_DIR = Path(sys.executable).resolve().parent
    RESOURCE_DIR = Path(getattr(sys, "_MEIPASS", APP_DIR))
else:
    APP_DIR = Path(__file__).resolve().parent
    RESOURCE_DIR = APP_DIR
if str(APP_DIR) not in sys.path:
    sys.path.insert(0, str(APP_DIR))

from profiles import (  # noqa: E402
    ProfileIndex,
    create_independent_slot,
    default_userdata_dir,
    export_modified_copy,
    list_profile_slots,
    overwrite_registered_profile,
    unique_backup_dir,
)
from save_format import (  # noqa: E402
    NUMERIC_RANGES,
    SaveFormatError,
    apply_changes,
    parse_profile,
)
from live_editor import LiveMemoryPanel  # noqa: E402


def is_game_running() -> bool:
    """Best-effort check that prevents writing the profile index mid-game."""

    try:
        completed = subprocess.run(
            ["tasklist", "/FO", "CSV", "/NH"],
            capture_output=True,
            timeout=4,
            creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0),
        )
        output = completed.stdout.decode("mbcs", errors="ignore").lower()
        return "lawn.exe" in output or "lawn.console.exe" in output
    except Exception:
        return False


class SaveEditorApp(tk.Tk):
    def __init__(self) -> None:
        super().__init__()
        self.title(f"{APP_TITLE} v{__version__}")
        # Keep the editor usable on common laptop displays; long pages scroll.
        self.geometry("1260x860")
        self.minsize(1080, 720)
        self.configure(bg=BG)
        try:
            icon_path = RESOURCE_DIR / "assets" / "pgvz-editor.ico"
            if icon_path.is_file():
                self.iconbitmap(default=str(icon_path))
        except Exception:
            pass

        self.source_path: Path | None = None
        self.original_bytes: bytes | None = None
        self.parsed = None
        self.userdata_dir: Path | None = default_userdata_dir()
        self.loading = False
        self._plant_all_pending: bool | None = None

        self._create_variables()
        self._configure_styles()
        self._build_ui()
        self._trace_variables()
        self.protocol("WM_DELETE_WINDOW", self._on_close)
        self._load_initial()

    # ------------------------------------------------------------------
    # Variables
    # ------------------------------------------------------------------
    def _create_variables(self) -> None:
        self.name_var = tk.StringVar()
        self.coins_var = tk.StringVar()
        self.level_var = tk.StringVar()
        self.finished_var = tk.StringVar()
        self.zombies_var = tk.StringVar()
        self.moneyspent_var = tk.StringVar()
        self.playtime_active_var = tk.StringVar()
        self.playtime_inactive_var = tk.StringVar()

        self.unlock_minigames_var = tk.BooleanVar()
        self.unlock_puzzle_var = tk.BooleanVar()
        self.unlock_survival_var = tk.BooleanVar()
        self.hard_mode_var = tk.BooleanVar()
        self.classic_chooser_var = tk.BooleanVar()
        self.coin_auto_collect_var = tk.BooleanVar()

        self.minigame_limit_var = tk.StringVar()
        self.minigame_unlocked_var = tk.StringVar()
        self.vasebreaker_var = tk.StringVar()
        self.izombie_var = tk.StringVar()
        self.new_slot_name_var = tk.StringVar()

        self.header_meta_var = tk.StringVar(value="正在查找游戏存档…")
        self.summary_name_var = tk.StringVar(value="—")
        self.summary_slot_var = tk.StringVar(value="—")
        self.summary_coins_var = tk.StringVar(value="—")
        self.summary_level_var = tk.StringVar(value="—")
        self.summary_check_var = tk.StringVar(value="—")
        self.almanac_var = tk.StringVar(value="未载入")
        self.live_dir_var = tk.StringVar(value="")
        self.status_var = tk.StringVar(value="正在检测游戏存档…")

        self.numeric_specs: list[tuple[tk.StringVar, str, str, tuple[int, int]]] = [
            (self.coins_var, "mCoins", "金币", NUMERIC_RANGES["mCoins"]),
            (self.level_var, "mLevel", "冒险关卡", NUMERIC_RANGES["mLevel"]),
            (
                self.finished_var,
                "mFinishedAdventure",
                "已通关次数",
                NUMERIC_RANGES["mFinishedAdventure"],
            ),
            (
                self.zombies_var,
                "mZombiesKilled",
                "击杀僵尸数",
                NUMERIC_RANGES["mZombiesKilled"],
            ),
            (
                self.moneyspent_var,
                "mMoneySpent",
                "累计消费金币",
                NUMERIC_RANGES["mMoneySpent"],
            ),
            (
                self.playtime_active_var,
                "mPlayTimeActivePlayer",
                "游玩时间（活跃）",
                NUMERIC_RANGES["mPlayTimeActivePlayer"],
            ),
            (
                self.playtime_inactive_var,
                "mPlayTimeInactivePlayer",
                "游玩时间（非活跃）",
                NUMERIC_RANGES["mPlayTimeInactivePlayer"],
            ),
            (
                self.minigame_limit_var,
                "mMiniGamesUnlockable",
                "小游戏可解锁上限",
                NUMERIC_RANGES["mMiniGamesUnlockable"],
            ),
            (
                self.minigame_unlocked_var,
                "mMiniGamesUnlocked",
                "小游戏已解锁数",
                NUMERIC_RANGES["mMiniGamesUnlocked"],
            ),
            (
                self.vasebreaker_var,
                "mVasebreakerUnlocked",
                "解谜模式已解锁数",
                NUMERIC_RANGES["mVasebreakerUnlocked"],
            ),
            (
                self.izombie_var,
                "mIZombieUnlocked",
                "我是僵尸已解锁数",
                NUMERIC_RANGES["mIZombieUnlocked"],
            ),
        ]
        self.boolean_specs: list[tuple[tk.BooleanVar, str, str]] = [
            (self.unlock_minigames_var, "mHasUnlockedMinigames", "解锁迷你游戏"),
            (self.unlock_puzzle_var, "mHasUnlockedPuzzleMode", "解锁解谜模式"),
            (self.unlock_survival_var, "mHasUnlockedSurvivalMode", "解锁生存模式"),
            (self.hard_mode_var, "mAdventureModeHard", "冒险困难模式"),
            # Present only in newer saves (v17+/v18+); guarded on load/collect.
            (self.classic_chooser_var, "mClassicSeedChooser", "经典选卡界面"),
            (self.coin_auto_collect_var, "mCoinAutoCollect", "金币自动收集"),
        ]

    def _trace_variables(self) -> None:
        for var, _field, _label, _range in self.numeric_specs:
            var.trace_add("write", self._on_ui_change)
        for var, _field, _label in self.boolean_specs:
            var.trace_add("write", self._on_ui_change)
        self.name_var.trace_add("write", self._on_ui_change)

    # ------------------------------------------------------------------
    # Styling
    # ------------------------------------------------------------------
    def _configure_styles(self) -> None:
        self.style = configure_ttk(self)

    # ------------------------------------------------------------------
    # Layout
    # ------------------------------------------------------------------
    def _build_ui(self) -> None:
        self.grid_columnconfigure(0, weight=0)
        self.grid_columnconfigure(1, weight=1)
        self.grid_rowconfigure(0, weight=1)
        self._build_sidebar()
        self.body = tk.Frame(self, bg=BG)
        self.body.grid(row=0, column=1, sticky="nsew")
        self.body.grid_columnconfigure(0, weight=1)
        self.body.grid_rowconfigure(2, weight=1)
        self._build_header()
        self._build_summary_cards()
        self._build_notebook()
        self._build_footer()

    def _build_sidebar(self) -> None:
        sidebar = tk.Frame(self, bg=SIDEBAR, width=216)
        sidebar.grid(row=0, column=0, sticky="ns")
        sidebar.grid_propagate(False)
        sidebar.pack_propagate(False)

        brand = tk.Frame(sidebar, bg=SIDEBAR)
        brand.pack(fill="x", padx=20, pady=(24, 22))
        mark = tk.Canvas(brand, width=40, height=40, bg=SIDEBAR, highlightthickness=0)
        mark.pack(side="left")
        _round_rect(mark, 1, 1, 39, 39, 12, fill="#2B9B78", outline="#2B9B78")
        mark.create_text(20, 19, text="植", fill="#FFFFFF", font=(FONT, 15, "bold"))
        brand_text = tk.Frame(brand, bg=SIDEBAR)
        brand_text.pack(side="left", padx=(10, 0))
        tk.Label(
            brand_text, text="植物娘大战僵尸", bg=SIDEBAR, fg="#FFFFFF",
            font=(FONT, 12, "bold"), anchor="w",
        ).pack(anchor="w")
        tk.Label(
            brand_text, text="存档修改器", bg=SIDEBAR, fg=SIDEBAR_MUTED,
            font=FONT_SMALL, anchor="w",
        ).pack(anchor="w", pady=(1, 0))

        self._nav_buttons: dict[str, NavItem] = {}
        nav = tk.Frame(sidebar, bg=SIDEBAR)
        nav.pack(fill="x", padx=14, pady=(6, 0))
        for key, title in (
            ("live", "阵容编辑器"),
            ("resources", "资源与进度"),
            ("unlocks", "解锁与模式"),
            ("save", "保存方式"),
        ):
            item = NavItem(nav, title, lambda name=key: self._show_page(name))
            item.pack(fill="x", pady=3)
            self._nav_buttons[key] = item

        side_foot = tk.Frame(sidebar, bg=SIDEBAR)
        side_foot.pack(side="bottom", fill="x", padx=22, pady=22)
        tk.Label(
            side_foot, text="PGVZ Editor", bg=SIDEBAR, fg="#DCEFE5",
            font=FONT_BUTTON_SMALL, anchor="w",
        ).pack(anchor="w")
        tk.Label(
            side_foot, text=f"v{__version__}  ·  仅在本机运行", bg=SIDEBAR,
            fg=SIDEBAR_MUTED, font=FONT_TINY, anchor="w",
        ).pack(anchor="w", pady=(2, 0))

    def _build_header(self) -> None:
        header = tk.Frame(self.body, bg=BG)
        header.grid(row=0, column=0, sticky="ew", padx=28, pady=(20, 12))
        header.grid_columnconfigure(0, weight=1)
        left = tk.Frame(header, bg=BG)
        left.grid(row=0, column=0, sticky="w")
        tk.Label(
            left, textvariable=self.header_meta_var, bg=BG, fg=MUTED,
            font=FONT_SMALL, anchor="w", justify="left",
        ).pack(anchor="w")
        right = tk.Frame(header, bg=BG)
        right.grid(row=0, column=1, sticky="e")
        PillButton(
            right, "重新读取原档", self._reset_changes, variant="ghost",
            height=36, padx=14, font=FONT_BUTTON_SMALL,
        ).pack(side="left", padx=(0, 6))
        PillButton(
            right, "打开其他存档…", self._open_other, variant="secondary",
            height=36, padx=16, font=FONT_BUTTON_SMALL,
        ).pack(side="left")

    def _build_summary_cards(self) -> None:
        bar = tk.Frame(
            self.body, bg=CARD, highlightbackground=BORDER, highlightthickness=1
        )
        bar.grid(row=1, column=0, sticky="ew", padx=28, pady=(0, 14))
        bar.grid_rowconfigure(0, weight=1)
        cards = [
            ("当前玩家", self.summary_name_var, INK),
            ("存档槽", self.summary_slot_var, INK),
            ("金币", self.summary_coins_var, INK),
            ("冒险进度", self.summary_level_var, INK),
            ("格式校验", self.summary_check_var, GREEN),
        ]
        for index, (caption, variable, color) in enumerate(cards):
            column = index * 2
            bar.grid_columnconfigure(column, weight=1, uniform="summary")
            cell = tk.Frame(bar, bg=CARD, padx=18, pady=11)
            cell.grid(row=0, column=column, sticky="nsew")
            tk.Label(
                cell, text=caption, bg=CARD, fg=MUTED, font=FONT_SMALL
            ).pack(anchor="w")
            tk.Label(
                cell, textvariable=variable, bg=CARD, fg=color,
                font=FONT_SUMMARY_VALUE,
            ).pack(anchor="w", pady=(2, 0))
            if index < len(cards) - 1:
                tk.Frame(bar, bg=BORDER, width=1, height=36).grid(
                    row=0, column=column + 1, sticky="ns", pady=14
                )

    def _new_tab(self, key: str) -> tk.Frame:
        scroll_page = ScrollableFrame(self._page_host, background=CARD)
        scroll_page.grid(row=0, column=0, sticky="nsew")
        self._scrollable_pages.append(scroll_page)
        frame = tk.Frame(scroll_page.content, bg=CARD, padx=28, pady=20)
        frame.pack(fill="both", expand=True, anchor="nw")
        self._pages[key] = scroll_page
        return frame

    def _build_notebook(self) -> None:
        self._page_host = tk.Frame(
            self.body, bg=CARD, highlightbackground=BORDER, highlightthickness=1
        )
        self._page_host.grid(row=2, column=0, sticky="nsew", padx=28)
        self._page_host.grid_rowconfigure(0, weight=1)
        self._page_host.grid_columnconfigure(0, weight=1)
        self._pages: dict[str, tk.Frame] = {}
        self.current_page: str | None = None
        self._scrollable_pages: list[ScrollableFrame] = []
        live_page = ScrollableFrame(self._page_host, background=CARD)
        live_page.grid(row=0, column=0, sticky="nsew")
        self._scrollable_pages.append(live_page)
        self.memory_panel = LiveMemoryPanel(live_page.content, RESOURCE_DIR, APP_DIR)
        self.memory_panel.pack(fill="x", expand=True)
        self._pages["live"] = live_page
        self._build_resources_tab(self._new_tab("resources"))
        self._build_unlocks_tab(self._new_tab("unlocks"))
        self._build_independent_tab(self._new_tab("save"))
        for scroll_page in self._scrollable_pages:
            scroll_page.bind_mousewheel()
        self._show_page("live")

    def _show_page(self, key: str) -> None:
        page = self._pages.get(key)
        if page is None:
            return
        for name, button in self._nav_buttons.items():
            button.set_active(name == key)
        page.tkraise()
        self.current_page = key

    @staticmethod
    def _tab_heading(parent: tk.Misc, title: str, subtitle: str) -> None:
        tk.Label(
            parent, text=title, bg=CARD, fg=INK, font=FONT_PAGE, anchor="w"
        ).pack(anchor="w")
        tk.Label(
            parent, text=subtitle, bg=CARD, fg=MUTED, font=FONT_SMALL,
            justify="left", anchor="w",
        ).pack(anchor="w", pady=(3, 12))

    def _build_resources_tab(self, tab: tk.Frame) -> None:
        self._tab_heading(
            tab, "资源与进度", "修改会先保存在内存中，不会立即写入原档。"
        )
        grid = tk.Frame(tab, bg=CARD)
        grid.pack(fill="x", anchor="n")
        for col in range(2):
            grid.grid_columnconfigure(col, weight=1, uniform="res-field")

        def add_field(
            row: int,
            col: int,
            label: str,
            variable: tk.StringVar,
            hint: str,
            *,
            spin: tuple[int, int] | None = None,
        ) -> tk.Widget:
            padx = (0, 6) if col == 0 else (6, 0)
            pady = (0, 6) if row < 3 else (0, 0)
            card = tk.Frame(
                grid, bg=SURFACE_SOFT, highlightbackground=BORDER,
                highlightthickness=1, padx=16, pady=9,
            )
            card.grid(row=row, column=col, sticky="nsew", padx=padx, pady=pady)
            tk.Label(
                card, text=label, bg=SURFACE_SOFT, fg=INK, font=FONT_BODY_BOLD,
                anchor="w",
            ).pack(anchor="w")
            if spin is not None:
                low, high = spin
                widget: tk.Widget = ttk.Spinbox(
                    card, from_=low, to=high, increment=1, textvariable=variable,
                    style="Clean.TSpinbox", width=9, font=FONT_BODY_BOLD,
                )
                widget.pack(anchor="w", pady=(6, 4))
            else:
                widget = ttk.Entry(
                    card, textvariable=variable, style="Clean.TEntry",
                    width=28, font=FONT_BODY_BOLD,
                )
                widget.pack(fill="x", pady=(6, 4))
            tk.Label(
                card, text=hint, bg=SURFACE_SOFT, fg=MUTED, font=FONT_SMALL,
                anchor="w",
            ).pack(anchor="w")
            return widget

        add_field(0, 0, "玩家名称", self.name_var, "1–32 个字符")
        add_field(0, 1, "金币", self.coins_var, "0 – 999,999")
        add_field(
            1, 0, "当前冒险关卡", self.level_var,
            "1 – 50 · 第 50 关为最终关", spin=(1, 50),
        )
        add_field(
            1, 1, "已通关次数", self.finished_var,
            "每完整通关一轮 +1，不会补发奖励",
        )
        add_field(
            2, 0, "击杀僵尸数", self.zombies_var, "64 位整数统计值"
        )
        add_field(
            2, 1, "累计消费金币", self.moneyspent_var, "不影响当前持有的金币"
        )
        add_field(
            3, 0, "游玩时间（活跃）", self.playtime_active_var,
            "游戏内部计数，单位以游戏为准",
        )
        add_field(
            3, 1, "游玩时间（非活跃）", self.playtime_inactive_var,
            "游戏内部计数，单位以游戏为准",
        )

        tip = tk.Frame(
            tab, bg=WARN_SOFT, highlightbackground=WARN_BORDER,
            highlightthickness=1, padx=16, pady=10,
        )
        tip.pack(fill="x", pady=(16, 0))
        tk.Label(
            tip, text="提示", bg=WARN_SOFT, fg=WARN, font=FONT_BODY_BOLD
        ).pack(side="left")
        tk.Label(
            tip,
            text="关卡与通关次数独立，修改后不会补发奖励、最高分或成就；相关解锁请在“解锁与模式”中调整。",
            bg=WARN_SOFT, fg=WARN, font=FONT_SMALL, justify="left",
        ).pack(side="left", padx=(10, 0))

    def _build_unlocks_tab(self, tab: tk.Frame) -> None:
        self._tab_heading(
            tab, "解锁与模式",
            "模式入口、解锁计数与植物图鉴可以分别调整；其余进度保持原样。",
        )
        columns = tk.Frame(tab, bg=CARD)
        columns.pack(fill="x")
        for col in range(2):
            columns.grid_columnconfigure(col, weight=1, uniform="unlock-column")

        left = tk.Frame(
            columns, bg=SURFACE_SOFT, highlightbackground=BORDER,
            highlightthickness=1, padx=18, pady=12,
        )
        left.grid(row=0, column=0, sticky="nsew", padx=(0, 6))
        tk.Label(
            left, text="模式入口", bg=SURFACE_SOFT, fg=INK, font=FONT_SECTION
        ).pack(anchor="w")
        tk.Label(
            left, text="按需开启对应玩法入口。", bg=SURFACE_SOFT, fg=MUTED,
            font=FONT_SMALL,
        ).pack(anchor="w", pady=(2, 8))
        options = tk.Frame(left, bg=SURFACE_SOFT)
        options.pack(anchor="w")
        for idx, (var, _field, label) in enumerate(self.boolean_specs):
            CheckOption(options, text=label, variable=var).grid(
                row=idx // 2, column=idx % 2, sticky="w",
                padx=(0, 10), pady=1,
            )

        right = tk.Frame(
            columns, bg=SURFACE_SOFT, highlightbackground=BORDER,
            highlightthickness=1, padx=16, pady=12,
        )
        right.grid(row=0, column=1, sticky="nsew", padx=(6, 0))
        tk.Label(
            right, text="解锁计数", bg=SURFACE_SOFT, fg=INK, font=FONT_SECTION
        ).pack(anchor="w")
        tk.Label(
            right, text="可分别设置可解锁上限与已解锁数量。", bg=SURFACE_SOFT,
            fg=MUTED, font=FONT_SMALL,
        ).pack(anchor="w", pady=(2, 8))
        counters = tk.Frame(right, bg=SURFACE_SOFT)
        counters.pack(fill="x")
        counters.grid_columnconfigure(2, weight=1)

        def counter_row(
            row: int, label: str, var: tk.StringVar, high: int, hint: str
        ) -> None:
            tk.Label(
                counters, text=label, bg=SURFACE_SOFT, fg=INK,
                font=FONT_BUTTON_SMALL,
            ).grid(row=row, column=0, sticky="w", pady=4, padx=(0, 8))
            ttk.Spinbox(
                counters, from_=0, to=high, increment=1, textvariable=var,
                style="Clean.TSpinbox", width=5, font=FONT_SMALL,
            ).grid(row=row, column=1, sticky="w", pady=4)
            tk.Label(
                counters, text=hint, bg=SURFACE_SOFT, fg=MUTED, font=FONT_SMALL
            ).grid(row=row, column=2, sticky="w", pady=4, padx=(10, 0))

        counter_row(0, "小游戏可解锁上限", self.minigame_limit_var, 20, "0–20")
        counter_row(1, "小游戏已解锁数", self.minigame_unlocked_var, 20, "≤ 上限")
        PillButton(
            counters, "一键补满", self._fill_minigame_counts,
            variant="soft", height=30, padx=10, font=FONT_BUTTON_SMALL,
        ).grid(row=0, column=3, rowspan=2, padx=(8, 0), sticky="e")
        counter_row(2, "解谜模式已解锁数", self.vasebreaker_var, 10, "0–10")
        counter_row(3, "我是僵尸已解锁数", self.izombie_var, 10, "0–10")
        PillButton(
            counters, "两项补满", self._fill_puzzle_counts,
            variant="soft", height=30, padx=10, font=FONT_BUTTON_SMALL,
        ).grid(row=2, column=3, rowspan=2, padx=(8, 0), sticky="e")

        almanac = tk.Frame(
            tab, bg=SURFACE_SOFT, highlightbackground=BORDER,
            highlightthickness=1, padx=18, pady=10,
        )
        almanac.pack(fill="x", pady=(12, 0))
        left_almanac = tk.Frame(almanac, bg=SURFACE_SOFT)
        left_almanac.pack(side="left", fill="x", expand=True)
        tk.Label(
            left_almanac, text="植物图鉴", bg=SURFACE_SOFT, fg=INK,
            font=FONT_SECTION,
        ).pack(anchor="w")
        tk.Label(
            left_almanac, textvariable=self.almanac_var, bg=SURFACE_SOFT,
            fg=ACCENT_DARK, font=(FONT, 13, "bold"),
        ).pack(anchor="w", pady=(3, 2))
        tk.Label(
            left_almanac,
            text="只写入图鉴标记，不影响已购卡槽、花园植物或挑战分数。",
            bg=SURFACE_SOFT, fg=MUTED, font=FONT_SMALL,
        ).pack(anchor="w")
        PillButton(
            almanac, "一键全开", self._fill_almanac, variant="soft",
            height=34, padx=18, font=FONT_BUTTON_SMALL,
        ).pack(side="right", padx=(14, 0))

        tk.Label(
            tab,
            text="其余数据（挑战记录、已购物品、卡组与花园）会完整解析并原样保留。",
            bg=CARD, fg=FAINT, font=FONT_SMALL,
        ).pack(anchor="w", pady=(12, 0))

    def _build_independent_tab(self, tab: tk.Frame) -> None:
        self._tab_heading(
            tab, "保存方式",
            "优先新建独立存档槽，原档保持不动；如需直接覆盖原档，工具会先自动备份。",
        )
        info = tk.Frame(
            tab, bg=ACCENT_SOFT, highlightbackground=ACCENT_BORDER,
            highlightthickness=1, padx=18, pady=11,
        )
        info.pack(fill="x")
        tk.Label(
            info, text="新建独立存档槽", bg=ACCENT_SOFT, fg=ACCENT_DARK,
            font=FONT_SECTION,
        ).pack(anchor="w")
        tk.Label(
            info, text="推荐 · 不会改动任何已有存档", bg=ACCENT_SOFT,
            fg=ACCENT, font=FONT_SMALL,
        ).pack(anchor="w", pady=(2, 8))
        for text in (
            "① 先备份 users.dat 和所有已登记的玩家存档。",
            "② 新建下一个空闲的 userN.dat，写入新的档案 ID、名字和使用序号。",
            "③ 备份后把新 ID 登记到 users.dat：当前活动档案不变，已有存档逐字节保留。",
            "④ 重新进入游戏，在档案选择界面选择新名字即可使用。",
        ):
            tk.Label(
                info, text=text, bg=ACCENT_SOFT, fg=ACCENT_DARK,
                font=FONT_SMALL, justify="left", anchor="w",
            ).pack(anchor="w", pady=1)

        form = tk.Frame(
            tab, bg=SURFACE, highlightbackground=BORDER,
            highlightthickness=1, padx=18, pady=10,
        )
        form.pack(fill="x", pady=(12, 0))
        tk.Label(
            form, text="新存档玩家名", bg=SURFACE, fg=INK, font=FONT_BODY_BOLD
        ).pack(side="left")
        ttk.Entry(
            form, textvariable=self.new_slot_name_var, style="Clean.TEntry",
            width=28, font=FONT_BODY_BOLD,
        ).pack(side="left", padx=(14, 0))
        tk.Label(
            form, text="必须唯一 · 最多 32 个字符", bg=SURFACE, fg=MUTED,
            font=FONT_SMALL,
        ).pack(side="left", padx=(12, 0))
        tk.Label(
            tab, text="写入前请完全退出游戏；检测到 Lawn.exe 正在运行时会阻止写入。",
            bg=CARD, fg=MUTED, font=FONT_SMALL,
        ).pack(anchor="w", pady=(6, 0))

        tk.Label(
            tab, textvariable=self.live_dir_var, bg=CARD, fg=FAINT,
            font=FONT_TINY, anchor="w", justify="left", wraplength=880,
        ).pack(anchor="w", pady=(10, 3))
        slots_box = tk.Frame(
            tab, bg=SURFACE_SOFT, highlightbackground=BORDER,
            highlightthickness=1,
        )
        slots_box.pack(fill="x")
        self.slots_text = tk.Text(
            slots_box, height=3, bg=SURFACE_SOFT, fg=INK, font=FONT_SMALL,
            relief="flat", bd=0, padx=14, pady=10, wrap="word",
            cursor="arrow", highlightthickness=0,
        )
        self.slots_text.pack(fill="x")
        self.slots_text.configure(state="disabled")

        tk.Label(
            tab,
            text="直接覆盖仅对游戏目录中已登记的档案开放；只想导出文件，请使用“导出副本”。",
            bg=CARD, fg=MUTED, font=FONT_SMALL,
        ).pack(anchor="w", pady=(7, 0))

    def _build_footer(self) -> None:
        footer = tk.Frame(self.body, bg=BG)
        footer.grid(row=3, column=0, sticky="ew", padx=28, pady=(12, 18))
        footer.grid_columnconfigure(0, weight=1)
        self.status_label = tk.Label(
            footer, textvariable=self.status_var, bg=BG, fg=GREEN_DARK,
            font=FONT_BODY_BOLD, anchor="w", justify="left",
        )
        self.status_label.grid(row=0, column=0, sticky="w")
        buttons = tk.Frame(footer, bg=BG)
        buttons.grid(row=0, column=1, sticky="e", padx=(12, 0))
        PillButton(
            buttons, "导出副本…", self._export_copy, variant="secondary",
            height=38, padx=16, font=FONT_BUTTON_SMALL,
        ).pack(side="left", padx=(0, 8))
        PillButton(
            buttons, "直接覆盖原档…", self._overwrite_original, variant="danger",
            height=38, padx=16, font=FONT_BUTTON_SMALL,
        ).pack(side="left", padx=(0, 8))
        self.create_slot_button = PillButton(
            buttons, "另开独立存档槽并保存", self._create_slot, variant="primary",
            height=38, padx=18, font=FONT_BUTTON_SMALL,
        )
        self.create_slot_button.pack(side="left")

    # ------------------------------------------------------------------
    # Loading and live state
    # ------------------------------------------------------------------
    def _load_initial(self) -> None:
        candidates: list[Path] = []
        if self.userdata_dir and self.userdata_dir.is_dir():
            try:
                rows = list_profile_slots(self.userdata_dir)
                active_name = None
                try:
                    active_name = ProfileIndex.parse(
                        (self.userdata_dir / "users.dat").read_bytes()
                    ).active_user
                except Exception:
                    pass
                supported = [row for row in rows if row["supported"]]
                supported.sort(
                    key=lambda row: (
                        row["name"] != active_name,
                        not row["is_active"],
                        int(row["id"]),
                    )
                )
                candidates = [Path(str(row["path"])) for row in supported]
            except Exception:
                candidates = []
            if not candidates:
                candidates = sorted(self.userdata_dir.glob("user*.dat"), reverse=True)
        for candidate in candidates:
            try:
                self._load_profile(candidate)
                return
            except (OSError, SaveFormatError):
                continue
        self.header_meta_var.set("未找到可读取的当前玩家存档 · 请点击右上角“打开其他存档…”")
        self.status_label.configure(fg=DANGER)
        self.status_var.set("未载入存档")
        self._refresh_live_info()

    def _load_profile(self, path: Path) -> None:
        path = Path(path)
        raw = path.read_bytes()
        parsed = parse_profile(raw)
        self.source_path = path
        self.original_bytes = raw
        self.parsed = parsed
        self.loading = True
        try:
            self.name_var.set(parsed.name)
            self.coins_var.set(str(parsed.get("mCoins")))
            self.level_var.set(str(parsed.get("mLevel")))
            self.finished_var.set(str(parsed.get("mFinishedAdventure")))
            self.zombies_var.set(str(parsed.get("mZombiesKilled")))
            self.moneyspent_var.set(str(parsed.get("mMoneySpent")))
            self.playtime_active_var.set(str(parsed.get("mPlayTimeActivePlayer")))
            self.playtime_inactive_var.set(
                str(parsed.get("mPlayTimeInactivePlayer"))
            )
            self.minigame_limit_var.set(str(parsed.get("mMiniGamesUnlockable")))
            self.minigame_unlocked_var.set(str(parsed.get("mMiniGamesUnlocked")))
            self.vasebreaker_var.set(str(parsed.get("mVasebreakerUnlocked")))
            self.izombie_var.set(str(parsed.get("mIZombieUnlocked")))
            for var, field, _label in self.boolean_specs:
                var.set(
                    bool(parsed.get(field)) if field in parsed.fields else False
                )
            self._plant_all_pending = None
        finally:
            self.loading = False

        digest = hashlib.sha256(raw).hexdigest()
        self.header_meta_var.set(
            f"已载入 {path.name}  ·  {len(raw):,} 字节  ·  SHA-256 {digest[:16]}…"
        )
        self.summary_name_var.set(parsed.name)
        self.summary_slot_var.set(path.name)
        self.summary_coins_var.set(f"{parsed.get('mCoins'):,}")
        self.summary_level_var.set(f"第 {parsed.get('mLevel')} 关")
        self.summary_check_var.set("✓ 校验通过")
        self._refresh_almanac()
        self.new_slot_name_var.set(self._suggest_new_slot_name())
        self._refresh_live_info()
        self._refresh_status()

    def _suggest_new_slot_name(self) -> str:
        base = self.parsed.name if self.parsed else "Player"
        used: set[str] = set()
        if self.userdata_dir and (self.userdata_dir / "users.dat").is_file():
            try:
                for row in list_profile_slots(self.userdata_dir):
                    if row.get("name"):
                        used.add(str(row["name"]))
            except Exception:
                pass
        index = 1
        while True:
            suffix = "-改" if index == 1 else f"-改{index}"
            room = max(1, 32 - len(suffix))
            candidate = base[:room] + suffix
            if candidate not in used:
                return candidate
            index += 1

    def _refresh_almanac(self) -> None:
        if not self.parsed:
            self.almanac_var.set("未载入")
            return
        found = sum(self.parsed.plant_types_used)
        if self._plant_all_pending is True and found < 49:
            self.almanac_var.set(f"待写入 49 / 49（当前 {found} / 49）")
        elif self._plant_all_pending is False and found:
            self.almanac_var.set("待写入 0 / 49")
        else:
            self.almanac_var.set(f"已发现 {found} / 49")

    def _refresh_live_info(self) -> None:
        directory = self.userdata_dir
        self.live_dir_var.set(f"游戏存档目录：{directory if directory else '未找到 %APPDATA%'}")
        lines: list[str] = []
        if not directory or not (directory / "users.dat").is_file():
            lines.append("未找到已登记的游戏档案。仍可使用“导出副本”，但无法自动登记为新存档槽。")
        else:
            try:
                rows = list_profile_slots(directory)
                lines.append(f"已登记 {len(rows)} 个存档：")
                for row in rows:
                    tag = "当前活动" if row["is_active"] else "可选"
                    if row["supported"]:
                        lines.append(
                            f"  user{row['id']}.dat  ·  {row['name']}  ·  {tag}  ·  {row['size']:,} 字节  ·  可编辑"
                        )
                    else:
                        lines.append(
                            f"  user{row['id']}.dat  ·  {tag}  ·  本工具不支持的旧版/异常档：{row['error']}"
                        )
            except Exception as exc:
                lines.append(f"读取 users.dat 失败：{exc}")
        self.slots_text.configure(state="normal")
        self.slots_text.delete("1.0", "end")
        self.slots_text.insert("1.0", "\n".join(lines))
        self.slots_text.configure(state="disabled")

    # ------------------------------------------------------------------
    # Collecting / validating edits
    # ------------------------------------------------------------------
    def _collect_changes(self) -> tuple[dict[str, Any], list[str]]:
        if not self.parsed:
            return {}, ["尚未载入玩家存档。"]
        parsed = self.parsed
        changes: dict[str, Any] = {}
        errors: list[str] = []

        name = self.name_var.get()
        if name != parsed.name:
            if not name.strip():
                errors.append("玩家名称不能为空")
            elif len(name) > 32:
                errors.append("玩家名称不能超过 32 个字符")
            elif any(ord(ch) < 32 or ord(ch) == 127 for ch in name):
                errors.append("玩家名称不能包含控制字符")
            else:
                changes["mName"] = name

        for var, field, label, limits in self.numeric_specs:
            raw_text = var.get().strip().replace(",", "")
            if not re.fullmatch(r"[+-]?\d+", raw_text):
                errors.append(f"{label}：请输入整数")
                continue
            value = int(raw_text)
            low, high = limits
            if not low <= value <= high:
                errors.append(f"{label}：范围 {low:,} – {high:,}")
                continue
            if value != parsed.get(field):
                changes[field] = value

        for var, field, _label in self.boolean_specs:
            if field not in parsed.fields:
                continue  # option added in a newer save version
            value = bool(var.get())
            if value != bool(parsed.get(field)):
                changes[field] = value

        if self._plant_all_pending is not None:
            target = bool(self._plant_all_pending)
            if any(value != target for value in parsed.plant_types_used):
                changes["mPlantTypesUsed"] = target

        if not errors:
            prospective_limit = int(
                str(changes.get("mMiniGamesUnlockable", parsed.get("mMiniGamesUnlockable")))
            )
            prospective_unlocked = int(
                str(changes.get("mMiniGamesUnlocked", parsed.get("mMiniGamesUnlocked")))
            )
            if prospective_unlocked > prospective_limit:
                errors.append("小游戏已解锁数不能大于可解锁上限")
        return changes, errors

    def _refresh_status(self) -> None:
        if not self.parsed:
            self.status_label.configure(fg=DANGER)
            self.status_var.set("未载入存档 · 请先打开有效的 userN.dat")
            return
        changes, errors = self._collect_changes()
        if errors:
            more = f"（另有 {len(errors) - 1} 项）" if len(errors) > 1 else ""
            self.status_label.configure(fg=DANGER)
            self.status_var.set(f"请先修正：{errors[0]}{more} · 原档未改动")
        elif changes:
            self.status_label.configure(fg=WARN)
            self.status_var.set(f"有 {len(changes)} 项修改尚未保存 · 原档未改动")
        else:
            self.status_label.configure(fg=GREEN_DARK)
            self.status_var.set("已通过结构校验 · 当前没有修改")

    def _on_ui_change(self, *_args) -> None:
        if self.loading:
            return
        self._refresh_status()

    def _build_working(self) -> tuple[bytes, dict[str, Any], Any]:
        if not self.parsed or self.original_bytes is None:
            raise SaveFormatError("尚未载入可编辑的玩家存档。")
        changes, errors = self._collect_changes()
        if errors:
            raise SaveFormatError("\n".join(f"• {item}" for item in errors))
        working = apply_changes(self.original_bytes, changes)
        parsed_working = parse_profile(working)
        return working, changes, parsed_working

    # ------------------------------------------------------------------
    # Quick buttons
    # ------------------------------------------------------------------
    def _fill_minigame_counts(self) -> None:
        self.minigame_limit_var.set("20")
        self.minigame_unlocked_var.set("20")
        self._refresh_status()

    def _fill_puzzle_counts(self) -> None:
        self.vasebreaker_var.set("10")
        self.izombie_var.set("10")
        self._refresh_status()

    def _fill_almanac(self) -> None:
        if not self.parsed:
            return
        self._plant_all_pending = True if not all(self.parsed.plant_types_used) else None
        self._refresh_almanac()
        self._refresh_status()

    # ------------------------------------------------------------------
    # Actions
    # ------------------------------------------------------------------
    def _reset_changes(self) -> None:
        if not self.source_path:
            return
        try:
            self._load_profile(self.source_path)
        except (OSError, SaveFormatError) as exc:
            messagebox.showerror("重新读取失败", str(exc), parent=self)

    def _open_other(self) -> None:
        if self.parsed:
            changes, _errors = self._collect_changes()
            if changes and not messagebox.askyesno(
                "放弃当前修改？",
                "当前有尚未保存的修改。打开其他存档会丢弃这些内存中的修改，原档不受影响。继续吗？",
                parent=self,
            ):
                return
        initial = self.userdata_dir if self.userdata_dir and self.userdata_dir.is_dir() else APP_DIR
        chosen = filedialog.askopenfilename(
            parent=self,
            title="选择玩家存档 userN.dat",
            initialdir=str(initial),
            filetypes=[("植物娘大战僵尸玩家存档", "user*.dat"), ("所有 .dat 文件", "*.dat"), ("所有文件", "*.*")],
        )
        if not chosen:
            return
        try:
            self._load_profile(Path(chosen))
        except (OSError, SaveFormatError) as exc:
            messagebox.showerror("无法载入这个文件", str(exc), parent=self)

    @staticmethod
    def _fmt_value(field: str, value: Any) -> str:
        if isinstance(value, bool):
            return "开启" if value else "关闭"
        if field == "mPlantTypesUsed":
            return "全部 49 / 49" if value else "0 / 49"
        if isinstance(value, int):
            return f"{value:,}" if field not in ("mLevel", "mId", "mUseSeq") else str(value)
        return str(value)

    def _change_preview(self, changes: dict[str, Any], parsed: Any) -> str:
        labels = {"mName": "玩家名称", "mPlantTypesUsed": "植物图鉴"}
        for _var, field, label, _limits in self.numeric_specs:
            labels[field] = label
        for _var, field, label in self.boolean_specs:
            labels[field] = label
        lines: list[str] = []
        for field, value in changes.items():
            old_value = self.parsed.get(field) if field != "mPlantTypesUsed" else None
            if field == "mName":
                lines.append(f"  · {labels[field]}：{old_value}  →  {value}")
            else:
                lines.append(
                    f"  · {labels.get(field, field)}：{self._fmt_value(field, old_value)}  →  {self._fmt_value(field, value)}"
                )
        return "\n".join(lines)

    def _export_copy(self) -> None:
        try:
            working, changes, _parsed_working = self._build_working()
        except SaveFormatError as exc:
            messagebox.showwarning("还不能导出", str(exc), parent=self)
            return
        export_dir = APP_DIR / "exports"
        export_dir.mkdir(exist_ok=True)
        initial_name = f"{self.source_path.stem}-修改副本.dat"
        chosen = filedialog.asksaveasfilename(
            parent=self,
            title="导出修改后的独立 .dat 副本",
            initialdir=str(export_dir),
            initialfile=initial_name,
            defaultextension=".dat",
            filetypes=[("植物娘大战僵尸玩家存档", "*.dat"), ("所有文件", "*.*")],
        )
        if not chosen:
            return
        destination = Path(chosen)
        try:
            same_as_source = destination.resolve() == self.source_path.resolve()
        except OSError:
            same_as_source = False
        if same_as_source:
            messagebox.showerror(
                "不能覆盖原档",
                "导出目标不能是正在读取的源存档。请另取一个文件名；导出功能不会覆盖源文件。",
                parent=self,
            )
            return
        exists = destination.exists()
        if exists and not messagebox.askyesno(
            "覆盖已有文件？",
            f"目标文件已存在：\n{destination}\n\n要覆盖这个导出文件吗？（不是覆盖原档）",
            parent=self,
        ):
            return
        try:
            returned = export_modified_copy(
                working,
                destination,
                source=self.source_path,
                overwrite=exists,
            )
        except (OSError, SaveFormatError) as exc:
            messagebox.showerror("导出失败", str(exc), parent=self)
            return
        self.status_label.configure(fg=GREEN_DARK)
        self.status_var.set(f"✓ 已导出副本：{returned.name}  ·  原档仍未改动")
        messagebox.showinfo(
            "副本已导出",
            f"已保存并回读校验：\n{returned}\n\n原始存档没有被改动，users.dat 也没有被改动。",
            parent=self,
        )

    def _registered_live_profile_id(self) -> int | None:
        """Return the slot id only when the loaded file is a registered live save."""

        if not self.source_path or not self.userdata_dir:
            return None
        try:
            if self.source_path.resolve().parent != self.userdata_dir.resolve():
                return None
            match = re.fullmatch(
                r"user(\d+)\.dat", self.source_path.name, re.IGNORECASE
            )
            if not match:
                return None
            profile_id = int(match.group(1))
            index = ProfileIndex.parse(
                (self.userdata_dir / "users.dat").read_bytes()
            )
            return profile_id if profile_id in index.ids else None
        except (OSError, ValueError, SaveFormatError):
            return None

    def _overwrite_original(self) -> None:
        """Opt-in destructive save: back up, then replace the loaded live slot."""

        try:
            working, changes, _parsed_working = self._build_working()
        except SaveFormatError as exc:
            messagebox.showwarning("还不能保存", str(exc), parent=self)
            return
        if not self.parsed or not self.source_path:
            return
        if not changes:
            messagebox.showinfo(
                "没有需要写入的修改",
                "当前没有修改，无需覆盖原存档。\n可以从“另开独立存档槽”创建独立副本，或先修改字段。",
                parent=self,
            )
            return
        profile_id = self._registered_live_profile_id()
        if profile_id is None:
            messagebox.showerror(
                "只能覆盖游戏已登记的原档",
                "当前载入的不是游戏存档目录中已登记的 userN.dat。\n"
                "为避免误覆盖副本或备份文件，请使用“导出副本…”；"
                "若要改真实原档，请先打开游戏目录中的 userN.dat。",
                parent=self,
            )
            return
        if "mName" in changes:
            messagebox.showwarning(
                "直接覆盖不支持改名",
                "直接覆盖不能同时修改玩家名，否则 users.dat 的活动用户名可能与存档不一致。\n"
                "请保留原玩家名后再直接覆盖；需要改名请使用“另开独立存档槽并保存”。",
                parent=self,
            )
            return
        if is_game_running():
            messagebox.showwarning(
                "请先退出游戏",
                "检测到 Lawn.exe 正在运行。请先在游戏内保存并完全退出游戏，再直接覆盖原档；"
                "否则游戏内存中的旧数据或退出保存可能再次覆盖你的修改。",
                parent=self,
            )
            return
        try:
            current_disk = self.source_path.read_bytes()
        except OSError as exc:
            messagebox.showerror("无法读取原档", str(exc), parent=self)
            return
        if current_disk != self.original_bytes:
            messagebox.showerror(
                "原档已在磁盘上变化",
                "载入之后，磁盘上的这个存档已经被其他程序更新。\n"
                "为避免用旧数据覆盖新进度，请点击“重新读取原档”，再重新修改并覆盖。",
                parent=self,
            )
            return

        change_text = self._change_preview(changes, self.parsed)
        if not messagebox.askyesno(
            "确认直接覆盖原存档？",
            f"即将直接覆盖游戏原档：\n{self.source_path}\n\n"
            f"将写入以下 {len(changes)} 项修改：\n{change_text}\n\n"
            f"覆盖前会自动备份到工具目录的 backups\\时间戳\\：\n"
            f"  · {self.source_path.name}（旧内容）\n  · users.dat（当前索引）\n"
            f"玩家名称不会改变；其余未列字段逐字节保留。\n\n"
            f"警告：确认后磁盘上的原档会立即被新数据替换。\n"
            f"请确保游戏已经完全退出。确定直接覆盖吗？",
            parent=self,
        ):
            return
        backup = unique_backup_dir(APP_DIR / "backups")
        try:
            result = overwrite_registered_profile(
                self.userdata_dir,
                profile_id,
                working,
                expected_original=self.original_bytes,
                backup_dir=backup,
            )
        except (OSError, SaveFormatError) as exc:
            messagebox.showerror("覆盖原档失败", str(exc), parent=self)
            return
        try:
            self._load_profile(result.slot_path)
        except (OSError, SaveFormatError) as exc:
            messagebox.showerror("覆盖已完成但重新载入失败", str(exc), parent=self)
            return
        self.status_label.configure(fg=GREEN_DARK)
        self.status_var.set(
            f"✓ 已直接覆盖 {result.slot_path.name}  ·  旧内容已备份 · SHA-256 {result.sha256_after[:10]}…"
        )
        messagebox.showinfo(
            "原存档已直接覆盖",
            f"已更新并回读校验：\n{result.slot_path}\n\n"
            f"覆盖前内容已备份到：\n{result.backup_dir}\n"
            f"新文件 SHA-256：{result.sha256_after}\n\n"
            f"请重新进入游戏加载这个档案。"
            f"如需回到覆盖前，请先退出游戏，再把备份目录中的 "
            f"{result.slot_path.name} 复制回游戏 userdata 目录。",
            parent=self,
        )

    def _create_slot(self) -> None:
        try:
            working, changes, _parsed_working = self._build_working()
        except SaveFormatError as exc:
            messagebox.showwarning("还不能保存", str(exc), parent=self)
            return
        directory = self.userdata_dir
        if not directory or not (directory / "users.dat").is_file():
            messagebox.showerror(
                "找不到游戏档案目录",
                "没有找到 %APPDATA%\\ZBC\\PlantGirlsVsZombies\\docs\\userdata\\users.dat，无法登记新存档槽。\n仍可使用“导出副本”。",
                parent=self,
            )
            return
        if is_game_running():
            messagebox.showwarning(
                "请先退出游戏",
                "检测到 Lawn.exe 正在运行。请先在游戏内保存并完全退出游戏，再点击保存；否则游戏退出时可能把档案列表写回旧内容。",
                parent=self,
            )
            return
        new_name = self.new_slot_name_var.get().strip()
        if not new_name:
            messagebox.showwarning("缺少新档名字", "请先填写新独立存档的玩家名。", parent=self)
            return
        try:
            rows = list_profile_slots(directory)
            existing_names = {str(row["name"]) for row in rows if row.get("name")}
            next_id = max((int(row["id"]) for row in rows), default=0) + 1
        except Exception as exc:
            messagebox.showerror("无法读取游戏档案目录", str(exc), parent=self)
            return
        if new_name in existing_names:
            messagebox.showwarning(
                "名字已存在",
                f"游戏里已经有名为“{new_name}”的档案。请修改“新存档里的玩家名”后再保存。",
                parent=self,
            )
            return
        if (directory / f"user{next_id}.dat").exists():
            messagebox.showerror(
                "发现未登记的旧文件",
                f"user{next_id}.dat 已存在但没有登记在 users.dat 中。为避免覆盖，工具已停止。请先自行备份并移走这个旧文件。",
                parent=self,
            )
            return
        change_text = self._change_preview(changes, self.parsed)
        if changes:
            body = f"将应用以下 {len(changes)} 项修改：\n{change_text}\n\n"
            question = "确认创建新的独立存档槽吗？"
        else:
            body = "你还没有修改任何字段；将创建一份与当前原档内容相同、但身份独立的新存档。\n\n"
            question = "确认创建这个独立副本吗？"
        if not messagebox.askyesno(
            "确认另开独立存档槽",
            f"{body}新档名字：{new_name}\n将新建：user{next_id}.dat\n"
            f"会更新 users.dat（先备份原索引），活动用户仍是原档案。\n"
            f"原始 {self.source_path.name} / 现有其他存档不会被修改。\n\n{question}",
            parent=self,
        ):
            return
        backup = unique_backup_dir(APP_DIR / "backups")
        try:
            result = create_independent_slot(
                directory,
                working,
                new_name,
                backup_dir=backup,
            )
        except (OSError, SaveFormatError) as exc:
            messagebox.showerror("创建独立存档槽失败", str(exc), parent=self)
            return

        # Keep an additional copy of the newly written slot inside the tool folder.
        archive_path: Path | None = None
        try:
            archive_dir = APP_DIR / "exports" / "created"
            archive_dir.mkdir(parents=True, exist_ok=True)
            stamp = datetime.now().strftime("%Y%m%d-%H%M%S")
            archive_path = archive_dir / f"{stamp}-user{result.new_id}.dat"
            export_modified_copy(result.saved_profile.raw, archive_path)
        except Exception:
            archive_path = None

        self.new_slot_name_var.set(self._suggest_new_slot_name())
        self._refresh_live_info()
        self.status_label.configure(fg=GREEN_DARK)
        self.status_var.set(
            f"✓ 已创建独立存档 user{result.new_id}.dat（{new_name}） · 原档未动"
        )
        archive_text = f"\n工具目录副本：{archive_path}" if archive_path else ""
        messagebox.showinfo(
            "独立存档槽已创建",
            f"新档：{new_name}\n文件：user{result.new_id}.dat\n"
            f"位置：{result.slot_path}\n\n"
            f"原索引和所有已有存档已备份到：\n{result.backup_dir}\n"
            f"{archive_text}\n\n"
            f"原始存档没有被修改。重新进入游戏，在档案选择界面选择“{new_name}”即可。",
            parent=self,
        )

    def _on_close(self) -> None:
        changes: dict[str, Any] = {}
        if self.parsed:
            try:
                changes, _errors = self._collect_changes()
            except Exception:
                changes = {}
        if changes and not messagebox.askyesno(
            "退出修改器？",
            "当前有尚未导出的修改。它们是内存中的草稿，退出就会丢失；原始存档没有被改动。\n\n确定退出吗？",
            parent=self,
        ):
            return
        self.memory_panel.shutdown()
        self.destroy()


def main() -> None:
    app = SaveEditorApp()
    app.mainloop()


if __name__ == "__main__":
    main()
