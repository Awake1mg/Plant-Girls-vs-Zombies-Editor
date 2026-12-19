"""Profile index (users.dat) handling and safe, non-destructive save output."""

from __future__ import annotations

from dataclasses import dataclass
from datetime import datetime
import hashlib
import json
import os
from pathlib import Path
import struct
import tempfile
from typing import Iterable

from save_format import (
    ProfileSave,
    SaveFormatError,
    clone_with_identity,
    parse_profile,
)

INDEX_HEADER_VERSION = 1
INDEX_CHECK = 555
INDEX_MAX_PROFILES = 200


@dataclass(frozen=True)
class ProfileIndex:
    raw: bytes
    header_version: int
    ids: tuple[int, ...]
    active_user_raw: bytes
    active_user: str
    check: int
    tail: bytes

    @classmethod
    def parse(cls, raw: bytes | bytearray | memoryview) -> "ProfileIndex":
        data = bytes(raw)
        if len(data) < 12:
            raise SaveFormatError("users.dat 太短。")

        pos = 0

        def read_i32() -> int:
            nonlocal pos
            if pos + 4 > len(data):
                raise SaveFormatError("users.dat 提前结束。")
            value = struct.unpack_from("<i", data, pos)[0]
            pos += 4
            return value

        header_version = read_i32()
        if header_version != INDEX_HEADER_VERSION:
            raise SaveFormatError(f"users.dat 头部版本异常：{header_version}")
        count = read_i32()
        if not 0 <= count <= INDEX_MAX_PROFILES:
            raise SaveFormatError(f"users.dat 档案数量异常：{count}")
        ids: list[int] = []
        for _ in range(count):
            profile_id = read_i32()
            if profile_id <= 0 or profile_id > 0x7FFFFFFF:
                raise SaveFormatError(f"users.dat 中的档案 ID 非法：{profile_id}")
            if profile_id in ids:
                raise SaveFormatError(f"users.dat 中的档案 ID 重复：{profile_id}")
            ids.append(profile_id)
        string_length = read_i32()
        if string_length < 0 or string_length > 4096 or pos + string_length > len(data):
            raise SaveFormatError(f"users.dat 活动用户名长度异常：{string_length}")
        active_raw = data[pos : pos + string_length]
        pos += string_length
        check = read_i32()
        if check != INDEX_CHECK:
            raise SaveFormatError(
                f"users.dat 结尾校验值错误：{check}，应为 {INDEX_CHECK}。"
            )
        try:
            active_user = active_raw.decode("utf-8")
        except UnicodeDecodeError:
            try:
                active_user = active_raw.decode("gb18030")
            except UnicodeDecodeError:
                active_user = active_raw.decode("latin-1")
        return cls(
            raw=data,
            header_version=header_version,
            ids=tuple(ids),
            active_user_raw=active_raw,
            active_user=active_user,
            check=check,
            tail=data[pos:],
        )

    def build(self, ids: Iterable[int]) -> bytes:
        ids_list = list(ids)
        if len(ids_list) > INDEX_MAX_PROFILES:
            raise SaveFormatError("档案数量超过游戏上限 200。")
        if len(set(ids_list)) != len(ids_list):
            raise SaveFormatError("档案 ID 不能重复。")
        body = bytearray()
        body += struct.pack("<ii", self.header_version, len(ids_list))
        for profile_id in ids_list:
            if not isinstance(profile_id, int) or isinstance(profile_id, bool):
                raise SaveFormatError("档案 ID 必须是整数。")
            if not 1 <= profile_id <= 0x7FFFFFFF:
                raise SaveFormatError(f"档案 ID 超出正整数范围：{profile_id}")
            body += struct.pack("<i", profile_id)
        body += struct.pack("<i", len(self.active_user_raw))
        body += self.active_user_raw
        body += struct.pack("<i", INDEX_CHECK)
        if len(body) <= len(self.raw):
            body += b"\x00" * (len(self.raw) - len(body))
        return bytes(body)

    def with_added_id(self, new_id: int) -> bytes:
        if new_id in self.ids:
            raise SaveFormatError(f"档案 ID {new_id} 已存在。")
        return self.build((*self.ids, new_id))


def default_userdata_dir() -> Path | None:
    appdata = os.environ.get("APPDATA")
    if not appdata:
        return None
    return Path(appdata) / "ZBC" / "PlantGirlsVsZombies" / "docs" / "userdata"


def unique_backup_dir(base: str | Path) -> Path:
    base_path = Path(base)
    stamp = datetime.now().strftime("%Y%m%d-%H%M%S")
    candidate = base_path / stamp
    suffix = 1
    while candidate.exists():
        candidate = base_path / f"{stamp}-{suffix}"
        suffix += 1
    candidate.mkdir(parents=True)
    return candidate


