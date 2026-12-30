param(
    [string]$SdkRoot = "D:\android-sdk",
    [string]$SigningProperties = "D:\pgvz\android-signing\signing.properties",
    [switch]$Unsigned
)

# Builds the pure-framework Android editor (no Gradle/AndroidX required).
# Requires: Android SDK platform 35, build-tools 35.0.1, JDK 17+ (javac/jar/java).
$ErrorActionPreference = "Stop"
$root = $PSScriptRoot
$version = (Get-Content -LiteralPath (Join-Path $root "..\VERSION") -Raw).Trim()
if ($version -notmatch '^(\d+)\.(\d+)\.(\d+)$src = Join-Path $root "app\src\main"
$build = Join-Path $root "build"
$dist = Join-Path $root "dist"
$bt = Join-Path $SdkRoot "build-tools\35.0.1"
$androidJar = Join-Path $SdkRoot "platforms\android-35\android.jar"

foreach ($required in @(
    (Join-Path $bt "aapt2.exe"),
    (Join-Path $bt "zipalign.exe"),
    (Join-Path $bt "lib\d8.jar"),
    (Join-Path $bt "lib\apksigner.jar"),
    $androidJar
)) {
    if (-not (Test-Path -LiteralPath $required)) {
        throw "Missing Android SDK file: $required. Install platforms;android-35 and build-tools;35.0.1."
    }
}

function Invoke-Checked {
    param([string]$Exe, [string[]]$Arguments, [string]$Label)
    & $Exe @Arguments
    if ($LASTEXITCODE -ne 0) { throw "$Label failed with exit code $LASTEXITCODE" }
}

if (Test-Path -LiteralPath $build) { Remove-Item -LiteralPath $build -Recurse -Force }
foreach ($dir in "compiled", "gen", "classes\src", "dex", "out") {
    New-Item -ItemType Directory -Force -Path (Join-Path $build $dir) | Out-Null
}
New-Item -ItemType Directory -Force -Path $dist | Out-Null

# 1. Compile resources and generate R.java.
Invoke-Checked (Join-Path $bt "aapt2.exe") @(
    "compile", "--dir", (Join-Path $src "res"), "-o", (Join-Path $build "compiled\res.zip")
) "aapt2 compile"
Invoke-Checked (Join-Path $bt "aapt2.exe") @(
    "link", "-o", (Join-Path $build "out\base-unsigned.apk"),
    "-I", $androidJar, "--manifest", (Join-Path $src "AndroidManifest.xml"),
    "--java", (Join-Path $build "gen"),
    "--min-sdk-version", "24", "--target-sdk-version", "35",
    "--version-code", "$versionCode", "--version-name", $version,
    "--auto-add-overlay", (Join-Path $build "compiled\res.zip")
) "aapt2 link"

# 2. Compile Java against the Android framework, then dex it.
$java = (Get-Command javac.exe -ErrorAction Stop).Source
$jar = (Get-Command jar.exe -ErrorAction Stop).Source
$javaExe = (Get-Command java.exe -ErrorAction Stop).Source
$classesDir = Join-Path $build "classes\src"
$classesJar = Join-Path $build "dex\classes.jar"
$dexDir = Join-Path $build "dex"
$sources = @(
    (Join-Path $build "gen\com\awake1mg\pgvz\R.java"),
    (Join-Path $src "java\com\awake1mg\pgvz\LiveBridge.java"),
    (Join-Path $src "java\com\awake1mg\pgvz\FloatingModService.java"),
    (Join-Path $src "java\com\awake1mg\pgvz\SaveFormat.java"),
    (Join-Path $src "java\com\awake1mg\pgvz\MainActivity.java")
)
$javacArgs = @(
    "-encoding", "UTF-8", "-source", "8", "-target", "8", "-Xlint:-options",
    "-bootclasspath", $androidJar, "-classpath", $androidJar, "-d", $classesDir
) + $sources
Invoke-Checked $java $javacArgs "javac"
Invoke-Checked $jar @("cf", $classesJar, "-C", $classesDir, ".") "jar"
Invoke-Checked $javaExe @(
    "-cp", (Join-Path $bt "lib\d8.jar"), "com.android.tools.r8.D8",
    "--release", "--lib", $androidJar, "--min-api", "24", "--output", $dexDir, $classesJar
) "d8"

# 3. Put classes.dex into the resource APK and 4-byte align it.
$unaligned = Join-Path $build "out\unaligned-with-dex.apk"
$aligned = Join-Path $build "out\aligned.apk"
Copy-Item -LiteralPath (Join-Path $build "out\base-unsigned.apk") -Destination $unaligned
Invoke-Checked $jar @("uf", $unaligned, "-C", $dexDir, "classes.dex") "jar update"
Invoke-Checked (Join-Path $bt "zipalign.exe") @("-f", "4", $unaligned, $aligned) "zipalign"

# 4. Sign with the release key (or keep the aligned APK unsigned for local tests).
$outApk = Join-Path $dist "pgvz-editor-android-$version.apk"
if ($Unsigned) {
    Copy-Item -LiteralPath $aligned -Destination $outApk -Force
} else {
    if (-not (Test-Path -LiteralPath $SigningProperties)) {
        throw "Missing Android signing properties: $SigningProperties. Pass -Unsigned for a test build."
    }
    $props = @{}
    Get-Content -LiteralPath $SigningProperties | ForEach-Object {
        if ($_ -match '^([^=]+)=(.*)$') { $props[$matches[1]] = $matches[2] }
    }
    Invoke-Checked $javaExe @(
        "-jar", (Join-Path $bt "lib\apksigner.jar"), "sign",
        "--ks", $props.storeFile, "--ks-type", $props.storeType,
        "--ks-key-alias", $props.keyAlias,
        "--ks-pass", ("pass:" + $props.storePassword),
        "--key-pass", ("pass:" + $props.keyPassword),
        "--v1-signing-enabled", "true", "--v2-signing-enabled", "true",
        "--v3-signing-enabled", "true", "--v4-signing-enabled", "false",
        "--out", $outApk, $aligned
    ) "apksigner sign"
}
Write-Host "Built: $outApk"
Get-Item -LiteralPath $outApk | Select-Object Length, Name | Format-List
Get-FileHash -LiteralPath $outApk -Algorithm SHA256 | Select-Object Hash | Format-List
) {
    throw "Invalid project VERSION '$version'; expected major.minor.patch."
}
$versionCode = ([int]$matches[1] * 10000) + ([int]$matches[2] * 100) + [int]$matches[3]
$src = Join-Path $root "app\src\main"
$build = Join-Path $root "build"
$dist = Join-Path $root "dist"
$bt = Join-Path $SdkRoot "build-tools\35.0.1"
$androidJar = Join-Path $SdkRoot "platforms\android-35\android.jar"

