param(
    [Parameter(Mandatory)][string]$AndroidSdk,
    [Parameter(Mandatory)][string]$SigningKeystore,
    [Parameter(Mandatory)][string]$SigningPasswordFile,
    [Parameter(Mandatory)][string]$WorkDirectory,
    [Parameter(Mandatory)][ValidatePattern('^[a-z][a-z0-9]*$')][string]$FixtureRun
)
$ErrorActionPreference = 'Stop'
$work = (New-Item -ItemType Directory -Force $WorkDirectory).FullName
$tool = Join-Path $AndroidSdk 'build-tools/34.0.0'
$android = Join-Path $AndroidSdk 'platforms/android-35/android.jar'
$fixture = (Resolve-Path "$PSScriptRoot/../app/src/test-guest-update").Path
foreach ($version in 1..3) {
    $part = (New-Item -ItemType Directory -Force "$work/v$version").FullName
    New-Item -ItemType Directory -Force "$part/classes","$part/dex" | Out-Null
    [IO.File]::WriteAllText("$part/FixtureVersion.java", @"
package dev.swingrdp.updatefixture;
final class FixtureVersion { static final int VALUE = $version; }
"@)
    & javac -encoding UTF-8 -classpath $android -d "$part/classes" "$fixture/UpdateFixtureActivity.java" "$part/FixtureVersion.java"
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
    & jar --create --file "$part/classes.jar" -C "$part/classes" .
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
    & "$tool/d8.bat" --min-api 33 --lib $android --output "$part/dex" "$part/classes.jar"
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
    $xml = [IO.File]::ReadAllText("$fixture/AndroidManifest.xml")
    [IO.File]::WriteAllText("$part/AndroidManifest.xml", $xml.Replace('package="dev.swingrdp.updatefixture"', ('package="dev.swingrdp.updatefixture.' + $FixtureRun + '"')))
    & "$tool/aapt2.exe" link -I $android --manifest "$part/AndroidManifest.xml" --min-sdk-version 33 --target-sdk-version 34 --version-code $version --version-name "$version.0" -o "$part/base.apk"
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
    & jar --update --file "$part/base.apk" -C "$part/dex" classes.dex
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
    & "$tool/zipalign.exe" -f 4 "$part/base.apk" "$part/aligned.apk"
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
    & "$tool/apksigner.bat" sign --ks $SigningKeystore --ks-key-alias swingrdp --ks-pass "file:$SigningPasswordFile" --out "$work/Guest-Update-v$version.apk" "$part/aligned.apk"
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
}
