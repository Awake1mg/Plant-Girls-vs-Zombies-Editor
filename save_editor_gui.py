"""Plant Girls vs Zombies Editor (pgvz-editor) desktop application."""

from __future__ import annotations

from datetime import datetime
import hashlib
import os
from pathlib import Path
import re
import subprocess
import sys
import tkinter as tk
from tkinter import filedialog, messagebox, ttk
from typing import Any

__version__ = "0.0.3"
APP_NAME = "Plant Girls vs Zombies Editor"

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
    read_profile_file,
)
from live_editor import LiveMemoryPanel  # noqa: E402

# ---------------------------------------------------------------------------
# Theme
# ---------------------------------------------------------------------------
BG = "#F3EFE2"
CARD = "#FFFDF7"
INK = "#1F2E28"
MUTED = "#6A786F"
GREEN = "#1D5A47"
GREEN_DARK = "#143F33"
GREEN_SOFT = "#E5F0E8"
GREEN_SOFT_BORDER = "#ADCAB5"
GOLD = "#D9A441"
GOLD_SOFT = "#FFF5D9"
GOLD_BORDER = "#E8D49A"
DANGER = "#AC4236"
DANGER_SOFT = "#FBEAE5"
BORDER = "#DAD4C2"
HEADER_BTN = "#2C705B"
HEADER_BTN_ACTIVE = "#39876F"

FONT = "Microsoft YaHei UI"
FONT_TITLE = (FONT, 22, "bold")
FONT_SUBTITLE = (FONT, 10)
FONT_SECTION = (FONT, 15, "bold")
FONT_BODY = (FONT, 10)
FONT_BODY_BOLD = (FONT, 10, "bold")
FONT_SMALL = (FONT, 9)
FONT_TINY = (FONT, 8)
FONT_TAB = (FONT, 10, "bold")
FONT_SUMMARY_VALUE = (FONT, 14, "bold")
FONT_BUTTON = (FONT, 10, "bold")
FONT_MONO = ("Cascadia Mono", 9)


