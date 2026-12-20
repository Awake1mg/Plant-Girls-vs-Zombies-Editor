"""Self-contained tests using a synthetic v16 save (no personal data)."""
from __future__ import annotations

from contextlib import contextmanager
from pathlib import Path
import shutil
import struct
import sys
import unittest
import uuid

ROOT = Path(__file__).resolve().parents[1]
if str(ROOT) not in sys.path:
    sys.path.insert(0, str(ROOT))

from profiles import (  # noqa: E402
    ProfileIndex,
    create_independent_slot,
    overwrite_registered_profile,
    unique_backup_dir,
)
from save_format import (  # noqa: E402
    PROFILE_MAGIC,
    SAVE_TYPE_MAGIC,
    SaveFormatError,
    apply_changes,
    parse_profile,
)

TEST_TMP = ROOT / ".test-tmp"
TEST_TMP.mkdir(exist_ok=True)


@contextmanager
def local_tmp():
    path = TEST_TMP / f"public_{uuid.uuid4().hex}"
    path.mkdir()
    try:
        yield path
    finally:
        shutil.rmtree(path, ignore_errors=True)


def _s16(value: str) -> bytes:
    data = value.encode("utf-16le")
    return struct.pack("<i", len(data)) + data


def make_demo_profile(name: str = "DemoPlayer") -> bytes:
    """Build a small but structurally complete profile matching save version 16."""
    out = bytearray(struct.pack("<III", PROFILE_MAGIC, 16, SAVE_TYPE_MAGIC))
    for table_index, count in enumerate((174, 8, 2, 19, 4, 5, 5)):
        out += struct.pack("<i", count)
        for i in range(count):
            out += _s16(f"Enum{table_index}_{i}")
    out += _s16(name)
    out += struct.pack("<II", 1, 1)  # mUseSeq, mId
    out += struct.pack("<iii", 1, 100, 0)  # level, coins, finishedAdventure
    out += bytes(200 * 4 + 80 * 4)  # challenge records, purchases
    out += struct.pack("<ii", 0, 0)  # play times
    out += bytes(2)  # mHasUsedCheatKeys, mHasWokenStinky
    out += struct.pack("<i", 0)  # mDidntPurchasePacketUpgrade
    out += struct.pack("<q", 0)
    out += struct.pack("<ii", 0, 0)
    out += bytes(13)  # unlock / reward booleans
    out += struct.pack("<ii", 0, 32)  # placeholder stat, mNumPottedPlants
    out += bytes(200)  # no occupied potted-plant slots in the synthetic save
    out += bytes(18 + 18)  # shown / earned achievement booleans
    out += bytes((1, 0, 0, 0, 0))  # vibration, run-while-locked, 500p, show-name, hard
    out += struct.pack("<q", 0)  # mLastSeenMoreGames
    out += bytes(1)  # mNeedsGrayedPlantWarning
    out += bytes(49)  # mPlantTypesUsed
    out += bytes(3)  # zen tutorial booleans
    out += struct.pack("<i", -1)  # mZenTutorialMessage
    out += bytes(1)  # mHasFinishedTutorial
    out += struct.pack("<q", 42)  # mZombiesKilled
    out += struct.pack("<q", 0)  # mVasebreakerScore
    out += struct.pack("<q", 0)  # mIZombieScore
    out += struct.pack("<iiii", 0, 0, 0, 0)  # four unlock counters
    out += bytes(2)  # leaderboard arrow, achievement dialog seen
    out += struct.pack("<dd", 0.5, 0.25)  # sound, music
    out += struct.pack("<i", 0)  # mMoneySpent
    out += bytes(1)  # mFirstRun
    for group in range(5):
        for slot in range(10):
            out += struct.pack("<i?", (group * 10 + slot) % 174, False)
    out += _s16("PGvZ 1.3.1")
    out += bytes(24)  # touch reward dates
    out += struct.pack("<iii", 1_437_666, 0, 1_437_666)
    out += struct.pack("<i", 777)
    return bytes(out)


def make_demo_profile_v21() -> bytes:
    """Upgrade the generated v16 fixture to the 1.4.5 / version 21 layout."""
    old = make_demo_profile()
    parsed_old = parse_profile(old)
    name_offset = parsed_old.fields["mName"].offset
    hard_end = parsed_old.fields["mAdventureModeHard"].offset + 1
    final_offset = len(old) - 4
    list_header = struct.pack("<iii", 1_437_666, 1, 1_437_666)
    # One LocalMail with one LocalMailReward: enum, JSON string, booleans,
    # order, reward-list length, then CoinType/count/claimed.
    mail = struct.pack("<i", 0) + _s16("{}") + bytes((0, 1)) + struct.pack("<i", 1)
    mail += list_header + struct.pack("<ii", 0, 3) + b"\x01"
    mailbox = struct.pack("<iii", 1_437_666, 1, 1_437_666) + mail
    tail = b"\x01" + _s16("PGvZ 1.4.5") + mailbox
    new = old[:final_offset] + tail + old[final_offset:]
    # mClassicSeedChooser was added between mAdventureModeHard and the timestamp.
    new = new[:hard_end] + b"\x01" + new[hard_end:]
    coin_names = b"".join(_s16(f"CoinType{i}") for i in range(29))
    mail_names = b"".join(_s16(f"MailType{i}") for i in range(9))
    extra_tables = struct.pack("<i", 29) + coin_names + struct.pack("<i", 9) + mail_names
    new = new[:name_offset] + extra_tables + new[name_offset:]
    return new[:4] + struct.pack("<I", 21) + new[8:]