def _atomic_replace(path: Path, data: bytes) -> None:
    fd, temp_name = tempfile.mkstemp(
        prefix=f".{path.name}.", suffix=".tmp", dir=str(path.parent)
    )
    temp_path = Path(temp_name)
    try:
        with os.fdopen(fd, "wb") as stream:
            stream.write(data)
            stream.flush()
            os.fsync(stream.fileno())
        os.replace(temp_path, path)
    finally:
        if temp_path.exists():
            temp_path.unlink()


def export_modified_copy(
    edited_bytes: bytes,
    destination: str | Path,
    *,
    source: str | Path | None = None,
    overwrite: bool = False,
) -> Path:
    """Write a validated standalone save; never overwrite the loaded source."""

    parsed = parse_profile(edited_bytes)
    destination_path = Path(destination).resolve()
    if source is not None and destination_path == Path(source).resolve():
        raise SaveFormatError("导出目标不能是已加载的原始存档，请另取一个文件名。")
    if destination_path.exists() and not overwrite:
        raise FileExistsError(f"目标文件已存在：{destination_path}")
    destination_path.parent.mkdir(parents=True, exist_ok=True)
    _atomic_replace(destination_path, parsed.raw)
    if parse_profile(destination_path.read_bytes()).raw != parsed.raw:
        raise SaveFormatError("导出后的文件校验不一致。")
    return destination_path


@dataclass(frozen=True)
class SlotCreationResult:
    new_id: int
    new_name: str
    slot_path: Path
    index_path: Path
    backup_dir: Path
    new_use_seq: int
    saved_profile: ProfileSave


@dataclass(frozen=True)
class OverwriteResult:
    slot_path: Path
    backup_dir: Path
    saved_profile: ProfileSave
    backed_up_bytes: bytes
    sha256_before: str
    sha256_after: str


def overwrite_registered_profile(
    userdata_dir: str | Path,
    profile_id: int,
    edited_bytes: bytes,
    *,
    expected_original: bytes,
    backup_dir: str | Path,
) -> OverwriteResult:
    """Explicitly overwrite one registered live slot after making a backup.

    This is the opt-in destructive save path.  It refuses stale editor state,
    renames, unknown IDs and malformed data.  The original file is copied to
    ``backup_dir`` before the atomic replacement; users.dat itself is untouched.
    """

    userdata = Path(userdata_dir)
    index_path = userdata / "users.dat"
    if not index_path.is_file():
        raise SaveFormatError(f"找不到档案索引：{index_path}")
    index = ProfileIndex.parse(index_path.read_bytes())
    if isinstance(profile_id, bool) or profile_id not in index.ids:
        raise SaveFormatError(f"档案 ID {profile_id} 没有登记在 users.dat 中。")

    slot_path = userdata / f"user{profile_id}.dat"
    if not slot_path.is_file():
        raise SaveFormatError(f"找不到要覆盖的存档：{slot_path}")
    current_disk = slot_path.read_bytes()
    before = parse_profile(current_disk)
    after = parse_profile(edited_bytes)
    if before.get("mId") != profile_id or after.get("mId") != profile_id:
        raise SaveFormatError("档案 ID 与文件名 / users.dat 不一致，拒绝覆盖。")
    if current_disk != bytes(expected_original):
        raise SaveFormatError(
            "载入之后磁盘上的原存档已经变化。请先点击“重新读取原档”，再重新修改并覆盖。"
        )
    if after.name != before.name:
        raise SaveFormatError(
            "直接覆盖不支持修改玩家名（会使 users.dat 的活动用户名不一致）。请改用“另开独立存档槽”来改名。"
        )

    destination_backup = Path(backup_dir)
    destination_backup.mkdir(parents=True, exist_ok=True)
    backup_slot = destination_backup / slot_path.name
    backup_slot.write_bytes(current_disk)
    (destination_backup / "users.dat").write_bytes(index_path.read_bytes())
    sha_before = hashlib.sha256(current_disk).hexdigest()
    sha_after = hashlib.sha256(after.raw).hexdigest()
    metadata = {
        "operation": "overwrite_registered_profile",
        "created_at": datetime.now().astimezone().isoformat(timespec="seconds"),
        "profile_id": profile_id,
        "slot_file": slot_path.name,
        "player_name": before.name,
        "sha256_before": sha_before,
        "sha256_after": sha_after,
    }
    (destination_backup / "overwrite.json").write_text(
        json.dumps(metadata, ensure_ascii=False, indent=2), encoding="utf-8"
    )

    _atomic_replace(slot_path, after.raw)
    saved = parse_profile(slot_path.read_bytes())
    if saved.raw != after.raw or hashlib.sha256(saved.raw).hexdigest() != sha_after:
        raise SaveFormatError("覆盖后回读校验不一致；请从备份目录恢复。")
    return OverwriteResult(
        slot_path=slot_path,
        backup_dir=destination_backup,
        saved_profile=saved,
        backed_up_bytes=current_disk,
        sha256_before=sha_before,
        sha256_after=sha_after,
    )