def _flat_button(
    parent: tk.Misc,
    text: str,
    command,
    *,
    bg: str,
    fg: str,
    hover: str,
    padx: int = 16,
    pady: int = 8,
    font=FONT_BUTTON,
    **kwargs,
) -> tk.Button:
    button = tk.Button(
        parent,
        text=text,
        command=command,
        bg=bg,
        fg=fg,
        activebackground=hover,
        activeforeground=fg,
        relief="flat",
        bd=0,
        highlightthickness=0,
        padx=padx,
        pady=pady,
        font=font,
        cursor="hand2",
        **kwargs,
    )
    return button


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
        self.title(f"{APP_NAME} v{__version__}")
        self.geometry("1240x1000")
        self.minsize(1120, 900)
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

        self.unlock_minigames_var = tk.BooleanVar()
        self.unlock_puzzle_var = tk.BooleanVar()
        self.unlock_survival_var = tk.BooleanVar()
        self.hard_mode_var = tk.BooleanVar()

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
        self.almanac_var = tk.StringVar(value="图鉴未载入")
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
        self.style = ttk.Style(self)
        try:
            self.style.theme_use("clam")
        except tk.TclError:
            pass
        self.style.configure(
            "Editor.TNotebook",
            background=BG,
            borderwidth=0,
            tabmargins=(0, 0, 0, 0),
        )
        self.style.configure(
            "Editor.TNotebook.Tab",
            background="#E5DFCD",
            foreground=MUTED,
            padding=(24, 11),
            font=FONT_TAB,
            borderwidth=0,
        )
        self.style.map(
            "Editor.TNotebook.Tab",
            background=[("selected", CARD), ("active", "#EFEADB")],
            foreground=[("selected", GREEN_DARK), ("active", INK)],
            padding=[("selected", (24, 11)), ("!selected", (24, 10))],
        )
        self.style.configure(
            "Field.TEntry",
            fieldbackground="#FFFEFA",
            foreground=INK,
            bordercolor=BORDER,
            lightcolor=BORDER,
            darkcolor=BORDER,
            insertcolor=INK,
            padding=(9, 7),
        )
        self.style.map(
            "Field.TEntry",
            bordercolor=[("focus", GREEN), ("disabled", BORDER)],
            lightcolor=[("focus", GREEN)],
            darkcolor=[("focus", GREEN)],
            fieldbackground=[("disabled", "#ECE9DE")],
        )
        self.style.configure(
            "Field.TSpinbox",
            fieldbackground="#FFFEFA",
            foreground=INK,
            bordercolor=BORDER,
            lightcolor=BORDER,
            darkcolor=BORDER,
            arrowcolor=GREEN_DARK,
            insertcolor=INK,
            padding=(8, 6),
        )
        self.style.map(
            "Field.TSpinbox",
            bordercolor=[("focus", GREEN)],
            lightcolor=[("focus", GREEN)],
            darkcolor=[("focus", GREEN)],
        )
        self.style.configure(
            "Card.TCheckbutton",
            background=CARD,
            foreground=INK,
            font=FONT_BODY,
            padding=(2, 4),
        )
        self.style.map(
            "Card.TCheckbutton",
            background=[("active", CARD)],
            foreground=[("active", GREEN_DARK)],
        )

    # ------------------------------------------------------------------
    # Layout
    # ------------------------------------------------------------------
    def _build_ui(self) -> None:
        self.grid_columnconfigure(0, weight=1)
        self.grid_rowconfigure(1, weight=1)
        self._build_header()
        self.body = tk.Frame(self, bg=BG)
        self.body.grid(row=1, column=0, sticky="nsew", padx=26, pady=(14, 10))
        self.body.grid_columnconfigure(0, weight=1)
        self.body.grid_rowconfigure(1, weight=1)
        self._build_summary_cards()
        self._build_notebook()
        self._build_footer()

    def _build_header(self) -> None:
        header = tk.Frame(self, bg=GREEN, height=112)
        header.grid(row=0, column=0, sticky="ew")
        header.grid_propagate(False)
        header.grid_columnconfigure(0, weight=1)

        left = tk.Frame(header, bg=GREEN)
        left.grid(row=0, column=0, sticky="w", padx=30, pady=(17, 10))
        tk.Label(
            left,
            text="Plant Girls vs Zombies Editor",
            bg=GREEN,
            fg="#FFFFFF",
            font=FONT_TITLE,
        ).pack(anchor="w")
        tk.Label(
            left,
            textvariable=self.header_meta_var,
            bg=GREEN,
            fg="#ADD2BC",
            font=FONT_SMALL,
        ).pack(anchor="w", pady=(5, 0))

        right = tk.Frame(header, bg=GREEN)
        right.grid(row=0, column=1, sticky="e", padx=30, pady=22)
        _flat_button(
            right,
            "打开其他存档…",
            self._open_other,
            bg=HEADER_BTN,
            fg="#FFFFFF",
            hover=HEADER_BTN_ACTIVE,
            padx=18,
            pady=10,
        ).pack(side="right")
        _flat_button(
            right,
            "重新读取原档",
            self._reset_changes,
            bg=GREEN,
            fg="#D8EBDE",
            hover="#276451",
            padx=14,
            pady=10,
            font=FONT_BODY,
        ).pack(side="right", padx=(0, 8))

    def _build_summary_cards(self) -> None:
        row = tk.Frame(self.body, bg=BG)
        row.grid(row=0, column=0, sticky="ew", pady=(0, 12))
        for index in range(5):
            row.grid_columnconfigure(index, weight=1, uniform="summary")
        cards = [
            ("当前玩家", self.summary_name_var),
            ("存档槽 / ID", self.summary_slot_var),
            ("金币", self.summary_coins_var),
            ("冒险进度", self.summary_level_var),
            ("格式校验", self.summary_check_var),
        ]
        for index, (caption, variable) in enumerate(cards):
            card = tk.Frame(
                row,
                bg=CARD,
                highlightbackground=BORDER,
                highlightthickness=1,
                padx=16,
                pady=10,
            )
            card.grid(
                row=0,
                column=index,
                sticky="nsew",
                padx=(0 if index == 0 else 6, 0 if index == 4 else 6),
            )
            tk.Label(
                card, text=caption, bg=CARD, fg=MUTED, font=FONT_SMALL
            ).pack(anchor="w")
            tk.Label(
                card,
                textvariable=variable,
                bg=CARD,
                fg=GREEN_DARK,
                font=FONT_SUMMARY_VALUE,
            ).pack(anchor="w", pady=(2, 0))

    def _new_tab(self, title: str) -> tk.Frame:
        frame = tk.Frame(
            self.notebook,
            bg=CARD,
            highlightbackground=BORDER,
            highlightthickness=1,
            padx=28,
            pady=22,
        )
        self.notebook.add(frame, text=title)
        return frame

    def _build_notebook(self) -> None:
        self.notebook = ttk.Notebook(self.body, style="Editor.TNotebook")
        self.notebook.grid(row=1, column=0, sticky="nsew")
        self.memory_panel = LiveMemoryPanel(self.notebook, RESOURCE_DIR, APP_DIR)
        self.notebook.add(self.memory_panel, text="  阵容与内存  ")
        self._build_resources_tab(self._new_tab("  资源与进度  "))
        self._build_unlocks_tab(self._new_tab("  解锁与模式  "))
        self._build_independent_tab(self._new_tab("  保存方式  "))

    @staticmethod
    def _tab_heading(parent: tk.Misc, title: str, subtitle: str) -> None:
        tk.Label(
            parent, text=title, bg=CARD, fg=INK, font=FONT_SECTION
        ).pack(anchor="w")
        tk.Label(
            parent,
            text=subtitle,
            bg=CARD,
            fg=MUTED,
            font=FONT_SMALL,
            justify="left",
        ).pack(anchor="w", pady=(3, 14))

    def _field_row(
        self,
        parent: tk.Misc,
        row: int,
        label: str,
        variable: tk.StringVar,
        hint: str,
        *,
        width: int = 24,
        spin: tuple[int, int] | None = None,
        col_offset: int = 0,
    ) -> tk.Widget:
        tk.Label(
            parent,
            text=label,
            bg=CARD,
            fg=INK,
            font=FONT_BODY_BOLD,
            anchor="w",
        ).grid(row=row, column=col_offset, sticky="w", padx=(0, 18), pady=7)
        if spin is not None:
            low, high = spin
            widget = ttk.Spinbox(
                parent,
                from_=low,
                to=high,
                increment=1,
                textvariable=variable,
                style="Field.TSpinbox",
                width=max(8, width - 4),
                font=FONT_BODY,
            )
        else:
            widget = ttk.Entry(
                parent,
                textvariable=variable,
                style="Field.TEntry",
                width=width,
                font=FONT_BODY,
            )
        widget.grid(row=row, column=1 + col_offset, sticky="w", pady=7)
        tk.Label(
            parent,
            text=hint,
            bg=CARD,
            fg=MUTED,
            font=FONT_SMALL,
            justify="left",
        ).grid(
            row=row,
            column=2 + col_offset,
            sticky="w",
            padx=(18, 0),
            pady=7,
        )
        return widget

    def _build_resources_tab(self, tab: tk.Frame) -> None:
        self._tab_heading(
            tab,
            "资源、进度与个人记录",
            "先在内存中修改并校验；确认保存时可另开独立槽位，或经二次确认并自动备份后直接覆盖原档。",
        )
        form = tk.Frame(tab, bg=CARD)
        form.pack(fill="x", anchor="n")
        self._field_row(
            form,
            0,
            "玩家名称",
            self.name_var,
            "1–32 个字符；长度改变时会自动重建 UTF-16 字符串段",
            width=28,
        )
        self._field_row(
            form,
            1,
            "金币",
            self.coins_var,
            "0–999,999；游戏 AddCoins 的最高持有量",
            width=18,
        )
        self._field_row(
            form,
            2,
            "当前冒险关卡",
            self.level_var,
            "1–50；第 50 关为最终关，通关后游戏会回到第 1 关并累计通关次数",
            width=12,
            spin=(1, 50),
        )
        self._field_row(
            form,
            3,
            "已通关次数",
            self.finished_var,
            "每完整通关一轮冒险增加 1；只改该值不会补发奖励",
            width=16,
        )
        self._field_row(
            form,
            4,
            "击杀僵尸数",
            self.zombies_var,
            "64 位统计值；范围 0–9,223,372,036,854,775,807",
            width=24,
        )
        self._field_row(
            form,
            5,
            "累计消费金币",
            self.moneyspent_var,
            "商店消费统计，不影响当前金币；0–2,147,483,647",
            width=18,
        )
        tip = tk.Frame(
            tab,
            bg=GOLD_SOFT,
            highlightbackground=GOLD_BORDER,
            highlightthickness=1,
            padx=16,
            pady=8,
        )
        tip.pack(fill="x", pady=(14, 0))
        tk.Label(
            tip,
            text=(
                "提示 · 关卡和通关次数是独立字段；改成通关状态不会补发奖励、自动写入最高分或成就，相关解锁请到“解锁与模式”页单独调整。"
            ),
            bg=GOLD_SOFT,
            fg="#795A15",
            font=FONT_SMALL,
        ).pack(anchor="w")

    def _build_unlocks_tab(self, tab: tk.Frame) -> None:
        self._tab_heading(
            tab,
            "模式入口、解锁计数与图鉴",
            "布尔入口与解锁计数来自游戏实际读取的字段；计数上限按游戏自身的钳制值设置。",
        )
        columns = tk.Frame(tab, bg=CARD)
        columns.pack(fill="x", anchor="n")
        columns.grid_columnconfigure(0, weight=1, uniform="unlock-column")
        columns.grid_columnconfigure(1, weight=1, uniform="unlock-column")

        # Left column: boolean entries and the almanac shortcut.
        left = tk.Frame(columns, bg=CARD)
        left.grid(row=0, column=0, sticky="nsew", padx=(0, 28))
        tk.Label(
            left, text="模式入口", bg=CARD, fg=GREEN_DARK, font=FONT_BODY_BOLD
        ).pack(anchor="w")
        tk.Label(
            left,
            text="下列开关分别对应存档中的独立布尔字段。",
            bg=CARD,
            fg=MUTED,
            font=FONT_SMALL,
        ).pack(anchor="w", pady=(2, 7))
        for var, _field, label in self.boolean_specs[:3]:
            ttk.Checkbutton(
                left, text=label, variable=var, style="Card.TCheckbutton"
            ).pack(anchor="w", pady=1)
        ttk.Checkbutton(
            left,
            text="冒险困难模式（mAdventureModeHard）",
            variable=self.hard_mode_var,
            style="Card.TCheckbutton",
        ).pack(anchor="w", pady=1)

        tk.Frame(left, bg=BORDER, height=1).pack(fill="x", pady=(14, 12))
        tk.Label(
            left, text="植物图鉴", bg=CARD, fg=GREEN_DARK, font=FONT_BODY_BOLD
        ).pack(anchor="w")
        tk.Label(
            left,
            textvariable=self.almanac_var,
            bg=CARD,
            fg=INK,
            font=FONT_BODY_BOLD,
        ).pack(anchor="w", pady=(5, 6))
        _flat_button(
            left,
            "图鉴一键全开（49 / 49）",
            self._fill_almanac,
            bg=GOLD_SOFT,
            fg="#74520D",
            hover="#FBE9B8",
            padx=12,
            pady=5,
            font=FONT_SMALL,
        ).pack(anchor="w")
        tk.Label(
            left,
            text=(
                "只写入 mPlantTypesUsed[49] 这组布尔位；\n"
                "不会改动已购卡槽、花园植物或挑战分数。"
            ),
            bg=CARD,
            fg=MUTED,
            font=FONT_SMALL,
            justify="left",
        ).pack(anchor="w", pady=(8, 0))

        # Right column: numeric counters and their one-click fill buttons.
        right = tk.Frame(columns, bg=CARD)
        right.grid(row=0, column=1, sticky="nsew", padx=(28, 0))
        tk.Label(
            right, text="解锁计数", bg=CARD, fg=GREEN_DARK, font=FONT_BODY_BOLD
        ).pack(anchor="w")
        tk.Label(
            right,
            text="与上面的模式入口互相独立，可按需分别设置。",
            bg=CARD,
            fg=MUTED,
            font=FONT_SMALL,
        ).pack(anchor="w", pady=(2, 7))
        counters = tk.Frame(right, bg=CARD)
        counters.pack(fill="x")
        counters.grid_columnconfigure(2, weight=1)

        def counter_row(row: int, label: str, var: tk.StringVar, high: int, hint: str):
            tk.Label(
                counters, text=label, bg=CARD, fg=INK, font=FONT_BODY_BOLD
            ).grid(row=row, column=0, sticky="w", pady=5, padx=(0, 12))
            ttk.Spinbox(
                counters,
                from_=0,
                to=high,
                increment=1,
                textvariable=var,
                style="Field.TSpinbox",
                width=6,
                font=FONT_BODY,
            ).grid(row=row, column=1, sticky="w", pady=5)
            tk.Label(
                counters, text=hint, bg=CARD, fg=MUTED, font=FONT_SMALL
            ).grid(row=row, column=2, sticky="w", pady=5, padx=(10, 0))

        counter_row(0, "小游戏可解锁上限", self.minigame_limit_var, 20, "0–20")
        counter_row(1, "小游戏已解锁数", self.minigame_unlocked_var, 20, "≤ 上限")
        _flat_button(
            counters,
            "补满 20 / 20",
            self._fill_minigame_counts,
            bg=GREEN_SOFT,
            fg=GREEN_DARK,
            hover="#D3E6D8",
            padx=10,
            pady=4,
            font=FONT_SMALL,
        ).grid(row=0, column=3, rowspan=2, padx=(8, 0), sticky="e")
        counter_row(2, "解谜模式已解锁数", self.vasebreaker_var, 10, "0–10")
        counter_row(3, "我是僵尸已解锁数", self.izombie_var, 10, "0–10")
        _flat_button(
            counters,
            "两项都补满至 10",
            self._fill_puzzle_counts,
            bg=GREEN_SOFT,
            fg=GREEN_DARK,
            hover="#D3E6D8",
            padx=10,
            pady=4,
            font=FONT_SMALL,
        ).grid(row=2, column=3, rowspan=2, padx=(8, 0), sticky="e")

        tk.Frame(right, bg=BORDER, height=1).pack(fill="x", pady=(14, 10))
        tk.Label(
            right,
            text=(
                "其余集合数据会完整解析、校验并逐字节保留：\n"
                "200 条挑战记录 · 80 项已购物品 · 5 组卡槽 · 200 个花园槽位。"
            ),
            bg=CARD,
            fg=MUTED,
            font=FONT_SMALL,
            justify="left",
        ).pack(anchor="w")

    def _build_independent_tab(self, tab: tk.Frame) -> None:
        self._tab_heading(
            tab,
            "优先另开独立存档槽，原档不动",
            "游戏内保存有两种方式：新增独立槽位（推荐，不碰原档）或直接覆盖当前原档（会先自动备份）。",
        )
        info = tk.Frame(
            tab,
            bg=GREEN_SOFT,
            highlightbackground=GREEN_SOFT_BORDER,
            highlightthickness=1,
            padx=16,
            pady=9,
        )
        info.pack(fill="x")
        tk.Label(
            info,
            text="独立存档槽会做什么？",
            bg=GREEN_SOFT,
            fg=GREEN_DARK,
            font=FONT_BODY_BOLD,
        ).pack(anchor="w")
        bullets = (
            "①  先在工具目录的 backups\\时间戳\\ 备份 users.dat 与所有已登记的原档案。",
            "②  新建下一号未占用的 userN.dat，并重写其中的档案 ID、名字和使用序号。",
            "③  备份后把新 ID 登记到 users.dat；活动用户仍是原档案，所有已有 userN.dat 均逐字节不变。",
            "④  进入游戏后，在档案选择界面选择新名字，即可使用修改后的独立存档。",
        )
        for text in bullets:
            tk.Label(
                info,
                text=text,
                bg=GREEN_SOFT,
                fg=GREEN_DARK,
                font=FONT_SMALL,
                justify="left",
            ).pack(anchor="w", pady=(1, 0))

        name_row = tk.Frame(tab, bg=CARD)
        name_row.pack(fill="x", pady=(10, 5))
        tk.Label(
            name_row,
            text="新存档里的玩家名",
            bg=CARD,
            fg=INK,
            font=FONT_BODY_BOLD,
        ).pack(side="left")
        ttk.Entry(
            name_row,
            textvariable=self.new_slot_name_var,
            style="Field.TEntry",
            width=30,
            font=FONT_BODY,
        ).pack(side="left", padx=(18, 0))
        tk.Label(
            name_row,
            text="必须唯一；可中文，最多 32 个字符",
            bg=CARD,
            fg=MUTED,
            font=FONT_SMALL,
        ).pack(side="left", padx=(16, 0))

        action_row = tk.Frame(tab, bg=CARD)
        action_row.pack(fill="x", pady=(2, 5))
        self.create_slot_button = _flat_button(
            action_row,
            "创建独立存档槽并保存",
            self._create_slot,
            bg=GREEN,
            fg="#FFFFFF",
            hover="#27745C",
            padx=22,
            pady=9,
        )
        self.create_slot_button.pack(side="left")
        tk.Label(
            action_row,
            text="检测到 Lawn.exe 正在运行时会阻止写入，避免游戏退出时覆盖索引。",
            bg=CARD,
            fg=MUTED,
            font=FONT_SMALL,
        ).pack(side="left", padx=(16, 0))

        tk.Label(
            tab,
            textvariable=self.live_dir_var,
            bg=CARD,
            fg=MUTED,
            font=FONT_TINY,
        ).pack(anchor="w", pady=(0, 4))
        slots_box = tk.Frame(
            tab,
            bg="#F8F5EC",
            highlightbackground=BORDER,
            highlightthickness=1,
        )
        slots_box.pack(fill="x")
        self.slots_text = tk.Text(
            slots_box,
            height=3,
            bg="#F8F5EC",
            fg=INK,
            font=FONT_SMALL,
            relief="flat",
            bd=0,
            padx=12,
            pady=6,
            wrap="word",
            cursor="arrow",
        )
        self.slots_text.pack(fill="x")
        self.slots_text.configure(state="disabled")

        tk.Label(
            tab,
            text="底部“直接覆盖原档…”仅对游戏目录里已登记的档案开放；只想导出文件请用“导出副本…”。",
            bg=CARD,
            fg=MUTED,
            font=FONT_SMALL,
        ).pack(anchor="w", pady=(7, 0))

    def _build_footer(self) -> None:
        footer = tk.Frame(self, bg="#E8E1CF", height=72)
        footer.grid(row=2, column=0, sticky="ew")
        footer.grid_propagate(False)
        footer.grid_columnconfigure(0, weight=1)
        self.status_label = tk.Label(
            footer,
            textvariable=self.status_var,
            bg="#E8E1CF",
            fg=GREEN_DARK,
            font=FONT_BODY_BOLD,
            anchor="w",
            justify="left",
        )
        self.status_label.grid(row=0, column=0, sticky="w", padx=28, pady=18)
        buttons = tk.Frame(footer, bg="#E8E1CF")
        buttons.grid(row=0, column=1, sticky="e", padx=24, pady=13)
        _flat_button(
            buttons,
            "导出副本…",
            self._export_copy,
            bg="#FBF8EF",
            fg=INK,
            hover="#F0EAD9",
            padx=16,
            pady=9,
        ).pack(side="left", padx=(0, 8))
        _flat_button(
            buttons,
            "直接覆盖原档…",
            self._overwrite_original,
            bg=DANGER_SOFT,
            fg=DANGER,
            hover="#F3D1C8",
            padx=14,
            pady=9,
        ).pack(side="left", padx=(0, 8))
        _flat_button(
            buttons,
            "另开独立存档槽并保存",
            self._create_slot,
            bg=GOLD,
            fg=GREEN_DARK,
            hover="#E6B452",
            padx=20,
            pady=9,
        ).pack(side="left")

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
            self.minigame_limit_var.set(str(parsed.get("mMiniGamesUnlockable")))
            self.minigame_unlocked_var.set(str(parsed.get("mMiniGamesUnlocked")))
            self.vasebreaker_var.set(str(parsed.get("mVasebreakerUnlocked")))
            self.izombie_var.set(str(parsed.get("mIZombieUnlocked")))
            for var, field, _label in self.boolean_specs:
                var.set(bool(parsed.get(field)))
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
            self.almanac_var.set("图鉴未载入")
            return
        found = sum(self.parsed.plant_types_used)
        if self._plant_all_pending is True and found < 49:
            self.almanac_var.set(f"图鉴发现：待写入 49 / 49（原 {found} / 49）")
        elif self._plant_all_pending is False and found:
            self.almanac_var.set("图鉴发现：待写入 0 / 49")
        else:
            self.almanac_var.set(f"图鉴发现：{found} / 49")

    def _refresh_live_info(self) -> None:
        directory = self.userdata_dir
        self.live_dir_var.set(f"游戏存档目录：{directory if directory else '未找到 %APPDATA%'}")
        lines: list[str] = []
        if not directory or not (directory / "users.dat").is_file():
            lines.append("未找到已登记的游戏档案。仍可使用“导出副本”，但无法自动登记为新存档槽。")
        else:
            try:
                rows = list_profile_slots(directory)
                lines.append(f"游戏当前已登记 {len(rows)} 个档案（users.dat）：")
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
            self.status_var.set(f"! 请先修正：{errors[0]}{more}  ·  原档仍未改动")
        elif changes:
            self.status_label.configure(fg="#805A10")
            self.status_var.set(f"● 有 {len(changes)} 项修改尚未写入  ·  原档仍未改动")
        else:
            self.status_label.configure(fg=GREEN_DARK)
            self.status_var.set("● 已通过完整结构校验  ·  当前没有修改")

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
        labels = {"mName": "玩家名称", "mPlantTypesUsed": "图鉴发现"}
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
