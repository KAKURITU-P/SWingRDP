param(
    [Parameter(Mandatory)][string]$AndroidSdk,
    [Parameter(Mandatory)][string]$NativeLibrary,
    [Parameter(Mandatory)][string]$SignedRuntime,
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
$input = "$repo/app/src/main"
$lib = "$work/package/lib/arm64-v8a"
$licenses = "$work/package/assets/licenses"
New-Item -ItemType Directory -Force $lib,$licenses | Out-Null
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
$runtime = (Resolve-Path -LiteralPath $SignedRuntime).Path
$metadata = & "$tools/aapt2.exe" dump badging $runtime
if ($LASTEXITCODE -ne 0 -or !($metadata -match "name='dev\.swingrdp\.input\.runtime' versionCode='10' versionName='0\.3\.1'") -or
    ($metadata -match '^application-debuggable')) { throw 'Unsupported Runtime APK for the v0.3.1 Host' }
$signers = & "$tools/apksigner.bat" verify --min-sdk-version 33 --print-certs $runtime
if ($LASTEXITCODE -ne 0 -or !($signers -match 'Signer #1 certificate SHA-256 digest: 7fbd1083ef5ad508424999a40fc9991db2a4a995943f552e7db7629e86a7cc1d')) {
    throw 'Runtime is not signed with the WingRDP release certificate'
}
(Get-FileHash -Algorithm SHA256 -LiteralPath $runtime).Hash.ToLowerInvariant() |
    Set-Content -LiteralPath "$work/package/assets/runtime-release.sha256" -Encoding ascii


$gradleProject = (New-Item -ItemType Directory -Force "$work/gradle-host").FullName
Get-ChildItem -LiteralPath "$repo/release-tools/host-gradle" -File | Copy-Item -Destination $gradleProject
$manifest = [IO.File]::ReadAllText("$input/AndroidManifest.xml") -replace ' package="dev\.swingrdp\.app"', ''
[IO.File]::WriteAllText("$gradleProject/AndroidManifest.xml", $manifest)
$env:ANDROID_HOME = (Resolve-Path -LiteralPath $AndroidSdk).Path
$env:ANDROID_SDK_ROOT = $env:ANDROID_HOME
$env:GRADLE_USER_HOME = (Resolve-Path -LiteralPath (Join-Path $KotlinCache "../../..")).Path
$gradle = Get-ChildItem -LiteralPath "$env:GRADLE_USER_HOME/wrapper/dists/gradle-8.9-bin" -Recurse -File -Filter gradle.bat | Select-Object -First 1
if (!$gradle) { throw "Gradle 8.9 is required in the existing Android build cache" }
& $gradle.FullName -p $gradleProject --max-workers 3 :assembleRelease "-PswingHostSource=$input" "-PswingHostPackage=$work/package"
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
$unsigned = Get-ChildItem -LiteralPath "$gradleProject/build/outputs/apk/release" -Filter "*-release-unsigned.apk" -File | Select-Object -First 1
if (!$unsigned) { throw "Gradle did not create the unsigned Host APK" }
& "$tools/zipalign.exe" -f 4 $unsigned.FullName "$work/aligned.apk"
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
$apk = "$work/SWingRDP.apk"
& "$tools/apksigner.bat" sign --ks $SigningKeystore --ks-key-alias $KeyAlias --ks-pass "file:$SigningPasswordFile" --out $apk "$work/aligned.apk"
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
& "$tools/apksigner.bat" verify --verbose --print-certs $apk
exit $LASTEXITCODE
