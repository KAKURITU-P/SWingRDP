param(
 [Parameter(Mandatory)][string]$AndroidSdk,
 [Parameter(Mandatory)][string]$DebugKeystore,
 [Parameter(Mandatory)][string]$WorkDirectory
)
$ErrorActionPreference='Stop'
$build=(New-Item -ItemType Directory -Force $WorkDirectory).FullName
$root=$PSScriptRoot
New-Item -ItemType Directory -Force "$build/classes","$build/dex" | Out-Null
$android=Join-Path $AndroidSdk 'platforms/android-35/android.jar'
$t=Join-Path $AndroidSdk 'build-tools/34.0.0'
javac -encoding UTF-8 -classpath $android -d "$build/classes" "$root/TestKeyboard.java"
if($LASTEXITCODE -ne 0){exit $LASTEXITCODE}
jar --create --file "$build/classes.jar" -C "$build/classes" .
& "$t/d8.bat" --min-api 33 --lib $android --output "$build/dex" "$build/classes.jar"
if($LASTEXITCODE -ne 0){exit $LASTEXITCODE}
& "$t/aapt2.exe" compile --dir "$root/res" -o "$build/resources.zip"
if($LASTEXITCODE -ne 0){exit $LASTEXITCODE}
& "$t/aapt2.exe" link -I $android --manifest "$root/AndroidManifest.xml" --min-sdk-version 33 --target-sdk-version 34 -o "$build/base.apk" "$build/resources.zip"
if($LASTEXITCODE -ne 0){exit $LASTEXITCODE}
jar --update --file "$build/base.apk" -C "$build/dex" classes.dex
& "$t/zipalign.exe" -f 4 "$build/base.apk" "$build/aligned.apk"
if($LASTEXITCODE -ne 0){exit $LASTEXITCODE}
& "$t/apksigner.bat" sign --ks $DebugKeystore --ks-key-alias androiddebugkey --ks-pass pass:android --out "$build/ime-probe.apk" "$build/aligned.apk"
if($LASTEXITCODE -ne 0){exit $LASTEXITCODE}
& "$t/apksigner.bat" verify "$build/ime-probe.apk"
exit $LASTEXITCODE