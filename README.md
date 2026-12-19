# Plant Girls vs. Zombies Save Editor

<p align="center">
  <img src="docs/icon-256.png" width="128" alt="pgvz-editor icon">
</p>

**pgvz-editor v0.0.1** · A portable Windows save editor for **植物娘大战僵尸 (Plants Girls vs. Zombies) 1.3.1**.

The profile format was reconstructed from the shipped `Lawn.dll` and its Portable PDB — not guessed. The editor validates the entire v16 profile, changes only documented fields, and reads the file back after every write.

## Download

Download from [Releases](https://github.com/Awake1mg/Plant-Girls-vs-Zombies-Save-Editor/releases/tag/v0.0.1):

- **`pgvz-editor.exe`** — single-file Windows executable, no Python installation needed. Includes the custom icon and Windows version resource `0.0.1.0`.
- **`pgvz-editor-windows-x64.zip`** — portable-folder build; extract and run `pgvz-editor.exe` inside. Use this variant if a restricted TEMP directory prevents single-file extraction.

Place the EXE in a writable folder. Backups and exported saves default to `backups\` and `exports\` next to the EXE.

## Features

- Edit coins, adventure level, adventure clears, zombies killed, lifetime coins spent.
- Toggle minigame / puzzle / survival entry unlocks and hard-adventure flag.
- Adjust minigame unlock counters (max 20), Vasebreaker and I, Zombie counters (max 10).
- Discover all 49 plant almanac entries with one click.
- Rename the player with correct UTF-16LE length handling.
- Validate all other data and preserve it byte-for-byte: 200 challenge records, 80 purchases, 5 card groups, 200 garden slots, achievements, online records.

## Three explicit save paths

### Create a separate slot (recommended)

Creates the next free `userN.dat`, assigns a new slot ID, unique name and use sequence, backs up `users.dat` + every existing slot, and registers the new ID. Existing profile files are not changed.

### Directly overwrite the loaded save (opt-in)

Footer button **“直接覆盖原档…”** overwrites the loaded, registered `userN.dat` only after:

1. validating all inputs and listing every changed field in a confirmation dialog;
2. refusing non-live copies/backups, stale editor state, renames and a running `Lawn.exe`;
3. writing the old slot, `users.dat`, and `overwrite.json` (before/after SHA-256) into `backups\<timestamp>\`;
4. atomically replacing the slot and fully parsing it again.

Restore by exiting the game and copying the backed-up `userN.dat` back into the game's `userdata` folder. Renaming is intentionally available only through the separate-slot path.

### Export a standalone copy

Writes only the selected destination `.dat`; it does not touch the game directory, `users.dat`, or the source save.

## Supported data

- `%APPDATA%\ZBC\PlantGirlsVsZombies\docs\userdata\userN.dat`, version 16.
- Related index `users.dat` (old `Sexy.Buffer` string + 555 check) for separate-slot registration.
- In-progress board saves (`game1_*.dat`) and the unregistered legacy v2 `user3.dat` are deliberately rejected.

Limits enforced by the editor follow game code: coins `0..999999` (AddCoins clamp), adventure level `1..50`, minigame unlocked `0..20` and `<= unlockable`, Vasebreaker/I-Zombie counters `0..10`.

This is an unofficial fan tool and is not affiliated with the game's developers or publishers.

## Run from source

Requires Python 3.10+ with Tkinter. The application itself uses only the standard library.

```powershell
python save_editor_gui.py
```

Build the EXE with PyInstaller:

```powershell
python -m pip install pyinstaller
.\build.ps1 -Python python
```

Generated artifacts go to `dist\`; temporary build files are ignored by git.

## Tests

The public tests build a synthetic version-16 profile at runtime, so no personal save data is included:

```powershell
python -m unittest discover -s tests -v
```

They cover a complete parse/roundtrip, validation boundaries, name resizing, independent-slot creation, explicit overwrite with backup, guard paths, and byte-for-byte preservation of unrelated data. The private development suite additionally exercised the real local save snapshot and GUI actions.

## Safety notes

- Editing level, clears or unlock counters writes the stored values; it does not replay rewards or populate achievements/high scores.
- Direct overwrite does not alter the player name (use a separate slot for renaming).
- Always close the game before game-directory writes; the GUI blocks when it detects `Lawn.exe`.

## License

[MIT](LICENSE)
