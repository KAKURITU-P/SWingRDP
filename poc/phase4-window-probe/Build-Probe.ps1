param(
 [Parameter(Mandatory)][string]$AndroidSdk,
 [Parameter(Mandatory)][string]$DebugKeystore
)
$ErrorActionPreference='Stop'
$androidJar=Join-Path $AndroidSdk 'platforms\android-35\android.jar'
$tools=Join-Path $AndroidSdk 'build-tools\34.0.0'
$work=Join-Path $PSScriptRoot '..\..\.git\phase4\window-build\manual'
$output=Join-Path $PSScriptRoot '..\..\.git\phase4\window-build\apk'
New-Item -ItemType Directory -Force -Path "$work\classes","$work\dex",$output | Out-Null
$manifest=Get-Content -LiteralPath "$PSScriptRoot\src\main\AndroidManifest.xml" -Raw
$manifest.Replace('<manifest ','<manifest package="dev.swingrdp.phase4.windows" ') | Set-Content -LiteralPath "$work\AndroidManifest.xml" -Encoding utf8
$files=Get-ChildItem -LiteralPath "$PSScriptRoot\src\main\java" -Recurse -Filter '*.java' | Select-Object -ExpandProperty FullName
& "$env:JAVA_HOME\bin\javac.exe" -encoding UTF-8 -classpath $androidJar -d "$work\classes" $files
if($LASTEXITCODE -ne 0){exit $LASTEXITCODE}
& "$env:JAVA_HOME\bin\jar.exe" --create --file "$work\classes.jar" -C "$work\classes" .
if($LASTEXITCODE -ne 0){exit $LASTEXITCODE}
& "$tools\d8.bat" --min-api 33 --lib $androidJar --output "$work\dex" "$work\classes.jar"
if($LASTEXITCODE -ne 0){exit $LASTEXITCODE}
& "$tools\aapt2.exe" link -I $androidJar --manifest "$work\AndroidManifest.xml" --min-sdk-version 33 --target-sdk-version 34 -o "$work\base.apk"
if($LASTEXITCODE -ne 0){exit $LASTEXITCODE}
& "$env:JAVA_HOME\bin\jar.exe" --update --file "$work\base.apk" -C "$work\dex" classes.dex
if($LASTEXITCODE -ne 0){exit $LASTEXITCODE}
& "$tools\zipalign.exe" -f 4 "$work\base.apk" "$work\aligned.apk"
if($LASTEXITCODE -ne 0){exit $LASTEXITCODE}
& "$tools\apksigner.bat" sign --ks $DebugKeystore --ks-key-alias androiddebugkey --ks-pass pass:android --out "$work\signed.apk" "$work\aligned.apk"
if($LASTEXITCODE -ne 0){exit $LASTEXITCODE}
& "$tools\apksigner.bat" verify "$work\signed.apk"
if($LASTEXITCODE -ne 0){exit $LASTEXITCODE}
Copy-Item -LiteralPath "$work\signed.apk" -Destination "$output\host-debug.apk"
Get-Item "$output\host-debug.apk" | Select-Object Length
