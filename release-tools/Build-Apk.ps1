param(
    [Parameter(Mandatory)][string]$AndroidSdk,
    [Parameter(Mandatory)][string]$NativeLibrary,
    [Parameter(Mandatory)][string]$FreeRdpLibraries,
    [Parameter(Mandatory)][string]$SigningKeystore,
    [Parameter(Mandatory)][string]$SigningPasswordFile,
    [Parameter(Mandatory)][string]$WorkDirectory,
    [string]$KeyAlias = 'swingrdp'
)
$ErrorActionPreference = 'Stop'
$repo = (Resolve-Path "$PSScriptRoot/..").Path
$work = (New-Item -ItemType Directory -Force $WorkDirectory).FullName
$tools = Join-Path $AndroidSdk 'build-tools/34.0.0'
$android = Join-Path $AndroidSdk 'platforms/android-35/android.jar'
$input = "$repo/app/src/main"
$lib = "$work/package/lib/arm64-v8a"
$licenses = "$work/package/assets/licenses"
New-Item -ItemType Directory -Force "$work/classes","$work/dex",$lib,$licenses | Out-Null
$sums = @{
    'libfreerdp-client3.so' = 'd816d2b10b33108bd57ffdca4865fa07d34642ea5cda62daed9fa41f7251e672'
    'libfreerdp3.so' = 'f59b98e97c8a7b8ebb3eb689edda93133ffd17f3c734ba07bd5d5f3093e8221a'
    'libwinpr3.so' = '8b453fcee5e34b58634aca6021c06548761bff8c0f1db2b31aa66092d76d0245'
}
foreach ($name in $sums.Keys) {
    $file = Join-Path $FreeRdpLibraries $name
    if ((Get-FileHash -LiteralPath $file).Hash -ne $sums[$name]) { throw "Unexpected FreeRDP dependency: $name" }
    Copy-Item -LiteralPath $file -Destination $lib
}
Copy-Item -LiteralPath $NativeLibrary -Destination "$lib/libwingrdp.so"
Copy-Item -LiteralPath "$repo/LICENSE" -Destination "$licenses/SWingRDP-LICENSE"
Get-ChildItem -LiteralPath "$repo/third-party" -File | Copy-Item -Destination $licenses

$sources = Get-ChildItem -LiteralPath "$input/java" -Recurse -Filter '*.java' | Select-Object -ExpandProperty FullName
& "$env:JAVA_HOME/bin/javac.exe" -encoding UTF-8 -classpath $android -d "$work/classes" $sources
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
& "$env:JAVA_HOME/bin/jar.exe" --create --file "$work/classes.jar" -C "$work/classes" .
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
& "$tools/d8.bat" --release --min-api 33 --lib $android --output "$work/dex" "$work/classes.jar"
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
& "$tools/aapt2.exe" link -I $android --manifest "$input/AndroidManifest.xml" --min-sdk-version 33 --target-sdk-version 34 --version-code 1 --version-name 0.1.0 -o "$work/base.apk"
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
& "$env:JAVA_HOME/bin/jar.exe" --update --file "$work/base.apk" -C "$work/dex" classes.dex -C "$work/package" lib -C "$work/package" assets
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
& "$tools/zipalign.exe" -f 4 "$work/base.apk" "$work/aligned.apk"
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
$apk = "$work/SWingRDP-v0.1.0-arm64-v8a.apk"
& "$tools/apksigner.bat" sign --ks $SigningKeystore --ks-key-alias $KeyAlias --ks-pass "file:$SigningPasswordFile" --out $apk "$work/aligned.apk"
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
& "$tools/apksigner.bat" verify --verbose --print-certs $apk
exit $LASTEXITCODE