foreach ($required in @(
    (Join-Path $bt "aapt2.exe"),
    (Join-Path $bt "zipalign.exe"),
    (Join-Path $bt "lib\d8.jar"),
    (Join-Path $bt "lib\apksigner.jar"),
    $androidJar
)) {
    if (-not (Test-Path -LiteralPath $required)) {
        throw "Missing Android SDK file: $required. Install platforms;android-35 and build-tools;35.0.1."
    }
}

function Invoke-Checked {
    param([string]$Exe, [string[]]$Arguments, [string]$Label)
    & $Exe @Arguments
    if ($LASTEXITCODE -ne 0) { throw "$Label failed with exit code $LASTEXITCODE" }
}

if (Test-Path -LiteralPath $build) { Remove-Item -LiteralPath $build -Recurse -Force }
foreach ($dir in "compiled", "gen", "classes\src", "dex", "out") {
    New-Item -ItemType Directory -Force -Path (Join-Path $build $dir) | Out-Null
}
New-Item -ItemType Directory -Force -Path $dist | Out-Null

# 1. Compile resources and generate R.java.
Invoke-Checked (Join-Path $bt "aapt2.exe") @(
    "compile", "--dir", (Join-Path $src "res"), "-o", (Join-Path $build "compiled\res.zip")
) "aapt2 compile"
Invoke-Checked (Join-Path $bt "aapt2.exe") @(
    "link", "-o", (Join-Path $build "out\base-unsigned.apk"),
    "-I", $androidJar, "--manifest", (Join-Path $src "AndroidManifest.xml"),
    "--java", (Join-Path $build "gen"),
    "--min-sdk-version", "24", "--target-sdk-version", "35",
    "--version-code", "3", "--version-name", "0.0.3",
    "--auto-add-overlay", (Join-Path $build "compiled\res.zip")
) "aapt2 link"

