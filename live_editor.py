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
    """The 阵容与内存 notebook page."""

    CARD = "#FFFDF7"
    INK = "#1F2E28"
    MUTED = "#6A786F"
    GREEN = "#1D5A47"
    GREEN_DARK = "#143F33"
    BORDER = "#DAD4C2"
    SOFT = "#E5F0E8"
    GOLD_SOFT = "#FFF5D9"
    DANGER = "#AC4236"

    def __init__(self, parent: tk.Misc, resource_dir: Path, app_dir: Path) -> None:
        super().__init__(parent, bg=self.CARD, padx=22, pady=16)
        self.controller = LiveMemoryController(resource_dir, app_dir)
        self._closed = False
        self.v_purple = tk.BooleanVar()
        self.v_sun = tk.BooleanVar()
        self.v_ladder = tk.BooleanVar()
        self.v_row = tk.BooleanVar()
        self.v_pattern = tk.StringVar(value="指定单行")
        self.v_zrow = tk.IntVar(value=1)
        self.v_zcount = tk.IntVar(value=6)
        self.v_pattern.trace_add("write", lambda *_: self._update_row_state())
        self.v_zrow.trace_add("write", lambda *_: self._update_row_state())
        self._slot_boxes: list[ttk.Combobox] = []
        self._slot_labels: list[tk.Label] = []
        self._last_packet_text = ""
        self._build()
        self.after(80, self._poll)

    def _label(self, parent: tk.Misc, text: str, *, fg: str | None = None, bold: bool = False, size: int = 10) -> tk.Label:
        return tk.Label(
            parent, text=text, bg=self.CARD, fg=fg or self.INK,
            font=("Microsoft YaHei UI", size, "bold" if bold else "normal"), anchor="w",
        )

    def _build(self) -> None:
        self._label(self, "阵容与内存修改", bold=True, size=15).pack(anchor="w")
        self._label(
            self, "作用于实时游戏进程；只在本次启动内生效，不修改游戏文件，也不会改动磁盘上的存档。",
            fg=self.MUTED, size=9,
        ).pack(anchor="w", pady=(2, 7))

        connect = tk.Frame(self, bg=self.SOFT, padx=10, pady=7)
        connect.pack(fill="x")
        self.game_var = tk.StringVar(value=str(self.controller.game_exe))
        tk.Entry(connect, textvariable=self.game_var, font=("Microsoft YaHei UI", 9), relief="flat",
                 bg="#FFFEFA", fg=self.INK).pack(side="left", fill="x", expand=True, ipady=4)
        ttk.Button(connect, text="选择游戏…", command=self._choose_game).pack(side="left", padx=(6, 0))
        ttk.Button(connect, text="启动游戏并启用", command=self._launch).pack(side="left", padx=(6, 0))
        self.connect_label = self._label(connect, "未连接", fg=self.DANGER, bold=True, size=9)
        self.connect_label.configure(bg=self.SOFT)
        self.connect_label.pack(side="left", padx=(10, 4))

        toggles = tk.Frame(self, bg=self.CARD)
        toggles.pack(fill="x", pady=(5, 0))
        for col in range(2):
            toggles.grid_columnconfigure(col, weight=1)
        for idx, (variable, text) in enumerate(
            (
                (self.v_purple, "紫卡无需前置植物（含升级卡免前置；同时免阳光/冷却，便于种植）"),
                (self.v_sun, "无限阳光（锁定为 9990）"),
                (self.v_ladder, "南瓜壳自动带梯子（陆路行）"),
                (self.v_row, "整行复制模式（手动种 1 株后自动补齐本行）"),
            )
        ):
            cb = ttk.Checkbutton(toggles, text=text, variable=variable, command=self._send_settings,
                                 style="Card.TCheckbutton")
            cb.grid(row=idx // 2, column=idx % 2, sticky="w", padx=(0, 12), pady=0)

        lineup = tk.Frame(self, bg=self.CARD)
        lineup.pack(fill="x", pady=(4, 0))
        header = tk.Frame(lineup, bg=self.CARD)
        header.pack(fill="x")
        self._label(header, "当前关卡卡槽（选择即改）", bold=True).pack(side="left")
        self._label(header, "  模仿者目标：", fg=self.MUTED, size=9).pack(side="left")
        self.v_target = tk.StringVar(value=PLANT_NAMES[0])
        ttk.Combobox(header, textvariable=self.v_target, values=PLANT_NAMES, state="readonly",
                     width=13, font=("Microsoft YaHei UI", 9)).pack(side="left")
        self._label(header, "  （选“模仿者”时生效）", fg=self.MUTED, size=8).pack(side="left")
        ttk.Button(header, text="保存当前阵容到游戏存档", command=self._save_lineup).pack(side="right")
        grid = tk.Frame(lineup, bg=self.CARD)
        grid.pack(fill="x", pady=(3, 0))
        for i in range(10):
            colpair = i // 5
            row = i % 5
            label = self._label(grid, f"卡槽 {i + 1}", fg=self.MUTED, size=9)
            label.grid(row=row, column=colpair * 2, sticky="w", padx=(0, 3), pady=1)
            box = ttk.Combobox(grid, values=PLANT_NAMES, state="disabled", width=19,
                               font=("Microsoft YaHei UI", 9))
            box.grid(row=row, column=colpair * 2 + 1, sticky="w", padx=(0, 24), pady=1)
            box.bind("<<ComboboxSelected>>", lambda _event, index=i: self._slot_changed(index))
            self._slot_labels.append(label)
            self._slot_boxes.append(box)
        for col in (1, 3):
            grid.grid_columnconfigure(col, weight=1)

        rowbar = tk.Frame(self, bg=self.GOLD_SOFT, padx=10, pady=6)
        rowbar.pack(fill="x", pady=(4, 0))
        self._label(rowbar, "整行种植", bold=True).configure(bg=self.GOLD_SOFT)
        rowbar.winfo_children()[0].configure(bg=self.GOLD_SOFT)
        self.v_plant = tk.StringVar(value=PLANT_NAMES[0])
        ttk.Combobox(rowbar, textvariable=self.v_plant, values=PLANT_NAMES, state="readonly", width=16,
                     font=("Microsoft YaHei UI", 9)).pack(side="left", padx=(5, 8))
        tk.Label(rowbar, text="行", bg=self.GOLD_SOFT, fg=self.INK, font=("Microsoft YaHei UI", 9)).pack(side="left")
        ttk.Spinbox(rowbar, from_=1, to=6, width=3, textvariable=self.v_plant_row if hasattr(self, "v_plant_row") else self._make_plant_row_var()).pack(side="left", padx=(2, 8))
        ttk.Button(rowbar, text="立即种满这一行", command=self._plant_row).pack(side="left")
        self._label(rowbar, "（只种可种位置）", fg=self.MUTED, size=8).configure(bg=self.GOLD_SOFT)
        rowbar.winfo_children()[-1].configure(bg=self.GOLD_SOFT)

        spawn = tk.Frame(self, bg=self.CARD)
        spawn.pack(fill="x", pady=(4, 0))
        self._label(spawn, "自定义出怪", bold=True).pack(anchor="w")
        bar = tk.Frame(spawn, bg=self.CARD)
        bar.pack(fill="x", pady=(2, 0))
        self.v_zombie = tk.StringVar(value=ZOMBIE_NAMES[0])
        ttk.Combobox(bar, textvariable=self.v_zombie, values=ZOMBIE_NAMES, state="readonly", width=16,
                     font=("Microsoft YaHei UI", 9)).pack(side="left")
        self._label(bar, "  分布", fg=self.MUTED, size=9).pack(side="left")
        ttk.Combobox(bar, textvariable=self.v_pattern, values=list(PATTERNS), state="readonly", width=9,
                     font=("Microsoft YaHei UI", 9)).pack(side="left", padx=(3, 0))
        self._label(bar, "  行", fg=self.MUTED, size=9).pack(side="left")
        self.zrow_box = ttk.Spinbox(bar, from_=1, to=6, width=3, textvariable=self.v_zrow)
        self.zrow_box.pack(side="left", padx=(2, 0))
        self._label(bar, "  数量", fg=self.MUTED, size=9).pack(side="left")
        ttk.Spinbox(bar, from_=1, to=50, width=3, textvariable=self.v_zcount).pack(side="left", padx=(2, 0))
        ttk.Button(bar, text="生成僵尸", command=self._spawn).pack(side="left", padx=(8, 0))
        ttk.Button(bar, text="清除场上僵尸", command=self._clear_zombies).pack(side="left", padx=(5, 0))

        self.status_var = tk.StringVar(value="等待启动：点击“启动游戏并启用”，进入任意关卡后使用。")
        tk.Label(self, textvariable=self.status_var, bg=self.SOFT, fg=self.GREEN_DARK, anchor="w",
                 justify="left", font=("Microsoft YaHei UI", 9), padx=8, pady=5).pack(fill="x", pady=(6, 0))
        self._update_row_state()

    def _make_plant_row_var(self) -> tk.IntVar:
        self.v_plant_row = tk.IntVar(value=1)
        return self.v_plant_row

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
                fg=self.GREEN if connected else self.DANGER,
            )
            error = str(state.get("error", "") or "")
            message = str(state.get("message", "") or "")
            if connected and error:
                self.status_var.set("⚠ " + error)
            elif connected and message and message != "hook loaded":
                self.status_var.set(message)
            elif connected and state.get("board") != "1":
                self.status_var.set("已启用内存组件；请进入任意关卡，或等待资源加载完成。")
            elif connected:
                self.status_var.set("已自动连接内存组件，可以开始修改阵容。")
            elif launched_alive:
                self.status_var.set("已检测到游戏运行，正在等待内存钩子就绪并自动连接…")
            elif game_pids:
                self.status_var.set("检测到游戏正在运行，但该实例启动时没有内存钩子，无法事后注入。请正常退出游戏，再用上方“启动游戏并启用”；连接状态之后会自动检测。")
            else:
                self.status_var.set("未检测到游戏运行。点击上方“启动游戏并启用”，或先手动启动带钩子的游戏，本页会自动检测并连接。")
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
                box.set("— 未进入关卡 —")
            self._slot_labels[i].configure(fg=self.INK if i in entries else self.MUTED)
        self._last_packet_text = text

    def shutdown(self) -> None:
        self._closed = True
        self.controller.shutdown()
