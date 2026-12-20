# Plant Girls vs Zombies Editor

**pgvz-editor v0.0.2** — a Windows desktop save editor and live in-game memory editor for *Plant Girls vs. Zombies HD* **1.3.1 and 1.4.5**.

The editor keeps the v0.0.1 offline save tools (format-validated profile editing, independent slots, safe direct overwrite with backup, copy export) and adds a **阵容与内存 (Lineup & Memory)** page for a game launched by the editor.

## v0.0.2 — auto-connect, game 1.4.5, persisting the modified lineup

- **Automatic game detection and connection**: every ~0.24 s the editor checks for `Lawn.exe` and a fresh hook heartbeat. If a running game already has this tool's memory hook (including an earlier editor-launched game whose hook is still alive), the editor automatically binds to its PID and shows connected—no extra click. New hooks report their PID in `state.txt`; older hooks are recognized through the startup PID in `hook.log`. For the same user's Lawn process the controller also reads `PGVZ_EDITOR_IPC_DIR` from its environment block, so a hook launched from a different folder/old editor is still discovered. A manually opened game that has no hook cannot be injected after startup: the UI says so and asks for one normal exit + launch from the editor. There is no forced injection into a hookless process and no automatic game restart.
- **Player saves v16 and v21** are both supported. 1.4.5 writes v21 (9 enum tables, new classic-seed-chooser/coin-auto-collect/highest-version fields, and the mailbox tail). The old 1.3.1 v16 layout remains readable and editable.
- **Save current lineup to the game save**: after changing the live seed slots on the first page, click **保存当前阵容到游戏存档**. The editor first copies `users.dat` and all `userN.dat` player files into `backups\<timestamp>\`, then calls the game's own `WriteCurrentUserConfig → SaveDetails` on the main thread. It writes the current seed-bank packets and Imitater targets into `mCardGroup[0]`, the first preset used by the normal seed chooser. The game then writes its own current-version player save. The four other preset groups are untouched. Conveyor-belt/special card levels are refused because they have no fixed selectable deck.
- **Game diff**: 1.4.5 adds Corn Roulette (modes 151/152), six tool SeedTypes 72–77 (zombie-card enum values shift by 6), classic seed-packet drawing, mail/reward records and update notices. Plant 0–64 and ZombieType 0–39 values are unchanged. Details and byte-level save evidence: `docs/game-diff-1.3.1-vs-1.4.5.md`.
- To roll back a lineup save, exit the game and restore the player files from the timestamped backup made immediately before the save. Normal play may update progress after the write.

## Live memory features

1. Open the editor. If an already-running game still has the live hook, the editor finds its PID and attaches automatically; skip to step 3.
2. If the status says the game is running without a hook, exit it normally once. Select the `Lawn.exe` path if needed, then click **启动游戏并启用 / Launch game with memory tools**. Startup and level entry are then detected and connected automatically.
3. Enter any level. The first ten seed-bank slots appear; choosing a plant changes that slot immediately in the live game. For Imitater, choose its copied plant in the adjacent target selector.
4. Available switches and actions:
   - **Purple/upgrade cards without prerequisites** — sets the game's in-memory Easy Planting flag. This bypasses the upgrade prerequisite check; the same native flag also skips sun cost and cooldown, so combine it with unlimited sun.
   - **Unlimited sun** — writes the current board's sun balance back to 9990 on every game update.
   - **Pumpkin auto-ladder** — gives each newly seen live Pumpkin on a land lane a ladder. Disabling stops new additions; existing ladders remain.
   - **Whole-row copy mode** — after manually planting one plant, fills the other valid cells in that row with the same plant.
   - **Plant full row now** — choose a plant and row 1–6, then fill every plantable cell.
   - **Custom zombie spawning** — choose any of the 40 zombie types and a count; spawn on one chosen row, evenly round-robin all six rows, or pick random rows. A clear-all-zombies button is included.
5. Live switches only change the running process; they do not patch game files. Closing the editor tells the hook to turn every switch off. The only live action that asks the game to write disk is the explicit **保存当前阵容到游戏存档** button (with the pre-save backup described above). Normal game play may also autosave.

The hook is loaded through `DOTNET_STARTUP_HOOKS`, attaches a small MonoMod native detour to the game's main update loop, and executes all game-object mutations on that main thread. Commands are exchanged through a per-launch IPC directory. See `hook/PgvzHook.cs` for the complete source.

> Back up your saves before trying live memory options. Do not use the offline overwrite page on the same save while a hooked game is running. Test new combinations on a simple level first.

## Offline save editing

The original feature set is unchanged. It includes profile resources/progress, unlock flags, almanac/plant types, independent slots, explicit overwrite with a timestamped backup and readback validation, and copy export. See the UI and source for details.

The public tests use only generated synthetic v16/v21 saves. No personal save data is included in this repository.

```powershell
python -m unittest discover -s tests -p "test_*.py" -v
```

**Eight public tests pass**: four synthetic save tests (v16 roundtrip/edit/slots and v21 mailbox/fields roundtrip) and four live tests (protocol, catalogs, bundled payload, and auto-discovery of current/legacy hook sessions). The GUI was also constructed with Tk and loaded an actual updated v21 profile read-only.

### Verification scope

The live hook was exercised in the real 1.3.1 runtime, and the earlier v0.0.2 hook attached successfully to a running 1.4.5 process (startup-hook loading, MonoMod trampoline, state polling observed). The final auto-connect implementation was exercised against that actual still-running 1.4.5 game: discovery matched its PID, attached the legacy IPC session, and read `ready=1`, `board=1` without issuing any memory-write command. The 1.4.5 metadata still contains every reflected field/method used by the hook. Exhaustive in-game validation of every switch (all special zombies, roof rows, and every Imitater/upgrade card in every game mode) was not completed. The save-lineup action was verified against the v21 byte layout, card-group mapping and a backup-copy test, but was not force-tested against a user's in-progress real battle. Please report the level/mode, card and steps if something does not behave as expected.

## Code signing

Release executables are Authenticode-signed with the self-signed certificate subject **`Awake1mg`** and a timestamp. Certificate SHA-1 thumbprint: `9CB8DCAFD069213A4BEAE769D6F6294CA914F9A8`.

The public certificate is `docs/Awake1mg-codesign.cer` (also bundled in the portable zip). A self-signed certificate is not publicly trusted by default. On another PC, if Windows shows an unknown-publisher prompt, import only the public certificate into the current user's trusted stores:

```powershell
certutil -user -addstore Root Awake1mg-codesign.cer
certutil -user -addstore TrustedPublisher Awake1mg-codesign.cer
```

Never share a private key. SmartScreen reputation is separate from a valid self-signature.

## Downloads and build

The release provides a single-file `pgvz-editor.exe` and a portable `pgvz-editor-windows-x64.zip` fallback. The one-file build uses `--runtime-tmpdir .`, so its bootloader creates its temporary `_MEI...` extraction folder in the current working directory. Start it from a writable folder (normally double-clicking the EXE in its own folder, or using the portable extracted folder). Do not launch it from a read-only directory. A normal exit removes the temporary folder. If extraction is restricted on your PC, use the zip.

From source:

```powershell
python -m pip install pyinstaller
.\build.ps1
python save_editor_gui.py
```

`build.ps1` packages the Python sources plus the prebuilt hook files in `hook/`. End users do not need Python or .NET installed. The release archive includes:

- `save_editor_gui.py`, `save_format.py`, `profiles.py`, `live_editor.py`
- `hook/PgvzHook.cs`, `hook/PgvzHook.dll`, MonoMod RuntimeDetour/Utils and Mono.Cecil runtime DLLs
- `assets/pgvz-editor.ico`, `docs/icon-256.png`, `docs/Awake1mg-codesign.cer`
- `LICENSE`, `build.ps1`, `version_info.txt`, launcher batch file
- `tests/test_self_contained.py`, `tests/test_live_editor.py`

Third-party runtime notices are in `docs/THIRD-PARTY-NOTICES.txt`.

This is an unofficial fan tool, not affiliated with the game's developers or publishers.
