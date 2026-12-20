"""Live, in-memory lineup editor for Plant Girls vs. Zombies.

The public binary launches the game once with a small .NET startup hook.  All
changes target that game process only; no game file is patched on disk.  The
startup hook exposes a tiny file-based command channel, consumed on the game's
own main thread.
"""

from __future__ import annotations

import csv
import ctypes
from ctypes import wintypes
import json
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import time
import tkinter as tk
from tkinter import filedialog, messagebox, ttk

from profiles import default_userdata_dir, unique_backup_dir
from ui_kit import (
    ACCENT,
    ACCENT_DARK,
    BORDER,
    CARD,
    DANGER,
    FAINT,
    FONT,
    FONT_BODY,
    FONT_BODY_BOLD,
    FONT_BUTTON_SMALL,
    FONT_PAGE,
    FONT_SECTION,
    FONT_SMALL,
    FONT_TINY,
    INK,
    MUTED,
    SURFACE_SOFT,
    PillButton,
    ToggleCard,
)


class _ProcessBasicInformation(ctypes.Structure):
    _fields_ = [
        ("Reserved1", ctypes.c_void_p),
        ("PebBaseAddress", ctypes.c_void_p),
        ("Reserved2", ctypes.c_void_p * 2),
        ("UniqueProcessId", ctypes.c_void_p),
        ("Reserved3", ctypes.c_void_p),
    ]


def _read_lawn_environment(pid: int) -> dict[str, str]:
    """Read a same-user Lawn process's environment block to find its hook IPC.

    This lets a new editor instance locate a hook launched by an older editor
    from a different folder. Failures (including elevated/protected games)
    are non-fatal and simply return no entries.
    """
    if os.name != "nt":
        return {}
    kernel32 = ctypes.WinDLL("kernel32", use_last_error=True)
    ntdll = ctypes.WinDLL("ntdll")
    kernel32.OpenProcess.argtypes = [wintypes.DWORD, wintypes.BOOL, wintypes.DWORD]
    kernel32.OpenProcess.restype = wintypes.HANDLE
    kernel32.CloseHandle.argtypes = [wintypes.HANDLE]
    kernel32.ReadProcessMemory.argtypes = [
        wintypes.HANDLE, ctypes.c_void_p, ctypes.c_void_p, ctypes.c_size_t, ctypes.POINTER(ctypes.c_size_t)
    ]
    kernel32.ReadProcessMemory.restype = wintypes.BOOL
    ntdll.NtQueryInformationProcess.argtypes = [
        wintypes.HANDLE, ctypes.c_uint, ctypes.c_void_p, ctypes.c_ulong, ctypes.POINTER(ctypes.c_ulong)
    ]
    ntdll.NtQueryInformationProcess.restype = ctypes.c_long
    handle = kernel32.OpenProcess(0x0410, False, pid)  # VM_READ | QUERY_INFORMATION
    if not handle:
        return {}
    try:
        info = _ProcessBasicInformation()
        returned = ctypes.c_ulong()
        if ntdll.NtQueryInformationProcess(handle, 0, ctypes.byref(info), ctypes.sizeof(info), ctypes.byref(returned)) != 0:
            return {}
        peb = int(info.PebBaseAddress or 0)
        if not peb:
            return {}

        def read_pointer(address: int) -> int | None:
            value = ctypes.c_uint64()
            count = ctypes.c_size_t()
            if not kernel32.ReadProcessMemory(handle, ctypes.c_void_p(address), ctypes.byref(value), 8, ctypes.byref(count)):
                return None
            return int(value.value)

        params = read_pointer(peb + 0x20)
        if not params:
            return {}
        environment = read_pointer(params + 0x80)
        if not environment:
            return {}
        raw = bytearray()
        for offset in range(0, 131072, 4096):
            buffer = ctypes.create_string_buffer(4096)
            count = ctypes.c_size_t()
            if not kernel32.ReadProcessMemory(handle, ctypes.c_void_p(environment + offset), buffer, 4096, ctypes.byref(count)):
                break
            raw += buffer.raw[: count.value]
            if b"\x00\x00\x00\x00" in raw and offset >= 4096:
                break
        text = raw.decode("utf-16le", "ignore")
        result: dict[str, str] = {}
        for entry in text.split("\x00"):
            key, sep, value = entry.partition("=")
            if sep and key.isprintable() and value:
                result[key] = value
        return result
    except Exception:
        return {}
    finally:
        kernel32.CloseHandle(handle)