def make_users_dat(ids: tuple[int, ...], active: str = "DemoPlayer") -> bytes:
    raw = bytearray(struct.pack("<ii", 1, len(ids)))
    for profile_id in ids:
        raw += struct.pack("<i", profile_id)
    active_bytes = active.encode("ascii")
    raw += struct.pack("<i", len(active_bytes)) + active_bytes
    raw += struct.pack("<i", 555)
    raw += bytes(max(0, 256 - len(raw)))
    return bytes(raw)


class SelfContainedTests(unittest.TestCase):
    def test_version21_fixture_parses_roundtrips_and_preserves_mail(self) -> None:
        raw = make_demo_profile_v21()
        parsed = parse_profile(raw)
        self.assertEqual(parsed.version, 21)
        self.assertEqual(parsed.name, "DemoPlayer")
        self.assertTrue(parsed.get("mClassicSeedChooser"))
        self.assertTrue(parsed.get("mCoinAutoCollect"))
        self.assertEqual(parsed.highest_app_version_string, "PGvZ 1.4.5")
        self.assertEqual(parsed.mail_count, 1)
        self.assertEqual(len(parsed.enum_tables), 9)
        self.assertEqual(apply_changes(raw, {}), raw)
        changed = apply_changes(raw, {"mCoins": 777, "mClassicSeedChooser": False})
        again = parse_profile(changed)
        self.assertEqual(again.get("mCoins"), 777)
        self.assertFalse(again.get("mClassicSeedChooser"))
        self.assertEqual(again.mail_count, 1)
        self.assertEqual(len(changed), len(raw))

    def test_synthetic_profile_parses_and_roundtrips(self) -> None:
        raw = make_demo_profile()
        parsed = parse_profile(raw)
        self.assertEqual(parsed.name, "DemoPlayer")
        self.assertEqual(parsed.version, 16)
        self.assertEqual(parsed.get("mCoins"), 100)
        self.assertEqual(parsed.get("mLevel"), 1)
        self.assertEqual(parsed.get("mZombiesKilled"), 42)
        self.assertEqual(parsed.num_potted_plants, 32)
        self.assertEqual(sum(parsed.potted_present), 0)
        self.assertEqual(sum(parsed.plant_types_used), 0)
        self.assertEqual(parsed.final_check, 777)
        self.assertEqual(apply_changes(raw, {}), raw)

    def test_synthetic_edit_validation_and_name_resize(self) -> None:
        raw = make_demo_profile()
        changed = apply_changes(
            raw,
            {
                "mName": "测试玩家",
                "mCoins": 999999,
                "mLevel": 50,
                "mHasUnlockedSurvivalMode": True,
                "mPlantTypesUsed": True,
                "mAdventureModeHard": True,
            },
        )
        parsed = parse_profile(changed)
        self.assertEqual(parsed.name, "测试玩家")
        self.assertEqual(parsed.get("mCoins"), 999999)
        self.assertEqual(parsed.get("mLevel"), 50)
        self.assertTrue(parsed.get("mHasUnlockedSurvivalMode"))
        self.assertTrue(parsed.get("mAdventureModeHard"))
        self.assertEqual(sum(parsed.plant_types_used), 49)
        for bad in ({"mCoins": 1_000_000}, {"mLevel": 51}, {"mId": 2}, {"mName": ""}):
            with self.subTest(bad=bad), self.assertRaises(SaveFormatError):
                apply_changes(raw, bad)
        with self.assertRaises(SaveFormatError):
            parse_profile(raw[:-1])

    def test_synthetic_slot_creation_and_explicit_overwrite(self) -> None:
        raw = make_demo_profile()
        with local_tmp() as tmp:
            userdata = tmp / "userdata"
            userdata.mkdir()
            (userdata / "users.dat").write_bytes(make_users_dat((1,)))
            (userdata / "user1.dat").write_bytes(raw)
            edited = apply_changes(raw, {"mCoins": 123456, "mLevel": 50})
            backup = unique_backup_dir(tmp / "backups")
            result = create_independent_slot(
                userdata, edited, "DemoPlayer-改", backup_dir=backup
            )
            self.assertEqual(result.new_id, 2)
            self.assertEqual(result.saved_profile.name, "DemoPlayer-改")
            self.assertEqual(result.saved_profile.get("mId"), 2)
            self.assertEqual(result.saved_profile.get("mUseSeq"), 2)
            self.assertEqual(result.saved_profile.get("mCoins"), 123456)
            self.assertEqual((userdata / "user1.dat").read_bytes(), raw)
            self.assertEqual(ProfileIndex.parse((userdata / "users.dat").read_bytes()).ids, (1, 2))

            # Explicit direct overwrite: old live bytes go to backup first.
            backup2 = unique_backup_dir(tmp / "backups")
            edited1 = apply_changes(raw, {"mCoins": 777, "mLevel": 12})
            overwritten = overwrite_registered_profile(
                userdata, 1, edited1, expected_original=raw, backup_dir=backup2
            )
            self.assertEqual((userdata / "user1.dat").read_bytes(), edited1)
            self.assertEqual((backup2 / "user1.dat").read_bytes(), raw)
            self.assertEqual(overwritten.saved_profile.get("mCoins"), 777)
            self.assertEqual(overwritten.saved_profile.get("mLevel"), 12)
            self.assertEqual((userdata / "user2.dat").read_bytes(), result.slot_path.read_bytes())
            with self.assertRaises(SaveFormatError):
                overwrite_registered_profile(
                    userdata, 3, edited1, expected_original=edited1, backup_dir=backup2
                )
            with self.assertRaises(SaveFormatError):
                overwrite_registered_profile(
                    userdata,
                    1,
                    apply_changes(edited1, {"mName": "Rename"}),
                    expected_original=edited1,
                    backup_dir=backup2,
                )


if __name__ == "__main__":
    unittest.main(verbosity=2)
