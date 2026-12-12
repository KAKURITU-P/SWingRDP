param(
    [Parameter(Mandatory)][string]$AndroidSdk,
    [Parameter(Mandatory)][string]$NativeLibrary,
    [Parameter(Mandatory)][string]$FreeRdpLibraries,
    [Parameter(Mandatory)][string]$SigningKeystore,
    [Parameter(Mandatory)][string]$SigningPasswordFile,
    [Parameter(Mandatory)][string]$WorkDirectory,
    [Parameter(Mandatory)][string]$KotlinCache,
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
New-Item -ItemType Directory -Force "$work/classes","$work/kotlin","$work/generated","$work/dex",$lib,$licenses | Out-Null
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

function KotlinJar([string]$group, [string]$artifact, [string]$version) {
    $base = Join-Path $KotlinCache "$group/$artifact/$version"
    $jar = Get-ChildItem -LiteralPath $base -Recurse -File -Filter "$artifact-$version.jar" | Select-Object -First 1
    if (-not $jar) { throw "Missing Kotlin artifact: $artifact $version" }
    $jar.FullName
}
$compilerStdlib = KotlinJar org.jetbrains.kotlin kotlin-stdlib 2.0.21
$stdlib = KotlinJar org.jetbrains.kotlin kotlin-stdlib 1.9.23
$annotations = KotlinJar org.jetbrains annotations 13.0
$compiler = @(
    (KotlinJar org.jetbrains.kotlin kotlin-compiler-embeddable 2.0.21)
    $compilerStdlib
    (KotlinJar org.jetbrains.kotlin kotlin-script-runtime 2.0.21)
    (KotlinJar org.jetbrains.kotlin kotlin-reflect 1.6.10)
    (KotlinJar org.jetbrains.kotlin kotlin-daemon-embeddable 2.0.21)
    (KotlinJar org.jetbrains.intellij.deps trove4j 1.0.20200330)
    (KotlinJar org.jetbrains.kotlinx kotlinx-coroutines-core-jvm 1.6.4)
    $annotations
) -join ';'

& "$tools/aapt2.exe" compile --dir "$input/res" -o "$work/resources.zip"
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
& "$tools/aapt2.exe" link -I $android --manifest "$input/AndroidManifest.xml" --java "$work/generated" --min-sdk-version 33 --target-sdk-version 34 --version-code 2 --version-name 0.1.1-preview -o "$work/base.apk" "$work/resources.zip"
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
$sources = Get-ChildItem -LiteralPath "$input/java","$work/generated" -Recurse -Filter '*.java' | Select-Object -ExpandProperty FullName
& "$env:JAVA_HOME/bin/javac.exe" -encoding UTF-8 -classpath $android -d "$work/classes" $sources
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
$kotlin = Get-ChildItem -LiteralPath "$input/kotlin" -Recurse -Filter '*.kt' | Select-Object -ExpandProperty FullName
& "$env:JAVA_HOME/bin/java.exe" -cp $compiler org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-reflect -no-stdlib -language-version 1.9 -api-version 1.9 -jvm-target 17 -classpath "$android;$stdlib;$annotations;$work/classes" -d "$work/kotlin" $kotlin
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
& "$env:JAVA_HOME/bin/jar.exe" --create --file "$work/classes.jar" -C "$work/classes" . -C "$work/kotlin" .
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
& "$tools/d8.bat" --release --min-api 33 --lib $android --output "$work/dex" "$work/classes.jar" $stdlib
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
& "$env:JAVA_HOME/bin/jar.exe" --update --file "$work/base.apk" -C "$work/dex" . -C "$work/package" lib -C "$work/package" assets
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

& "$tools/zipalign.exe" -f 4 "$work/base.apk" "$work/aligned.apk"
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
$apk = "$work/SWingRDP-v0.1.1-preview-arm64-v8a.apk"
& "$tools/apksigner.bat" sign --ks $SigningKeystore --ks-key-alias $KeyAlias --ks-pass "file:$SigningPasswordFile" --out $apk "$work/aligned.apk"
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
& "$tools/apksigner.bat" verify --verbose --print-certs $apk
exit $LASTEXITCODE
