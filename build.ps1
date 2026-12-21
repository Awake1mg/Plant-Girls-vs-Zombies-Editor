param(
    [string]$Python = "python",
    [string]$PyInstallerArgs = ""
)

$ErrorActionPreference = "Stop"
Set-Location -LiteralPath $PSScriptRoot
$root = $PSScriptRoot

if (-not (Test-Path -LiteralPath "assets\pgvz-editor.ico")) {
    throw "Missing assets\pgvz-editor.ico"
}
foreach ($hookFile in @("hook\PgvzHook.dll", "hook\MonoMod.RuntimeDetour.dll", "hook\MonoMod.Utils.dll", "hook\Mono.Cecil.dll")) {
    if (-not (Test-Path -LiteralPath $hookFile)) {
        throw "Missing $hookFile - rebuild the hook from hook\PgvzHook.cs first."
    }
}

$arguments = @(
    "-m", "PyInstaller",
    "--noconfirm", "--clean", "--onefile", "--windowed",
    # One-file builds broke in a locked-down temp directory; extract in the
    # writable working directory instead. The portable zip is the fallback.
    "--runtime-tmpdir", ".",
    "--name", "pgvz-editor",
    "--icon", (Join-Path $root "assets\pgvz-editor.ico"),
    # PyInstaller resolves relative --add-data paths from the spec folder
    # (build\), so pass absolute source paths here.
    "--add-data", "$root\assets;assets",
    "--add-data", "$root\hook;hook",
    "--version-file", (Join-Path $root "version_info.txt"),
    "--distpath", (Join-Path $root "dist"),
    "--workpath", (Join-Path $root "build\pyinstaller"),
    "--specpath", (Join-Path $root "build"),
    (Join-Path $root "save_editor_gui.py")
)

if ($PyInstallerArgs) {
    $extra = $PyInstallerArgs -split "\s+" | Where-Object { $_ }
    & $Python @($arguments + $extra)
} else {
    & $Python @arguments
}
if ($LASTEXITCODE -ne 0) {
    throw "PyInstaller failed with exit code $LASTEXITCODE"
}

Write-Host "Built: $PSScriptRoot\dist\pgvz-editor.exe"
