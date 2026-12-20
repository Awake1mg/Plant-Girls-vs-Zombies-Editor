"""Binary reader / safe patcher for Plant Girls vs Zombies profile saves.

The layout below was reconstructed from Lawn.dll (versions 1.3.1.0 and
1.4.5-alpha) and their portable PDBs.  It supports both ``userN.dat`` format
version 16 (game 1.3.1) and version 21 (game 1.4.5).
Board/level saves (``gameN_M.dat``) are deliberately rejected: they use a
different and much larger object graph.

Only the Python standard library is required.
"""

from __future__ import annotations

from dataclasses import dataclass, field
from pathlib import Path
import struct
from typing import Any, Iterable, Mapping, Sequence

PROFILE_MAGIC = 99_816_666
BOARD_MAGIC = 14_372_508
SAVE_TYPE_MAGIC = 20_208_888
SUPPORTED_PROFILE_VERSION = 16
SUPPORTED_PROFILE_VERSIONS = (16, 21)
FINAL_CHECK = 777
LIST_COUNT_MAGIC = 1_437_666

_ENUM_TABLE_NAMES = (
    "SeedType",
    "GardenType",
    "FacingDirection",
    "DrawVariation",
    "PottedPlantAge",
    "PottedPlantNeed",
    "TouchRewards",
)
_ENUM_TABLE_NAMES_V21 = _ENUM_TABLE_NAMES + ("CoinType", "MailType")


class SaveFormatError(ValueError):
    """The file is not a structurally valid, supported save."""


@dataclass(frozen=True)
class FieldInfo:
    name: str
    kind: str
    offset: int
    size: int
    value: Any
    category: str
    editable: bool = False


@dataclass(frozen=True)
class EnumTable:
    name: str
    offset: int
    end: int
    names: tuple[str | None, ...]


@dataclass
class ProfileSave:
    raw: bytes
    version: int
    fields: dict[str, FieldInfo]
    enum_tables: list[EnumTable]
    challenge_records: list[int]
    purchases: list[int]
    shown_achievements: list[bool]
    earned_achievements: list[bool]
    plant_types_used: list[bool]
    card_groups: list[list[tuple[int, bool]]]
    potted_present: list[bool]
    potted_records: list[tuple[int, int, int]]  # seed index, garden index, age index
    num_potted_plants: int
    online_records: list[tuple[str | None, int]]
    app_version_string: str | None
    touch_reward_dates: list[int]
    final_check: int
    array_offsets: dict[str, int] = field(default_factory=dict, repr=False)
    mail_count: int = 0
    highest_app_version_string: str | None = None

    @property
    def name(self) -> str:
        return str(self.fields["mName"].value)

    def get(self, name: str) -> Any:
        return self.fields[name].value


class _Reader:
    __slots__ = ("data", "pos")

    def __init__(self, data: bytes, pos: int = 0):
        self.data = data
        self.pos = pos

    def take(self, size: int) -> bytes:
        if size < 0 or self.pos + size > len(self.data):
            raise SaveFormatError(
                f"存档在偏移 0x{self.pos:X} 处提前结束（还需要 {size} 字节）"
            )
        start = self.pos
        self.pos += size
        return self.data[start : self.pos]

    def _unpack(self, fmt: str) -> Any:
        size = struct.calcsize(fmt)
        try:
            value = struct.unpack_from(fmt, self.data, self.pos)[0]
        except struct.error as exc:
            raise SaveFormatError(
                f"存档在偏移 0x{self.pos:X} 处提前结束"
            ) from exc
        self.pos += size
        return value

    def i8(self) -> int:
        return self._unpack("<b")

    def u8(self) -> int:
        return self._unpack("<B")

    def bool_byte(self, what: str) -> bool:
        value = self.u8()
        if value not in (0, 1):
            raise SaveFormatError(
                f"{what} 的布尔值非法：0x{value:02X}（偏移 0x{self.pos - 1:X}）"
            )
        return bool(value)

    def i32(self) -> int:
        return self._unpack("<i")

    def u32(self) -> int:
        return self._unpack("<I")

    def i64(self) -> int:
        return self._unpack("<q")

    def f64(self) -> float:
        return self._unpack("<d")

    def string16(self, what: str) -> str | None:
        start = self.pos
        size = self.i32()
        if size == -1 or size is None:
            return None
        if size < 0 or size % 2:
            raise SaveFormatError(
                f"{what} 的 UTF-16 长度非法：{size}（偏移 0x{start:X}）"
            )
        raw = self.take(size)
        try:
            return raw.decode("utf-16le")
        except UnicodeDecodeError as exc:
            raise SaveFormatError(
                f"{what} 的 UTF-16 文本损坏（偏移 0x{start:X}）"
            ) from exc


