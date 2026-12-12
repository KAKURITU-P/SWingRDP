param(
    [Parameter(Mandatory)][string]$AndroidSdk,
    [Parameter(Mandatory)][string]$WorkDirectory,
    [Parameter(Mandatory)][string]$WingRdpCheckout,
    [Parameter(Mandatory)][string]$NativeLibrary,
    [Parameter(Mandatory)][string]$DebugKeystore
)
$ErrorActionPreference = 'Stop'
$expectedRevision = 'f2656aa0c01b873eceffe755f3270c03134f9019'
if ((git -C $WingRdpCheckout rev-parse HEAD) -ne $expectedRevision) { throw 'Unexpected WingRDP revision' }
$tools = Join-Path $AndroidSdk 'build-tools\34.0.0'
$androidJar = Join-Path $AndroidSdk 'platforms\android-35\android.jar'
$work = $WorkDirectory
New-Item -ItemType Directory -Force -Path "$work\classes","$work\dex","$work\package\lib\arm64-v8a","$work\package\assets\licenses" | Out-Null
$classes = Get-ChildItem -LiteralPath "$PSScriptRoot\src\main\java" -Recurse -Filter '*.java' | Select-Object -ExpandProperty FullName
& "$env:JAVA_HOME\bin\javac.exe" -encoding UTF-8 -classpath $androidJar -d "$work\classes" $classes
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
& "$env:JAVA_HOME\bin\jar.exe" --create --file "$work\classes.jar" -C "$work\classes" .
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
& "$tools\d8.bat" --min-api 33 --lib $androidJar --output "$work\dex" "$work\classes.jar"
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
& "$tools\aapt2.exe" link -I $androidJar --manifest "$PSScriptRoot\src\main\AndroidManifest.xml" --min-sdk-version 33 --target-sdk-version 34 --version-code 1 --version-name 0.3-probe -o "$work\base.apk"
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
$binaryDirectory = "$WingRdpCheckout\main-client\src\main\jniLibs\arm64-v8a"
foreach ($name in 'libfreerdp3.so','libfreerdp-client3.so','libwinpr3.so') {
    Copy-Item -LiteralPath (Join-Path $binaryDirectory $name) -Destination "$work\package\lib\arm64-v8a"
}
Copy-Item -LiteralPath $NativeLibrary -Destination "$work\package\lib\arm64-v8a\libwingrdp.so"
Copy-Item -LiteralPath "$WingRdpCheckout\LICENSE" -Destination "$work\package\assets\licenses\WingRDP-LICENSE"
Copy-Item -LiteralPath "$WingRdpCheckout\THIRD_PARTY_NOTICES.md" -Destination "$work\package\assets\licenses\"
Get-ChildItem -LiteralPath "$WingRdpCheckout\main-client\src\main\assets\third_party" -File | Copy-Item -Destination "$work\package\assets\licenses"
& "$env:JAVA_HOME\bin\jar.exe" --update --file "$work\base.apk" -C "$work\dex" classes.dex -C "$work\package" lib -C "$work\package" assets
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
& "$tools\zipalign.exe" -f 4 "$work\base.apk" "$work\aligned.apk"
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
& "$tools\apksigner.bat" sign --ks $DebugKeystore --ks-key-alias androiddebugkey --ks-pass pass:android --out "$work\phase3-host-debug.apk" "$work\aligned.apk"
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
& "$tools\apksigner.bat" verify "$work\phase3-host-debug.apk"
exit $LASTEXITCODE