# 2. Compile Java against the Android framework, then dex it.
$java = (Get-Command javac.exe -ErrorAction Stop).Source
$jar = (Get-Command jar.exe -ErrorAction Stop).Source
$javaExe = (Get-Command java.exe -ErrorAction Stop).Source
$classesDir = Join-Path $build "classes\src"
$classesJar = Join-Path $build "dex\classes.jar"
$dexDir = Join-Path $build "dex"
$sources = @(
    (Join-Path $build "gen\com\awake1mg\pgvz\R.java"),
    (Join-Path $src "java\com\awake1mg\pgvz\LiveBridge.java"),
    (Join-Path $src "java\com\awake1mg\pgvz\FloatingModService.java"),
    (Join-Path $src "java\com\awake1mg\pgvz\SaveFormat.java"),
    (Join-Path $src "java\com\awake1mg\pgvz\MainActivity.java")
)
$javacArgs = @(
    "-encoding", "UTF-8", "-source", "8", "-target", "8", "-Xlint:-options",
    "-bootclasspath", $androidJar, "-classpath", $androidJar, "-d", $classesDir
) + $sources
Invoke-Checked $java $javacArgs "javac"
Invoke-Checked $jar @("cf", $classesJar, "-C", $classesDir, ".") "jar"
Invoke-Checked $javaExe @(
    "-cp", (Join-Path $bt "lib\d8.jar"), "com.android.tools.r8.D8",
    "--release", "--lib", $androidJar, "--min-api", "24", "--output", $dexDir, $classesJar
) "d8"

# 3. Put classes.dex into the resource APK and 4-byte align it.
$unaligned = Join-Path $build "out\unaligned-with-dex.apk"
$aligned = Join-Path $build "out\aligned.apk"
Copy-Item -LiteralPath (Join-Path $build "out\base-unsigned.apk") -Destination $unaligned
Invoke-Checked $jar @("uf", $unaligned, "-C", $dexDir, "classes.dex") "jar update"
Invoke-Checked (Join-Path $bt "zipalign.exe") @("-f", "4", $unaligned, $aligned) "zipalign"

# 4. Sign with the release key (or keep the aligned APK unsigned for local tests).
$outApk = Join-Path $dist "pgvz-editor-android-0.0.3.apk"
if ($Unsigned) {
    Copy-Item -LiteralPath $aligned -Destination $outApk -Force
} else {
    if (-not (Test-Path -LiteralPath $SigningProperties)) {
        throw "Missing Android signing properties: $SigningProperties. Pass -Unsigned for a test build."
    }
    $props = @{}
    Get-Content -LiteralPath $SigningProperties | ForEach-Object {
        if ($_ -match '^([^=]+)=(.*)$') { $props[$matches[1]] = $matches[2] }
    }
    Invoke-Checked $javaExe @(
        "-jar", (Join-Path $bt "lib\apksigner.jar"), "sign",
        "--ks", $props.storeFile, "--ks-type", $props.storeType,
        "--ks-key-alias", $props.keyAlias,
        "--ks-pass", ("pass:" + $props.storePassword),
        "--key-pass", ("pass:" + $props.keyPassword),
        "--v1-signing-enabled", "true", "--v2-signing-enabled", "true",
        "--v3-signing-enabled", "true", "--v4-signing-enabled", "false",
        "--out", $outApk, $aligned
    ) "apksigner sign"
}
Write-Host "Built: $outApk"
Get-Item -LiteralPath $outApk | Select-Object Length, Name | Format-List
Get-FileHash -LiteralPath $outApk -Algorithm SHA256 | Select-Object Hash | Format-List