_SCALAR_FORMATS = {"i32": "<i", "u32": "<I", "i64": "<q", "f64": "<d"}
_SCALAR_SIZES = {"i32": 4, "u32": 4, "i64": 8, "f64": 8}

# Ranges are based on the game's own checks and normal progression limits.
# Fields omitted here are parsed but not offered for writing.
NUMERIC_RANGES: dict[str, tuple[int, int]] = {
    "mCoins": (0, 999_999),  # PlayerInfo.AddCoins clamps at 999999
    "mLevel": (1, 50),  # adventure levels 1..50; finishing 50 resets to 1
    "mFinishedAdventure": (0, 1_000_000),
    "mZombiesKilled": (0, 9_223_372_036_854_775_807),
    "mMoneySpent": (0, 2_147_483_647),
    "mPlayTimeActivePlayer": (0, 2_147_483_647),
    "mPlayTimeInactivePlayer": (0, 2_147_483_647),
    "mMiniGamesUnlocked": (0, 20),
    "mMiniGamesUnlockable": (0, 20),
    "mVasebreakerUnlocked": (0, 10),
    "mIZombieUnlocked": (0, 10),
}

BOOL_FIELDS = {
    "mHasUsedCheatKeys",
    "mHasWokenStinky",
    "mHasUnlockedMinigames",
    "mHasUnlockedPuzzleMode",
    "mHasNewMiniGame",
    "mHasNewVasebreaker",
    "mHasNewIZombie",
    "mHasNewSurvival",
    "mHasUnlockedSurvivalMode",
    "mNeedsMessageOnGameSelector",
    "mNeedsMagicTacoReward",
    "mNeedsMagicBaconReward",
    "mNeedsTrialLevelReset",
    "mHasSeenStinky",
    "mHasSeenUpsell",
    "mDoVibration",
    "mRunWhileLocked",
    "mCoinAutoCollect",
    "m500pMode",
    "mShowName",
    "mClassicSeedChooser",
    "mAdventureModeHard",
    "mNeedsGrayedPlantWarning",
    "mZenGardenTutorialComplete",
    "mIsDaveTalkingZenTutorial",
    "mIsInZenTutorial",
    "mHasFinishedTutorial",
    "mSeenLeaderboardArrow",
    "mHasSeenAchievementDialog",
    "mFirstRun",
}

# Only fields whose meaning and bounds we can state confidently are writable.
EDITABLE_FIELDS = frozenset(
    {
        "mName",
        "mCoins",
        "mLevel",
        "mFinishedAdventure",
        "mZombiesKilled",
        "mMoneySpent",
        "mHasUnlockedMinigames",
        "mHasUnlockedPuzzleMode",
        "mHasUnlockedSurvivalMode",
        "mAdventureModeHard",
        "mClassicSeedChooser",
        "mCoinAutoCollect",
        "mMiniGamesUnlocked",
        "mMiniGamesUnlockable",
        "mVasebreakerUnlocked",
        "mIZombieUnlocked",
    }
)

ARRAY_FIELDS: dict[str, int] = {
    "mShownAchievements": 18,
    "mEarnedAchievements": 18,
    "mPlantTypesUsed": 49,
}
ARRAY_ATTRS: dict[str, str] = {
    "mShownAchievements": "shown_achievements",
    "mEarnedAchievements": "earned_achievements",
    "mPlantTypesUsed": "plant_types_used",
}
EDITABLE_ARRAYS = frozenset({"mPlantTypesUsed"})