# SeedType order from Plant Girls vs. Zombies HD 1.3.1.
PLANT_NAMES = [
    "豌豆射手", "向日葵", "樱桃炸弹", "坚果墙", "土豆雷", "寒冰射手", "大嘴花", "双发射手",
    "小喷菇", "阳光菇", "大喷菇", "墓碑吞噬者", "魅惑菇", "胆小菇", "寒冰菇", "毁灭菇",
    "睡莲", "窝瓜", "三线射手", "缠绕水草", "火爆辣椒", "地刺", "火炬树桩", "高坚果",
    "海蘑菇", "路灯花", "仙人掌", "三叶草", "裂荚射手", "杨桃", "南瓜壳", "磁力菇",
    "卷心菜投手", "花盆", "玉米投手", "咖啡豆", "大蒜", "叶子保护伞", "金盏花", "西瓜投手",
    "加特林豌豆", "双子向日葵", "忧郁菇", "猫尾草", "冰西瓜", "吸金磁", "地刺王", "玉米加农炮",
    "超级大嘴花", "腌辣椒", "火焰菇", "龙舌兰", "终焰花", "模仿者", "爆炸坚果", "巨型坚果",
    "幼苗", "左向射手", "随机模仿者", "随机模仿僵尸", "催眠猫尾草", "向日葵豌豆", "豌豆坚果",
    "向日葵坚果", "冰坚果",
]

ZOMBIE_NAMES = [
    "普通僵尸", "旗帜僵尸", "路障僵尸", "撑杆僵尸", "铁桶僵尸", "读报僵尸", "铁栅门僵尸",
    "橄榄球僵尸", "舞王僵尸", "伴舞僵尸", "鸭子救生圈僵尸", "潜水僵尸", "冰车僵尸",
    "雪橇车僵尸", "海豚骑士僵尸", "玩偶匣僵尸", "气球僵尸", "矿工僵尸", "跳跳僵尸",
    "雪人僵尸", "蹦极僵尸", "扶梯僵尸", "投石车僵尸", "巨人僵尸", "小鬼僵尸", "僵王博士",
    "豌豆头僵尸", "坚果头僵尸", "辣椒头僵尸", "加特林头僵尸", "窝瓜头僵尸", "高坚果头僵尸",
    "红眼巨人僵尸", "机械巨人", "红眼机械巨人", "武僧僵尸", "橄榄球精英僵尸", "忍者僵尸",
    "符咒僵尸", "直升机僵尸",
]

SEED_IMITATER = 53
SEED_PUMPKIN = 30
MAX_PLANT_COLUMNS = 9
PATTERNS = {"指定单行": "single", "各行均匀": "uniform", "随机行": "random"}


def game_candidates() -> list[Path]:
    result: list[Path] = []
    override = os.environ.get("PGVZ_GAME_EXE")
    if override:
        result.append(Path(override))
    for root in (
        Path(os.environ.get("ProgramFiles", r"C:\Program Files")),
        Path(os.environ.get("ProgramFiles(x86)", r"C:\Program Files (x86)")),
    ):
        result.append(root / "ZBC" / "PlantGirlsVsZombies" / "Lawn.exe")
    return result


