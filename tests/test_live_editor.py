"""Pure-Python checks for the live memory command protocol (no real game)."""
from __future__ import annotations

from pathlib import Path
import re
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[1]
if str(ROOT) not in sys.path:
    sys.path.insert(0, str(ROOT))

import live_editor  # noqa: E402
import save_editor_gui  # noqa: E402


class LiveEditorTests(unittest.TestCase):
    def test_catalogs_match_protocol_ids(self) -> None:
        self.assertEqual(len(live_editor.PLANT_NAMES), 65)
        self.assertEqual(len(live_editor.ZOMBIE_NAMES), 40)
        self.assertEqual(live_editor.PLANT_NAMES[live_editor.SEED_PUMPKIN], "南瓜壳")
        self.assertEqual(live_editor.PLANT_NAMES[live_editor.SEED_IMITATER], "模仿者")
        self.assertEqual(set(live_editor.PATTERNS.values()), {"single", "uniform", "random"})
        self.assertEqual(
            save_editor_gui.__version__,
            (ROOT / "VERSION").read_text(encoding="utf-8").strip(),
        )
        self.assertEqual(save_editor_gui.APP_NAME, "Plant Girls vs Zombies Editor")

    def test_command_channel_roundtrip(self) -> None:
        with tempfile.TemporaryDirectory() as temp:
            controller = live_editor.LiveMemoryController(ROOT, Path(temp))
            controller.ipc_dir = Path(temp) / "ipc"
            controller.send(
                {"purple": True, "infinite_sun": True, "auto_ladder": False, "auto_row": False},
                "spawn",
                zombie_type=2,
                count=6,
                pattern="uniform",
                row=0,
            )
            command = (controller.ipc_dir / "command.txt").read_text(encoding="ascii")
            self.assertIn("seq=1", command)
            self.assertIn("purple=1", command)
            self.assertIn("infinite_sun=1", command)
            self.assertIn("action=spawn", command)
            self.assertIn("zombie_type=2", command)
            self.assertIn("pattern=uniform", command)
            self.assertFalse(list(controller.ipc_dir.glob("*.tmp")))
            (controller.ipc_dir / "state.txt").write_text(
                "protocol=1\nready=1\nboard=1\nseq=1\nmessage=生成 6 只\nerror=\n"
                "packets=0:30:-1,1:53:0\n",
                encoding="utf-8",
            )
            state = controller.read_state()
            self.assertEqual(state["ready"], "1")
            self.assertEqual(state["packets"], "0:30:-1,1:53:0")

    def test_column_plant_command_roundtrip(self) -> None:
        with tempfile.TemporaryDirectory() as temp:
            controller = live_editor.LiveMemoryController(ROOT, Path(temp))
            controller.ipc_dir = Path(temp) / "ipc"
            controller.send(
                {"purple": False, "infinite_sun": False, "auto_ladder": False, "auto_row": False},
                "plant_column",
                column=8,
                seed=live_editor.SEED_IMITATER,
                imitater=1,
            )
            command = (controller.ipc_dir / "command.txt").read_text(encoding="ascii")
            self.assertIn("action=plant_column", command)
            self.assertIn("column=8", command)
            self.assertIn("seed=53", command)
            self.assertIn("imitater=1", command)
            # The bundled hook source must dispatch the same action.
            source = (ROOT / "hook" / "PgvzHook.cs").read_text(encoding="utf-8")
            self.assertIn('action == "plant_column"', source)
            self.assertIn("FillColumn(board, column, seed, imitater)", source)

    def test_hook_payload_is_shipped(self) -> None:
        for name in (
            "PgvzHook.dll",
            "MonoMod.RuntimeDetour.dll",
            "MonoMod.Utils.dll",
            "Mono.Cecil.dll",
        ):
            self.assertTrue((ROOT / "hook" / name).is_file(), name)

    def test_auto_detect_discovers_live_hook_by_new_or_legacy_pid(self) -> None:
        with tempfile.TemporaryDirectory() as temp:
            app_dir = Path(temp)
            controller = live_editor.LiveMemoryController(ROOT, app_dir)
            session = app_dir / "pgvz-editor-live-12345"
            session.mkdir()
            state = session / "state.txt"
            state.write_text("protocol=1\npid=4321\nready=1\nboard=1\nseq=9\n", encoding="utf-8")
            # Windows may resolve TEMP through its long or 8.3 path alias.
            expected_session = session.resolve()
            self.assertEqual(controller.discover_session({4321}), (expected_session, 4321))
            self.assertIsNone(controller.discover_session({9999}))
            # Old v0.0.2 hooks did not write pid in state.txt.
            state.write_text("protocol=1\nready=1\nboard=1\nseq=7\n", encoding="utf-8")
            (session / "hook.log").write_text("12:45:58.569 hook Initialize, pid=4321\n", encoding="utf-8")
            self.assertEqual(controller.discover_session({4321}), (expected_session, 4321))
            controller.attach_session(session, 4321)
            self.assertEqual(controller.seq, 7)
            self.assertEqual(controller.attached_pid, 4321)


    def test_catalogs_match_android(self) -> None:
        """Plant/zombie catalogs are duplicated in Java; keep them in sync."""
        java = (
            ROOT
            / "android/app/src/main/java/com/awake1mg/pgvz/LiveBridge.java"
        ).read_text(encoding="utf-8")

        def java_catalog(name: str) -> list[str]:
            match = re.search(name + r"\s*=\s*\{(.*?)\};", java, re.S)
            self.assertIsNotNone(match, name)
            return re.findall(r'"([^"]+)"', match.group(1))

        self.assertEqual(java_catalog("PLANT_NAMES"), live_editor.PLANT_NAMES)
        self.assertEqual(java_catalog("ZOMBIE_NAMES"), live_editor.ZOMBIE_NAMES)

    def test_version_strings_match_version_file(self) -> None:
        version = (ROOT / "VERSION").read_text(encoding="utf-8").strip()
        self.assertRegex(version, r"^\d+\.\d+\.\d+$")
        places = {
            "save_editor_gui.py": save_editor_gui.__version__,
            "AndroidManifest.xml": re.search(
                r'android:versionName="([^"]+)"',
                (ROOT / "android/app/src/main/AndroidManifest.xml").read_text(
                    encoding="utf-8"
                ),
            ).group(1),
            "version_info.txt": re.search(
                r"ProductVersion', u'([^']+)'",
                (ROOT / "version_info.txt").read_text(encoding="utf-8"),
            ).group(1),
            "MainActivity.java": re.search(
                r'label\("v([0-9.]+) ·',
                (
                    ROOT
                    / "android/app/src/main/java/com/awake1mg/pgvz/MainActivity.java"
                ).read_text(encoding="utf-8"),
            ).group(1),
        }
        android_build = (ROOT / "android/build.ps1").read_text(encoding="utf-8")
        self.assertIn('VERSION\") -Raw', android_build)
        self.assertIn('"--version-name", $version', android_build)
        for place, found in places.items():
            self.assertEqual(found, version, f"{place} != VERSION")


if __name__ == "__main__":
    unittest.main(verbosity=2)