def parse_profile(raw: bytes | bytearray | memoryview) -> ProfileSave:
    """Parse a version 16/21 ``userN.dat`` and verify every byte and check."""

    data = bytes(raw)
    if len(data) < 12:
        raise SaveFormatError("文件太短，不是玩家存档。")
    magic, version, type_magic = struct.unpack_from("<III", data, 0)
    if magic == BOARD_MAGIC:
        raise SaveFormatError(
            "这是进行中的关卡存档（game*.dat），不是玩家档案；本工具不修改关卡棋盘。"
        )
    if magic != PROFILE_MAGIC:
        raise SaveFormatError(
            f"文件头不是玩家存档魔数 0x{PROFILE_MAGIC:08X}（实际 0x{magic:08X}）。"
        )
    if version not in SUPPORTED_PROFILE_VERSIONS:
        raise SaveFormatError(
            f"仅支持版本 16（游戏 1.3.1）或版本 21（游戏 1.4.5）的 userN.dat；此文件版本为 {version}。"
        )
    if type_magic != SAVE_TYPE_MAGIC:
        raise SaveFormatError(
            f"存档类型魔数不匹配：0x{type_magic:08X}，应为 0x{SAVE_TYPE_MAGIC:08X}。"
        )

    r = _Reader(data, 12)
    enum_tables: list[EnumTable] = []
    table_names = _ENUM_TABLE_NAMES if version == 16 else _ENUM_TABLE_NAMES_V21
    for table_name in table_names:
        start = r.pos
        count = r.i32()
        if not 0 <= count <= 4096:
            raise SaveFormatError(
                f"枚举名称表 {table_name} 数量异常：{count}（偏移 0x{start:X}）"
            )
        names: list[str | None] = []
        for _ in range(count):
            names.append(r.string16(f"枚举名称表 {table_name}"))
        enum_tables.append(EnumTable(table_name, start, r.pos, tuple(names)))

    fields: dict[str, FieldInfo] = {}
    array_offsets: dict[str, int] = {}

    def scalar(name: str, kind: str, category: str) -> Any:
        offset = r.pos
        if kind == "i32":
            value = r.i32()
        elif kind == "u32":
            value = r.u32()
        elif kind == "i64":
            value = r.i64()
        elif kind == "f64":
            value = r.f64()
        else:  # pragma: no cover - programming error guard
            raise AssertionError(kind)
        fields[name] = FieldInfo(
            name=name,
            kind=kind,
            offset=offset,
            size=_SCALAR_SIZES[kind],
            value=value,
            category=category,
            editable=name in EDITABLE_FIELDS,
        )
        return value

    def boolean(name: str, category: str) -> bool:
        offset = r.pos
        value = r.bool_byte(name)
        fields[name] = FieldInfo(
            name=name,
            kind="bool",
            offset=offset,
            size=1,
            value=value,
            category=category,
            editable=name in EDITABLE_FIELDS,
        )
        return value

    name_offset = r.pos
    name = r.string16("玩家名 mName")
    if name is None:
        raise SaveFormatError("玩家名不能为空指针。")
    fields["mName"] = FieldInfo(
        "mName", "string", name_offset, r.pos - name_offset, name, "profile", True
    )
    scalar("mUseSeq", "u32", "identity")
    scalar("mId", "u32", "identity")
    scalar("mLevel", "i32", "progress")
    scalar("mCoins", "i32", "resource")
    scalar("mFinishedAdventure", "i32", "progress")

    array_offsets["mChallengeRecords"] = r.pos
    challenge_records = [r.i32() for _ in range(200)]
    array_offsets["mPurchases"] = r.pos
    purchases = [r.i32() for _ in range(80)]

    scalar("mPlayTimeActivePlayer", "i32", "stats")
    scalar("mPlayTimeInactivePlayer", "i32", "stats")
    boolean("mHasUsedCheatKeys", "flags")
    boolean("mHasWokenStinky", "flags")
    scalar("mDidntPurchasePacketUpgrade", "i32", "flags")
    scalar("mLastStinkyChocolateTime", "i64", "stats")
    scalar("mStinkyPosX", "i32", "stats")
    scalar("mStinkyPosY", "i32", "stats")
    for flag in (
        "mHasUnlockedMinigames",
        "mHasUnlockedPuzzleMode",
        "mHasNewMiniGame",
        "mHasNewVasebreaker",
        "mHasNewIZombie",
        "mHasNewSurvival",
        "mHasUnlockedSurvivalMode",
        "mNeedsMessageOnGameSelector",
        "mNeedsMagicTacoReward",
        "mNeedsMagicBaconReward",
        "mNeedsTrialLevelReset",
        "mHasSeenStinky",
        "mHasSeenUpsell",
    ):
        boolean(flag, "flags")
    scalar("mPlaceHolderPlayerStats", "i32", "stats")
    num_potted_plants = scalar("mNumPottedPlants", "i32", "gardening")
    if not 0 <= num_potted_plants <= 200:
        raise SaveFormatError(f"盆栽容量异常：{num_potted_plants}")
    potted_present: list[bool] = []
    potted_records: list[tuple[int, int, int]] = []
    for index in range(200):
        present = r.bool_byte(f"盆栽槽 {index} 的占用标记")
        potted_present.append(present)
        if present:
            seed_index = r.i32()
            garden_index = r.i32()
            _x = r.i32()
            _y = r.i32()
            _facing = r.i32()
            _watered = r.i64()
            _draw_variation = r.i32()
            age_index = r.i32()
            _times_fed = r.i32()
            _feedings_per_grow = r.i32()
            _need = r.i32()
            _last_need = r.i64()
            _last_fertilized = r.i64()
            _last_chocolate = r.i64()
            _future_attribute = r.i32()
            potted_records.append((seed_index, garden_index, age_index))

    for array_name, count in (
        ("mShownAchievements", 18),
        ("mEarnedAchievements", 18),
    ):
        array_offsets[array_name] = r.pos
        values = [r.bool_byte(f"{array_name}[{i}]") for i in range(count)]
        if array_name == "mShownAchievements":
            shown_achievements = values
        else:
            earned_achievements = values

    boolean("mDoVibration", "options")
    boolean("mRunWhileLocked", "options")
    boolean("m500pMode", "options")
    boolean("mShowName", "options")
    boolean("mAdventureModeHard", "progress")
    if version >= 18:
        # Added in the 1.4.x line and serialized between hard mode and the
        # timestamp below.  It selects the game's "classic" seed chooser UI.
        boolean("mClassicSeedChooser", "options")
    scalar("mLastSeenMoreGames", "i64", "stats")
    boolean("mNeedsGrayedPlantWarning", "flags")
    array_offsets["mPlantTypesUsed"] = r.pos
    plant_types_used = [r.bool_byte(f"mPlantTypesUsed[{i}]") for i in range(49)]

    boolean("mZenGardenTutorialComplete", "gardening")
    boolean("mIsDaveTalkingZenTutorial", "gardening")
    boolean("mIsInZenTutorial", "gardening")
    scalar("mZenTutorialMessage", "i32", "gardening")
    boolean("mHasFinishedTutorial", "progress")
    scalar("mZombiesKilled", "i64", "stats")
    scalar("mVasebreakerScore", "i64", "stats")
    scalar("mIZombieScore", "i64", "stats")
    scalar("mMiniGamesUnlocked", "i32", "unlocks")
    scalar("mMiniGamesUnlockable", "i32", "unlocks")
    scalar("mVasebreakerUnlocked", "i32", "unlocks")
    scalar("mIZombieUnlocked", "i32", "unlocks")
    boolean("mSeenLeaderboardArrow", "flags")
    boolean("mHasSeenAchievementDialog", "flags")
    scalar("mSoundVolume", "f64", "options")
    scalar("mMusicVolume", "f64", "options")
    scalar("mMoneySpent", "i32", "stats")
    boolean("mFirstRun", "flags")

    # Version 16 always contains these sections.
    seed_count = len(enum_tables[0].names)
    card_groups: list[list[tuple[int, bool]]] = []
    for _group in range(5):
        group: list[tuple[int, bool]] = []
        for _slot in range(10):
            seed_index = r.i32()
            imitater = r.bool_byte("CardInfo.mImitater")
            if seed_index < -1 or seed_index > seed_count + 8:
                raise SaveFormatError(f"卡片种子索引异常：{seed_index}")
            group.append((seed_index, imitater))
        card_groups.append(group)

    app_version_string = r.string16("mSaveStateAppVersionNumber")
    touch_reward_dates = [r.i64() for _ in range(3)]

    first_magic = r.i32()
    record_count = r.i32()
    last_magic = r.i32()
    if (
        first_magic != LIST_COUNT_MAGIC
        or last_magic != LIST_COUNT_MAGIC
        or not 0 <= record_count <= 32767
    ):
        raise SaveFormatError(
            f"联机挑战记录列表头异常：{first_magic}, {record_count}, {last_magic}"
        )
    online_records: list[tuple[str | None, int]] = []
    for _ in range(record_count):
        key = r.string16("联机挑战记录键")
        score = r.i32()
        online_records.append((key, score))

    mail_count = 0
    highest_app_version: str | None = None
    if version >= 17:
        boolean("mCoinAutoCollect", "options")
    if version >= 20:
        highest_offset = r.pos
        highest_app_version = r.string16("mHighestAppVersionNumber")
        fields["mHighestAppVersionNumber"] = FieldInfo(
            "mHighestAppVersionNumber",
            "string",
            highest_offset,
            r.pos - highest_offset,
            highest_app_version,
            "version",
        )
        # LocalMailbox.Sync: List<LocalMail>.  Each LocalMail contains an
        # enum, a JSON string, flags/order, and its list of coin rewards.
        mail_first = r.i32()
        mail_count = r.i32()
        mail_last = r.i32()
        if (
            mail_first != LIST_COUNT_MAGIC
            or mail_last != LIST_COUNT_MAGIC
            or not 0 <= mail_count <= 32767
        ):
            raise SaveFormatError(
                f"本地邮件列表头异常：{mail_first}, {mail_count}, {mail_last}"
            )
        for mail_index in range(mail_count):
            _mail_type = r.i32()
            _mail_data = r.string16(f"邮件 {mail_index} JSON")
            _delete_only_after_read = r.bool_byte(f"邮件 {mail_index} 删除标记")
            _seen = r.bool_byte(f"邮件 {mail_index} 已读标记")
            _read_order = r.i32()
            reward_first = r.i32()
            reward_count = r.i32()
            reward_last = r.i32()
            if (
                reward_first != LIST_COUNT_MAGIC
                or reward_last != LIST_COUNT_MAGIC
                or not 0 <= reward_count <= 32767
            ):
                raise SaveFormatError(
                    f"邮件 {mail_index} 奖励列表头异常：{reward_first}, {reward_count}, {reward_last}"
                )
            for _reward_index in range(reward_count):
                _coin_type = r.i32()
                _reward_count = r.i32()
                _claimed = r.bool_byte("邮件奖励领取标记")

    final_check = r.i32()
    if final_check != FINAL_CHECK:
        raise SaveFormatError(
            f"存档结尾校验值错误：{final_check}，应为 {FINAL_CHECK}。"
        )
    if r.pos != len(data):
        raise SaveFormatError(
            f"存档结尾之后还有 {len(data) - r.pos} 个无法识别的字节。"
        )

    return ProfileSave(
        raw=data,
        version=version,
        fields=fields,
        enum_tables=enum_tables,
        challenge_records=challenge_records,
        purchases=purchases,
        shown_achievements=shown_achievements,
        earned_achievements=earned_achievements,
        plant_types_used=plant_types_used,
        card_groups=card_groups,
        potted_present=potted_present,
        potted_records=potted_records,
        num_potted_plants=num_potted_plants,
        online_records=online_records,
        app_version_string=app_version_string,
        touch_reward_dates=touch_reward_dates,
        final_check=final_check,
        array_offsets=array_offsets,
        mail_count=mail_count,
        highest_app_version_string=highest_app_version,
    )