def create_independent_slot(
    userdata_dir: str | Path,
    edited_bytes: bytes,
    new_name: str,
    *,
    backup_dir: str | Path,
) -> SlotCreationResult:
    """Register a *new* profile slot while leaving every existing slot intact.

    Only ``users.dat`` is updated (after a backup), plus the new
    ``user{new_id}.dat`` file is created. Existing ``userN.dat`` files are never
    overwritten.
    """

    userdata = Path(userdata_dir)
    index_path = userdata / "users.dat"
    if not index_path.is_file():
        raise SaveFormatError(f"找不到档案索引：{index_path}")
    parsed_edited = parse_profile(edited_bytes)

    index_before = ProfileIndex.parse(index_path.read_bytes())
    existing: dict[int, ProfileSave] = {}
    for profile_id in index_before.ids:
        slot_path = userdata / f"user{profile_id}.dat"
        if not slot_path.is_file():
            raise SaveFormatError(
                f"users.dat 登记了 {profile_id}，但缺少 {slot_path.name}。"
            )
        existing[profile_id] = parse_profile(slot_path.read_bytes())

    if not isinstance(new_name, str) or not new_name.strip():
        raise SaveFormatError("新存档名字不能为空。")
    for profile in existing.values():
        if profile.name == new_name:
            raise SaveFormatError(f"已经存在同名档案“{new_name}”，请换一个名字。")

    new_id = max(index_before.ids, default=0) + 1
    if new_id > 0x7FFFFFFF:
        raise SaveFormatError("没有可用的新档案 ID。")
    target_path = userdata / f"user{new_id}.dat"
    if target_path.exists():
        raise SaveFormatError(
            f"{target_path.name} 已存在但未登记在 users.dat 中；为避免覆盖，已停止。"
        )

    max_use_seq = max(
        (profile.get("mUseSeq") for profile in existing.values()), default=0
    )
    new_use_seq = max_use_seq + 1
    new_slot_bytes = clone_with_identity(
        parsed_edited.raw, new_name, new_id, new_use_seq
    )
    new_index_bytes = index_before.with_added_id(new_id)
    parse_profile(new_slot_bytes)
    new_index = ProfileIndex.parse(new_index_bytes)
    if new_index.ids != (*index_before.ids, new_id):
        raise SaveFormatError("生成的新 users.dat 回读不一致。")

    backup_path = Path(backup_dir)
    backup_path.mkdir(parents=True, exist_ok=True)
    (backup_path / "users.dat").write_bytes(index_path.read_bytes())
    for profile_id in index_before.ids:
        (backup_path / f"user{profile_id}.dat").write_bytes(
            (userdata / f"user{profile_id}.dat").read_bytes()
        )

    # Create the new slot exclusively: never overwrite a pre-existing file.
    slot_created = False
    index_written = False
    try:
        with target_path.open("xb") as stream:
            stream.write(new_slot_bytes)
            stream.flush()
            os.fsync(stream.fileno())
        slot_created = True
        _atomic_replace(index_path, new_index_bytes)
        index_written = True
    finally:
        if slot_created and not index_written:
            target_path.unlink(missing_ok=True)

    saved_profile = parse_profile(target_path.read_bytes())
    check_index = ProfileIndex.parse(index_path.read_bytes())
    if check_index.ids != new_index.ids:
        raise SaveFormatError("写入后 users.dat 与预期不一致。")
    return SlotCreationResult(
        new_id=new_id,
        new_name=new_name,
        slot_path=target_path,
        index_path=index_path,
        backup_dir=backup_path,
        new_use_seq=new_use_seq,
        saved_profile=saved_profile,
    )


def list_profile_slots(userdata_dir: str | Path) -> list[dict[str, object]]:
    """Inspect the live userdata directory without changing anything."""

    userdata = Path(userdata_dir)
    index_path = userdata / "users.dat"
    if not index_path.is_file():
        return []
    index = ProfileIndex.parse(index_path.read_bytes())
    rows: list[dict[str, object]] = []
    for profile_id in index.ids:
        slot = userdata / f"user{profile_id}.dat"
        row: dict[str, object] = {
            "id": profile_id,
            "path": slot,
            "exists": slot.is_file(),
            "is_active": False,
            "supported": False,
            "name": None,
            "error": None,
            "size": None,
        }
        if slot.is_file():
            row["size"] = slot.stat().st_size
            try:
                parsed = parse_profile(slot.read_bytes())
                row.update(supported=True, name=parsed.name)
                row["is_active"] = parsed.name == index.active_user
            except SaveFormatError as exc:
                row["error"] = str(exc)
        else:
            row["error"] = "文件不存在"
        rows.append(row)
    return rows
