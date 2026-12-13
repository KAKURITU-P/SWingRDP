param(
    [Parameter(Mandatory)][string]$AndroidSdk,
    [Parameter(Mandatory)][string]$OutputDirectory,
    [string]$CompatibilityFixture,
    [string]$DebugKeystore,
    [string]$ProductInputSources = (Join-Path $PSScriptRoot '../../app/src/main/java/dev/swingrdp/integration')
)

$ErrorActionPreference = 'Stop'
$out = (New-Item -ItemType Directory -Path $OutputDirectory).FullName
$sdk = (Resolve-Path -LiteralPath $AndroidSdk).Path
$android = Join-Path $sdk 'platforms/android-35/android.jar'
$tools = Join-Path $sdk 'build-tools/34.0.0'
New-Item -ItemType Directory -Path "$out/app", "$out/payload", "$out/dex", "$out/assets" | Out-Null

function Assert-ToolExit([string]$Step) {
    if ($LASTEXITCODE -ne 0) { throw "$Step failed ($LASTEXITCODE)." }
}

$appSources = @(Get-ChildItem "$PSScriptRoot/src" -Recurse -File -Filter '*.java' | Select-Object -ExpandProperty FullName)
$appSources += (Resolve-Path -LiteralPath (Join-Path $ProductInputSources 'InputFrames.java')).Path
$appSources += (Resolve-Path -LiteralPath (Join-Path $ProductInputSources 'InputDispatcher.java')).Path
$payloadSources = @(Get-ChildItem "$PSScriptRoot/payload" -Recurse -File -Filter '*.java' | Select-Object -ExpandProperty FullName)
& javac -encoding UTF-8 -classpath $android -d "$out/app" @appSources
Assert-ToolExit 'App compilation'
& javac -encoding UTF-8 -d "$out/payload" @payloadSources
Assert-ToolExit 'Payload compilation'
& jar --create --file "$out/app.jar" -C "$out/app" .
Assert-ToolExit 'App JAR packaging'
& jar --create --file "$out/payload.jar" -C "$out/payload" .
Assert-ToolExit 'Payload JAR packaging'
& "$tools/d8.bat" --min-api 33 --lib $android --output "$out/dex" "$out/app.jar"
Assert-ToolExit 'App DEX compilation'
& "$tools/d8.bat" --min-api 33 --lib $android --output "$out/assets" "$out/payload.jar"
Assert-ToolExit 'Payload DEX compilation'
Move-Item -LiteralPath "$out/assets/classes.dex" -Destination "$out/assets/probe-payload.dex"

$assets = @('-C', $out, 'assets/probe-payload.dex')
if ($CompatibilityFixture) {
    $fixture = (Resolve-Path -LiteralPath $CompatibilityFixture).Path
    $badging = & "$tools/aapt2.exe" dump badging $fixture
    Assert-ToolExit 'Fixture metadata inspection'
    $launcher = [regex]::Match(($badging -join "`n"), "(?m)^launchable-activity: name='([A-Za-z_][A-Za-z0-9_.$]+)'").Groups[1].Value
    if (!$launcher) { throw 'The compatibility fixture needs a declared launcher Activity.' }
    [IO.File]::WriteAllText("$out/assets/compatibility-fixture-entry.txt", $launcher)
    $zip = [IO.Compression.ZipFile]::OpenRead($fixture)
    try {
        $dex = $zip.GetEntry('classes.dex')
        if (!$dex -or $dex.Length -lt 1 -or $dex.Length -gt 1MB) { throw 'Expected a small primary DEX in the compatibility fixture.' }
        [IO.Compression.ZipFileExtensions]::ExtractToFile($dex, "$out/assets/compatibility-fixture.dex")
    } finally { $zip.Dispose() }
    $assets += @('-C', $out, 'assets/compatibility-fixture.dex', '-C', $out, 'assets/compatibility-fixture-entry.txt')
}

& "$tools/aapt2.exe" link -I $android --manifest "$PSScriptRoot/AndroidManifest.xml" -o "$out/base.apk"
Assert-ToolExit 'Manifest packaging'
& jar --update --file "$out/base.apk" -C "$out/dex" classes.dex @assets
Assert-ToolExit 'APK packaging'
& "$tools/zipalign.exe" -f 4 "$out/base.apk" "$out/isolated-runtime-probe.unsigned.apk"
Assert-ToolExit 'APK alignment'

if ($DebugKeystore) {
    $key = (Resolve-Path -LiteralPath $DebugKeystore).Path
    $apk = "$out/isolated-runtime-probe.apk"
    & "$tools/apksigner.bat" sign --ks $key --ks-key-alias androiddebugkey --ks-pass pass:android `
        --out $apk "$out/isolated-runtime-probe.unsigned.apk"
    Assert-ToolExit 'Signing with the Android debug keystore'
    & "$tools/apksigner.bat" verify --min-sdk-version 33 $apk
    Assert-ToolExit 'APK signature verification'
    Get-FileHash -Algorithm SHA256 -LiteralPath $apk
}