def _check_name(value: Any) -> str:
    if not isinstance(value, str):
        raise SaveFormatError("玩家名必须是文本。")
    if not value.strip():
        raise SaveFormatError("玩家名不能为空。")
    if len(value) > 32:
        raise SaveFormatError("玩家名最长 32 个字符（与原版输入框的常用上限一致）。")
    if any(ord(ch) < 32 or ord(ch) == 127 for ch in value):
        raise SaveFormatError("玩家名不能包含控制字符或换行。")
    try:
        value.encode("utf-16le")
    except UnicodeEncodeError as exc:
        raise SaveFormatError("玩家名包含无法编码的字符。") from exc
    return value


def _validate_scalar(name: str, info: FieldInfo, value: Any) -> Any:
    if info.kind == "bool":
        if isinstance(value, bool):
            return int(value)
        if isinstance(value, int) and value in (0, 1):
            return value
        raise SaveFormatError(f"{name} 只能是布尔值 0 或 1。")
    if isinstance(value, bool) or not isinstance(value, int):
        raise SaveFormatError(f"{name} 必须是整数。")
    if info.kind == "f64":
        raise SaveFormatError(f"{name} 不是整数类型。")
    low, high = NUMERIC_RANGES[name]
    if not low <= value <= high:
        raise SaveFormatError(f"{name} 必须在 {low} 到 {high} 之间（收到 {value}）。")
    return value