class LiveMemoryController:
    """Owns the per-launch IPC directory and the game subprocess."""

    def __init__(self, resource_dir: Path, app_dir: Path) -> None:
        self.resource_dir = Path(resource_dir)
        self.app_dir = Path(app_dir)
        self.hook_dir = self.resource_dir / "hook"
        self.ipc_dir = Path(tempfile.gettempdir()) / f"pgvz-editor-live-{os.getpid()}"
        self.settings_path = self.app_dir / "live_editor.json"
        self.process: subprocess.Popen | None = None
        self.attached_pid: int | None = None
        self._pids_cache: set[int] = set()
        self._pids_checked_at = 0.0
        self.seq = 0
        self.game_exe = self._load_game_path()

    def _load_game_path(self) -> Path:
        candidates = game_candidates()
        try:
            saved = json.loads(self.settings_path.read_text(encoding="utf-8")).get("game_exe")
            if saved:
                candidates.insert(0, Path(saved))
        except (OSError, ValueError, AttributeError):
            pass
        for path in candidates:
            if path.is_file():
                return path
        return candidates[0] if candidates else Path("C:/Program Files/ZBC/PlantGirlsVsZombies/Lawn.exe")

    def choose_game(self, path: Path) -> None:
        self.game_exe = Path(path)
        try:
            self.settings_path.write_text(
                json.dumps({"game_exe": str(self.game_exe)}, ensure_ascii=False, indent=2), encoding="utf-8"
            )
        except OSError:
            pass

    def is_hook_available(self) -> bool:
        return all(
            (self.hook_dir / name).is_file()
            for name in ("PgvzHook.dll", "MonoMod.RuntimeDetour.dll", "MonoMod.Utils.dll", "Mono.Cecil.dll")
        )

    def running_game_pids(self, *, force: bool = False) -> set[int]:
        """Return PIDs of running Lawn game processes (cached for 0.7 s)."""
        now = time.monotonic()
        if not force and now - self._pids_checked_at < 0.7:
            return set(self._pids_cache)
        try:
            out = subprocess.run(
                ["tasklist", "/FO", "CSV", "/NH"],
                capture_output=True,
                timeout=3,
                creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0),
            ).stdout.decode("mbcs", errors="ignore")
            pids: set[int] = set()
            for row in csv.reader(out.splitlines()):
                if len(row) >= 2 and row[0].strip().lower() in ("lawn.exe", "lawn.console.exe"):
                    try:
                        pids.add(int(row[1]))
                    except ValueError:
                        pass
            self._pids_cache = pids
        except Exception:
            self._pids_cache = set()
        self._pids_checked_at = now
        return set(self._pids_cache)

    def game_running(self) -> bool:
        return bool(self.running_game_pids())

    def _session_directories(self) -> list[Path]:
        roots: list[Path] = []
        for root in (
            Path(tempfile.gettempdir()),
            self.app_dir,
            self.app_dir.parent,
            self.resource_dir,
            self.resource_dir.parent,
            Path.cwd(),
        ):
            try:
                resolved = root.resolve()
            except OSError:
                continue
            if resolved not in roots and resolved.is_dir():
                roots.append(resolved)
        found: list[Path] = []
        seen: set[Path] = set()
        for root in roots:
            try:
                candidates = list(root.glob("pgvz-editor-live-*"))
            except OSError:
                continue
            for candidate in candidates:
                try:
                    resolved = candidate.resolve()
                except OSError:
                    continue
                if resolved not in seen and candidate.is_dir():
                    seen.add(resolved)
                    found.append(candidate)
        return found

    @staticmethod
    def _session_pid(directory: Path, state: dict[str, object]) -> int | None:
        try:
            pid = int(str(state.get("pid", "")).strip())
            if pid > 0:
                return pid
        except ValueError:
            pass
        # Sessions created by v0.0.2 did not include pid in state.txt; their
        # hook.log still recorded the game PID at startup.
        try:
            text = (directory / "hook.log").read_text(encoding="utf-8", errors="replace")
            marker = "hook Initialize, pid="
            at = text.rfind(marker)
            if at >= 0:
                tail = text[at + len(marker):].splitlines()[0].strip()
                return int(tail)
        except (OSError, ValueError, IndexError):
            pass
        return None

    def discover_session(self, pids: set[int] | None = None) -> tuple[Path, int] | None:
        """Find a live memory-hook session for an already running game."""
        running = self.running_game_pids() if pids is None else pids
        if not running:
            return None
        now = time.time()
        directories = self._session_directories()
        for pid in running:
            env_dir = _read_lawn_environment(pid).get("PGVZ_EDITOR_IPC_DIR")
            if env_dir:
                candidate = Path(env_dir)
                if candidate.is_dir() and candidate not in directories:
                    directories.append(candidate)
        for directory in directories:
            state_path = directory / "state.txt"
            try:
                # A live hook refreshes state.txt every ~70 ms.
                if now - state_path.stat().st_mtime > 2.5:
                    continue
                raw = state_path.read_text(encoding="utf-8", errors="replace")
            except OSError:
                continue
            state: dict[str, object] = {}
            for line in raw.splitlines():
                key, sep, value = line.partition("=")
                if sep:
                    state[key] = value
            if state.get("ready") != "1":
                continue
            pid = self._session_pid(directory, state)
            if pid is not None and pid in running:
                return directory, pid
        return None

    def attach_session(self, directory: Path, pid: int) -> None:
        self.ipc_dir = directory
        self.attached_pid = pid
        try:
            self.seq = max(self.seq, int(str(self.read_state().get("seq", "0"))))
        except ValueError:
            pass

    def live_process_alive(self) -> bool:
        if self.process is not None and self.process.poll() is None:
            return True
        return self.attached_pid is not None and self.attached_pid in self.running_game_pids()

    def launch(self) -> tuple[bool, str]:
        if not self.is_hook_available():
            return False, "缺少内存组件文件，请重新解压完整发布包。"
        if not self.game_exe.is_file():
            return False, "没有找到游戏 Lawn.exe，请先选择正确的游戏程序。"
        pids = self.running_game_pids(force=True)
        discovered = self.discover_session(pids)
        if discovered is not None:
            self.attach_session(*discovered)
            return True, "检测到已运行且带内存钩子的游戏，已自动连接。"
        if pids:
            return False, "检测到游戏已经在运行。请先从游戏里正常退出，再用本页按钮启动；直接打开的旧实例无法注入。"
        try:
            self.ipc_dir.mkdir(parents=True, exist_ok=True)
            for name in ("command.txt", "state.txt", "hook.log", "init-error.log"):
                try:
                    (self.ipc_dir / name).unlink()
                except FileNotFoundError:
                    pass
            env = os.environ.copy()
            env["DOTNET_STARTUP_HOOKS"] = str(self.hook_dir / "PgvzHook.dll")
            env["PGVZ_EDITOR_IPC_DIR"] = str(self.ipc_dir)
            self.process = subprocess.Popen(
                [str(self.game_exe)],
                cwd=str(self.game_exe.parent),
                env=env,
            )
            self.attached_pid = None
            self._pids_checked_at = 0.0
            return True, "正在启动游戏…检测到钩子就绪后会自动连接；进入任意关卡后内存选项自动生效。"
        except OSError as exc:
            return False, f"启动游戏失败：{exc}"

    def send(self, settings: dict[str, bool], action: str = "", **extra) -> None:
        try:
            self.ipc_dir.mkdir(parents=True, exist_ok=True)
            self.seq += 1
            lines = [f"seq={self.seq}"]
            lines += [f"{key}={1 if value else 0}" for key, value in settings.items()]
            if action:
                lines.append(f"action={action}")
            lines += [f"{key}={value}" for key, value in extra.items()]
            temp = self.ipc_dir / f"command-{os.getpid()}.tmp"
            temp.write_text("\n".join(lines) + "\n", encoding="ascii")
            os.replace(temp, self.ipc_dir / "command.txt")
        except OSError:
            pass

    def read_state(self) -> dict[str, object]:
        state: dict[str, object] = {"protocol": "1", "ready": "0", "board": "0", "seq": "0"}
        try:
            text = (self.ipc_dir / "state.txt").read_text(encoding="utf-8", errors="replace")
            for line in text.splitlines():
                key, sep, value = line.partition("=")
                if sep:
                    state[key] = value
        except OSError:
            pass
        return state

    def backup_player_saves(self) -> tuple[Path, int]:
        """Snapshot all player profiles before the game writes its card group."""
        directory = default_userdata_dir()
        if directory is None or not Path(directory).is_dir():
            raise OSError("找不到游戏玩家存档目录")
        directory = Path(directory)
        destination = unique_backup_dir(self.app_dir / "backups")
        count = 0
        for source in directory.iterdir():
            if not source.is_file():
                continue
            name = source.name.lower()
            player_file = name == "users.dat" or (
                name.startswith("user") and name.endswith(".dat") and name[4:-4].isdigit()
            )
            if player_file:
                shutil.copy2(source, destination / source.name)
                count += 1
        if count == 0:
            raise OSError("没有找到可备份的玩家存档文件")
        return destination, count

    def shutdown(self) -> None:
        if self.live_process_alive():
            self.send({"purple": False, "infinite_sun": False, "auto_ladder": False, "auto_row": False})