def apply_changes(raw: bytes | bytearray | memoryview, changes: Mapping[str, Any]) -> bytes:
    """Return a new, validated save with ``changes`` applied.

    The input bytes are never mutated.  Supported keys are the editable
    top-level scalar fields plus the boolean array ``mPlantTypesUsed``.
    """

    original = parse_profile(raw)
    result = original.raw

    if "mName" in changes and changes["mName"] != original.name:
        new_name = _check_name(changes["mName"])
        name_info = original.fields["mName"]
        encoded = new_name.encode("utf-16le")
        segment = struct.pack("<i", len(encoded)) + encoded
        start = name_info.offset
        end = start + name_info.size
        result = result[:start] + segment + result[end:]
        original = parse_profile(result)

    work: bytes | None = None
    for name, raw_value in changes.items():
        if name == "mName":
            continue
        if name in ARRAY_FIELDS:
            if name not in EDITABLE_ARRAYS:
                raise SaveFormatError(f"字段 {name} 不允许由修改器写入。")
            count = ARRAY_FIELDS[name]
            if isinstance(raw_value, bool):
                values = [raw_value] * count
            elif isinstance(raw_value, Sequence) and not isinstance(
                raw_value, (str, bytes, bytearray)
            ):
                if len(raw_value) != count:
                    raise SaveFormatError(f"{name} 必须包含 {count} 个布尔值。")
                values = []
                for item in raw_value:
                    if not isinstance(item, (bool, int)) or item not in (0, 1):
                        raise SaveFormatError(f"{name} 只能包含布尔值。")
                    values.append(bool(item))
            else:
                raise SaveFormatError(f"{name} 需要布尔值或长度为 {count} 的布尔列表。")
            if work is None:
                work = bytearray(result)
            offset = original.array_offsets[name]
            for index, item in enumerate(values):
                work[offset + index] = 1 if item else 0
            continue
        if name not in original.fields:
            raise SaveFormatError(f"未知字段：{name}")
        info = original.fields[name]
        if not info.editable:
            raise SaveFormatError(f"字段 {name} 是只读的。")
        validated = _validate_scalar(name, info, raw_value)
        if info.kind != "bool" and name not in NUMERIC_RANGES:
            # Any explicitly editable non-boolean scalar must declare bounds.
            raise SaveFormatError(f"字段 {name} 缺少写入范围定义。")
        if work is None:
            work = bytearray(result)
        if info.kind == "bool":
            work[info.offset] = validated
        else:
            fmt = _SCALAR_FORMATS[info.kind]
            struct.pack_into(fmt, work, info.offset, validated)

    if work is not None:
        result = bytes(work)

    if result == original.raw and "mName" not in changes:
        return result

    patched = parse_profile(result)
    # Verify every requested change and reject inconsistent unlock counters.
    if "mName" in changes and patched.name != changes["mName"]:
        raise SaveFormatError("写入后回读玩家名不一致。")
    for name, raw_value in changes.items():
        if name == "mName":
            continue
        if name in ARRAY_FIELDS:
            actual = getattr(patched, ARRAY_ATTRS[name])
            expected = list(raw_value) if isinstance(raw_value, Sequence) and not isinstance(raw_value, (str, bool, bytes, bytearray)) else [raw_value] * ARRAY_FIELDS[name]
            if [bool(x) for x in actual] != [bool(x) for x in expected]:
                raise SaveFormatError(f"写入后回读 {name} 不一致。")
        elif patched.fields[name].value != raw_value:
            # bool/int normalisation (True == 1) is intentional here.
            raise SaveFormatError(f"写入后回读 {name} 不一致。")

    if patched.get("mMiniGamesUnlocked") > patched.get("mMiniGamesUnlockable"):
        raise SaveFormatError(
            "小游戏已解锁数不能大于可解锁上限。"
        )
    return result