class LiveMemoryPanel(tk.Frame):
    """The 阵容与内存 page."""

    def __init__(self, parent: tk.Misc, resource_dir: Path, app_dir: Path) -> None:
        super().__init__(parent, bg=CARD, padx=28, pady=18)
        self.controller = LiveMemoryController(resource_dir, app_dir)
        self._closed = False
        self.v_purple = tk.BooleanVar()
        self.v_sun = tk.BooleanVar()
        self.v_ladder = tk.BooleanVar()
        self.v_row = tk.BooleanVar()
        self.v_pattern = tk.StringVar(value="指定单行")
        self.v_zrow = tk.IntVar(value=1)
        self.v_zcount = tk.IntVar(value=6)
        self.v_plant_row = tk.IntVar(value=1)
        self.v_plant_col = tk.IntVar(value=1)
        self.v_pattern.trace_add("write", lambda *_: self._update_row_state())
        self.v_zrow.trace_add("write", lambda *_: self._update_row_state())
        self._slot_boxes: list[ttk.Combobox] = []
        self._slot_labels: list[tk.Label] = []
        self._last_packet_text: str | None = None
        self._build()
        self.after(80, self._poll)

    def _build(self) -> None:
        tk.Label(
            self, text="阵容与内存", bg=CARD, fg=INK, font=FONT_PAGE,
            anchor="w",
        ).pack(anchor="w")
        tk.Label(
            self,
            text="连接游戏后可实时修改当前关卡；不会直接改写磁盘上的存档。",
            bg=CARD, fg=MUTED, font=FONT_SMALL, anchor="w",
        ).pack(anchor="w", pady=(3, 8))

        # --- Connection bar -------------------------------------------------
        connect = tk.Frame(
            self, bg=SURFACE_SOFT, highlightbackground=BORDER,
            highlightthickness=1, padx=12, pady=8,
        )
        connect.pack(fill="x")
        self.game_var = tk.StringVar(value=str(self.controller.game_exe))
        self.game_entry = ttk.Entry(
            connect, textvariable=self.game_var, style="Clean.TEntry",
            font=FONT_SMALL,
        )
        self.game_entry.pack(side="left", fill="x", expand=True)
        PillButton(
            connect, "选择游戏", self._choose_game, variant="secondary",
            height=32, padx=14, font=FONT_BUTTON_SMALL,
        ).pack(side="left", padx=(8, 0))
        PillButton(
            connect, "启动游戏并启用", self._launch, variant="primary",
            height=32, padx=16, font=FONT_BUTTON_SMALL,
        ).pack(side="left", padx=(8, 0))
        self.connect_label = tk.Label(
            connect, text="未连接", bg=SURFACE_SOFT, fg=DANGER,
            font=FONT_BUTTON_SMALL,
        )
        self.connect_label.pack(side="left", padx=(12, 2))

        # --- Feature switches ----------------------------------------------
        toggles = tk.Frame(self, bg=CARD)
        toggles.pack(fill="x", pady=(10, 0))
        for col in range(2):
            toggles.grid_columnconfigure(col, weight=1, uniform="live-toggle")
        features = (
            (self.v_purple, "紫卡免前置", "升级卡同样生效，并免除阳光消耗与冷却"),
            (self.v_sun, "无限阳光", "阳光数量持续锁定为 9990"),
            (self.v_ladder, "南瓜壳自动加梯", "陆路行上新出现的南瓜壳自动带上梯子"),
            (self.v_row, "整行复制模式", "手动种下 1 株后，自动补齐同一行"),
        )
        for idx, (variable, title, caption) in enumerate(features):
            card = ToggleCard(
                toggles, title=title, caption=caption, variable=variable,
                command=self._send_settings,
            )
            card.grid(
                row=idx // 2, column=idx % 2, sticky="ew",
                padx=(0, 5) if idx % 2 == 0 else (5, 0),
                pady=(0, 6) if idx < 2 else (0, 0),
            )

        # --- Lineup ---------------------------------------------------------
        lineup = tk.Frame(self, bg=CARD)
        lineup.pack(fill="x", pady=(10, 0))
        header = tk.Frame(lineup, bg=CARD)
        header.pack(fill="x")
        tk.Label(
            header, text="卡槽阵容", bg=CARD, fg=INK, font=FONT_SECTION
        ).pack(side="left")
        tk.Label(
            header, text="选择即修改当前对局", bg=CARD, fg=MUTED,
            font=FONT_SMALL,
        ).pack(side="left", padx=(10, 0), pady=(2, 0))
        PillButton(
            header, "保存当前阵容到游戏存档", self._save_lineup,
            variant="soft", height=34, padx=14, font=FONT_BUTTON_SMALL,
        ).pack(side="right")
        target = tk.Frame(header, bg=CARD)
        target.pack(side="right", padx=(0, 12))
        tk.Label(
            target, text="模仿者目标", bg=CARD, fg=MUTED, font=FONT_SMALL
        ).pack(side="left")
        self.v_target = tk.StringVar(value=PLANT_NAMES[0])
        ttk.Combobox(
            target, textvariable=self.v_target, values=PLANT_NAMES,
            state="readonly", width=12, style="Clean.TCombobox",
            font=FONT_SMALL,
        ).pack(side="left", padx=(6, 0))

        grid = tk.Frame(lineup, bg=CARD)
        grid.pack(fill="x", pady=(8, 0))
        for col in range(5):
            grid.grid_columnconfigure(col, weight=1, uniform="slot")
        for i in range(10):
            row, col = divmod(i, 5)
            card = tk.Frame(
                grid, bg=SURFACE_SOFT, highlightbackground=BORDER,
                highlightthickness=1, padx=10, pady=5,
            )
            card.grid(
                row=row, column=col, sticky="nsew",
                padx=(0 if col == 0 else 4, 0 if col == 4 else 4),
                pady=(0, 4),
            )
            label = tk.Label(
                card, text=f"卡槽 {i + 1}", bg=SURFACE_SOFT, fg=MUTED,
                font=FONT_TINY, anchor="w",
            )
            label.pack(anchor="w")
            box = ttk.Combobox(
                card, values=PLANT_NAMES, state="disabled", width=10,
                style="Clean.TCombobox", font=FONT_SMALL,
            )
            box.pack(fill="x", pady=(2, 0))
            box.bind(
                "<<ComboboxSelected>>",
                lambda _event, index=i: self._slot_changed(index),
            )
            self._slot_labels.append(label)
            self._slot_boxes.append(box)

        # --- Quick tools ----------------------------------------------------
        tools = tk.Frame(
            self, bg=SURFACE_SOFT, highlightbackground=BORDER,
            highlightthickness=1, padx=16, pady=7,
        )
        tools.pack(fill="x", pady=(2, 0))

        plant_row = tk.Frame(tools, bg=SURFACE_SOFT)
        plant_row.pack(fill="x")
        tk.Label(
            plant_row, text="批量种植", bg=SURFACE_SOFT, fg=INK,
            font=FONT_BODY_BOLD,
        ).pack(side="left")
        self.v_plant = tk.StringVar(value=PLANT_NAMES[0])
        ttk.Combobox(
            plant_row, textvariable=self.v_plant, values=PLANT_NAMES,
            state="readonly", width=11, style="Clean.TCombobox",
            font=FONT_SMALL,
        ).pack(side="left", padx=(10, 8))
        tk.Label(
            plant_row, text="第", bg=SURFACE_SOFT, fg=MUTED, font=FONT_SMALL
        ).pack(side="left")
        ttk.Spinbox(
            plant_row, from_=1, to=6, width=3, textvariable=self.v_plant_row,
            style="Clean.TSpinbox", font=FONT_SMALL,
        ).pack(side="left", padx=4)
        tk.Label(
            plant_row, text="行", bg=SURFACE_SOFT, fg=MUTED, font=FONT_SMALL
        ).pack(side="left")
        PillButton(
            plant_row, "种满整行", self._plant_row, variant="secondary",
            height=32, padx=14, font=FONT_BUTTON_SMALL,
        ).pack(side="left", padx=(8, 0))
        tk.Frame(plant_row, bg=BORDER, width=1, height=22).pack(
            side="left", padx=(12, 12)
        )
        tk.Label(
            plant_row, text="第", bg=SURFACE_SOFT, fg=MUTED, font=FONT_SMALL
        ).pack(side="left")
        ttk.Spinbox(
            plant_row, from_=1, to=MAX_PLANT_COLUMNS, width=3,
            textvariable=self.v_plant_col, style="Clean.TSpinbox",
            font=FONT_SMALL,
        ).pack(side="left", padx=4)
        tk.Label(
            plant_row, text="列", bg=SURFACE_SOFT, fg=MUTED, font=FONT_SMALL
        ).pack(side="left")
        PillButton(
            plant_row, "种满整列", self._plant_column, variant="secondary",
            height=32, padx=14, font=FONT_BUTTON_SMALL,
        ).pack(side="left", padx=(8, 0))

        spawn_row = tk.Frame(tools, bg=SURFACE_SOFT)
        spawn_row.pack(fill="x", pady=(6, 0))
        tk.Label(
            spawn_row, text="自定义出怪", bg=SURFACE_SOFT, fg=INK,
            font=FONT_BODY_BOLD,
        ).pack(side="left")
        self.v_zombie = tk.StringVar(value=ZOMBIE_NAMES[0])
        ttk.Combobox(
            spawn_row, textvariable=self.v_zombie, values=ZOMBIE_NAMES,
            state="readonly", width=11, style="Clean.TCombobox",
            font=FONT_SMALL,
        ).pack(side="left", padx=(10, 8))
        tk.Label(
            spawn_row, text="分布", bg=SURFACE_SOFT, fg=MUTED, font=FONT_SMALL
        ).pack(side="left")
        ttk.Combobox(
            spawn_row, textvariable=self.v_pattern, values=list(PATTERNS),
            state="readonly", width=8, style="Clean.TCombobox",
            font=FONT_SMALL,
        ).pack(side="left", padx=(4, 8))
        tk.Label(
            spawn_row, text="行", bg=SURFACE_SOFT, fg=MUTED, font=FONT_SMALL
        ).pack(side="left")
        self.zrow_box = ttk.Spinbox(
            spawn_row, from_=1, to=6, width=3, textvariable=self.v_zrow,
            style="Clean.TSpinbox", font=FONT_SMALL,
        )
        self.zrow_box.pack(side="left", padx=(4, 8))
        tk.Label(
            spawn_row, text="数量", bg=SURFACE_SOFT, fg=MUTED, font=FONT_SMALL
        ).pack(side="left")
        ttk.Spinbox(
            spawn_row, from_=1, to=50, width=3, textvariable=self.v_zcount,
            style="Clean.TSpinbox", font=FONT_SMALL,
        ).pack(side="left", padx=(4, 10))
        PillButton(
            spawn_row, "生成僵尸", self._spawn, variant="secondary",
            height=32, padx=14, font=FONT_BUTTON_SMALL,
        ).pack(side="left")
        PillButton(
            spawn_row, "清除僵尸", self._clear_zombies, variant="danger-quiet",
            height=32, padx=12, font=FONT_BUTTON_SMALL,
        ).pack(side="left", padx=(4, 0))

        self.status_var = tk.StringVar(
            value="尚未连接游戏。点击“启动游戏并启用”，进入关卡后即可修改。"
        )
        self.status_label = tk.Label(
            self, textvariable=self.status_var, bg="#EDF5F0", fg=ACCENT_DARK,
            anchor="w", justify="left", font=FONT_SMALL, padx=12, pady=5,
            wraplength=780,
        )
        self.status_label.pack(fill="x", pady=(8, 0))
        self._update_row_state()

    def _choose_game(self) -> None:
        path = filedialog.askopenfilename(
            parent=self, title="选择植物娘大战僵尸的 Lawn.exe", filetypes=[("游戏程序", "Lawn.exe"), ("可执行文件", "*.exe")]
        )
        if path:
            self.controller.choose_game(Path(path))
            self.game_var.set(path)

    def _launch(self) -> None:
        ok, message = self.controller.launch()
        self.status_var.set(message)
        if not ok:
            messagebox.showwarning("无法启动内存修改", message, parent=self)

    def _settings(self) -> dict[str, bool]:
        return {
            "purple": bool(self.v_purple.get()),
            "infinite_sun": bool(self.v_sun.get()),
            "auto_ladder": bool(self.v_ladder.get()),
            "auto_row": bool(self.v_row.get()),
        }

    def _send_settings(self) -> None:
        self.controller.send(self._settings())

    def _target_seed(self) -> int:
        try:
            return PLANT_NAMES.index(self.v_target.get())
        except ValueError:
            return 0

    def _slot_changed(self, index: int) -> None:
        box = self._slot_boxes[index]
        try:
            seed = PLANT_NAMES.index(box.get())
        except ValueError:
            return
        imitate = self._target_seed() if seed == SEED_IMITATER else -1
        self.controller.send(self._settings(), "set_slot", slot=index, seed=seed, imitater=imitate)

    def _plant_row(self) -> None:
        try:
            row = max(1, min(6, int(self.v_plant_row.get()))) - 1
            seed = PLANT_NAMES.index(self.v_plant.get())
        except (ValueError, tk.TclError):
            return
        imitate = self._target_seed() if seed == SEED_IMITATER else -1
        self.controller.send(self._settings(), "plant_row", row=row, seed=seed, imitater=imitate)

    def _plant_column(self) -> None:
        try:
            column = max(1, min(MAX_PLANT_COLUMNS, int(self.v_plant_col.get()))) - 1
            seed = PLANT_NAMES.index(self.v_plant.get())
        except (ValueError, tk.TclError):
            return
        imitate = self._target_seed() if seed == SEED_IMITATER else -1
        self.controller.send(self._settings(), "plant_column", column=column, seed=seed, imitater=imitate)

    def _spawn(self) -> None:
        try:
            zombie = ZOMBIE_NAMES.index(self.v_zombie.get())
            row = max(1, min(6, int(self.v_zrow.get()))) - 1
            count = max(1, min(50, int(self.v_zcount.get())))
        except (ValueError, tk.TclError):
            return
        self.controller.send(
            self._settings(), "spawn", zombie_type=zombie, count=count,
            pattern=PATTERNS[self.v_pattern.get()], row=row,
        )

    def _clear_zombies(self) -> None:
        self.controller.send(self._settings(), "clear_zombies")

    def _save_lineup(self) -> None:
        try:
            backup, count = self.controller.backup_player_saves()
        except OSError as exc:
            messagebox.showerror("保存阵容前备份失败", f"未写入游戏存档：{exc}", parent=self)
            return
        self._last_backup = backup
        self.status_var.set(f"已备份 {count} 个玩家文件（备份目录 {backup.name}），正在让游戏保存当前阵容…")
        self.controller.send(self._settings(), "save_lineup")

    def _update_row_state(self) -> None:
        try:
            self.zrow_box.configure(state="normal" if self.v_pattern.get() == "指定单行" else "disabled")
        except (AttributeError, tk.TclError):
            pass

    def _poll(self) -> None:
        if self._closed:
            return
        try:
            game_pids = self.controller.running_game_pids()
            if self.controller.attached_pid is not None and self.controller.attached_pid not in game_pids:
                self.controller.attached_pid = None
            if self.controller.attached_pid is None and game_pids:
                discovered = self.controller.discover_session(game_pids)
                if discovered is not None:
                    self.controller.attach_session(*discovered)
            state = self.controller.read_state()
            launched_alive = self.controller.process is not None and self.controller.process.poll() is None
            process_alive = self.controller.live_process_alive()
            connected = state.get("ready") == "1" and process_alive
            self.connect_label.configure(
                text="已连接 · 关卡内" if connected and state.get("board") == "1" else ("已连接 · 主菜单" if connected else "未连接"),
                fg=ACCENT if connected else DANGER,
            )
            error = str(state.get("error", "") or "")
            message = str(state.get("message", "") or "")
            if connected and error:
                self.status_var.set("⚠ " + error)
            elif connected and message and message != "hook loaded":
                self.status_var.set(message)
            elif connected and state.get("board") != "1":
                self.status_var.set("内存组件已就绪，进入任意关卡后即可使用。")
            elif connected:
                self.status_var.set("已自动连接内存组件，可以开始修改阵容。")
            elif launched_alive:
                self.status_var.set("游戏正在启动，等待内存钩子就绪后自动连接…")
            elif game_pids:
                self.status_var.set("检测到游戏正在运行，但未加载内存钩子。请正常退出游戏，再点击“启动游戏并启用”。")
            else:
                self.status_var.set("未检测到游戏运行。点击“启动游戏并启用”；带钩子的游戏启动后会自动连接。")
            self._sync_packets(str(state.get("packets", "") or ""))
        except Exception:
            pass
        try:
            self.after(240, self._poll)
        except tk.TclError:
            pass

    def _sync_packets(self, text: str) -> None:
        if text == self._last_packet_text:
            return
        entries: dict[int, tuple[int, int]] = {}
        for piece in text.split(","):
            parts = piece.split(":")
            if len(parts) == 3:
                try:
                    entries[int(parts[0])] = (int(parts[1]), int(parts[2]))
                except ValueError:
                    pass
        focused = self.focus_get()
        for i, box in enumerate(self._slot_boxes):
            if box is focused:
                continue
            if i in entries:
                seed, imitate = entries[i]
                if 0 <= seed < len(PLANT_NAMES):
                    box.configure(state="readonly")
                    box.set(PLANT_NAMES[seed])
                else:
                    box.configure(state="disabled")
                    box.set(f"未知卡牌 #{seed}")
            else:
                box.configure(state="disabled")
                box.set("未进入关卡")
            self._slot_labels[i].configure(fg=INK if i in entries else MUTED)
        self._last_packet_text = text

    def shutdown(self) -> None:
        self._closed = True
        self.controller.shutdown()