def clone_with_identity(
    raw: bytes | bytearray | memoryview,
    new_name: str,
    new_id: int,
    new_use_seq: int | None = None,
) -> bytes:
    """Create the bytes for a new independent slot (new id/name/use sequence)."""

    parsed = parse_profile(raw)
    checked_name = _check_name(new_name)
    if isinstance(new_id, bool) or not isinstance(new_id, int) or not 1 <= new_id <= 0x7FFFFFFF:
        raise SaveFormatError("新存档槽 ID 必须是正整数。")
    data = bytearray(apply_changes(parsed.raw, {"mName": checked_name}))
    reparsed = parse_profile(data)
    struct.pack_into("<I", data, reparsed.fields["mId"].offset, new_id)
    if new_use_seq is not None:
        if not 1 <= new_use_seq <= 0xFFFFFFFF:
            raise SaveFormatError("mUseSeq 超出 uint32 范围。")
        struct.pack_into("<I", data, reparsed.fields["mUseSeq"].offset, new_use_seq)
    result = bytes(data)
    verify = parse_profile(result)
    if verify.name != checked_name or verify.get("mId") != new_id:
        raise SaveFormatError("创建独立槽位时身份回读不一致。")
    return result


def describe_profile(save: ProfileSave) -> dict[str, Any]:
    """Small JSON-friendly summary used by reports and tests."""

    return {
        "file_size": len(save.raw),
        "version": save.version,
        "name": save.name,
        "id": save.get("mId"),
        "use_seq": save.get("mUseSeq"),
        "level": save.get("mLevel"),
        "coins": save.get("mCoins"),
        "finished_adventure": save.get("mFinishedAdventure"),
        "zombies_killed": save.get("mZombiesKilled"),
        "money_spent": save.get("mMoneySpent"),
        "minigames_unlocked": save.get("mMiniGamesUnlocked"),
        "minigames_unlockable": save.get("mMiniGamesUnlockable"),
        "vasebreaker_unlocked": save.get("mVasebreakerUnlocked"),
        "izombie_unlocked": save.get("mIZombieUnlocked"),
        "has_unlocked_minigames": save.get("mHasUnlockedMinigames"),
        "has_unlocked_puzzle_mode": save.get("mHasUnlockedPuzzleMode"),
        "has_unlocked_survival_mode": save.get("mHasUnlockedSurvivalMode"),
        "hard_adventure": save.get("mAdventureModeHard"),
        "potted_capacity": save.num_potted_plants,
        "potted_slots_present": sum(save.potted_present),
        "plant_types_discovered": sum(save.plant_types_used),
        "online_records": len(save.online_records),
        "app_version": save.app_version_string,
        "final_check": save.final_check,
    }


def read_profile_file(path: str | Path) -> ProfileSave:
    p = Path(path)
    try:
        data = p.read_bytes()
    except OSError as exc:
        raise SaveFormatError(f"无法读取 {p}：{exc}") from exc
    return parse_profile(data)
