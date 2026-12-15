param(
    [Parameter(Mandatory)][string]$AndroidSdk,
    [Parameter(Mandatory)][string]$NativeLibrary,
    [Parameter(Mandatory)][string]$FreeRdpLibraries,
    [Parameter(Mandatory)][string]$SigningKeystore,
    # Names of environment variables, never the secrets themselves.
    [Parameter(Mandatory)][string]$StorePassEnv,
    [string]$KeyPassEnv,
    [string]$KsType = 'JKS',
    [Parameter(Mandatory)][string]$WorkDirectory,
    [Parameter(Mandatory)][string]$GradleUserHome,
    # Optional SigningCertificateLineage when a key rotation must be carried.
    [string]$Lineage,
    [string]$KeyAlias = 'wingrdp',
    [int]$RotationMinSdkVersion = 33
)
$ErrorActionPreference = 'Stop'
$repo = (Resolve-Path "$PSScriptRoot/..").Path
$work = (New-Item -ItemType Directory -Force $WorkDirectory).FullName
$tools = Join-Path $AndroidSdk 'build-tools/34.0.0'
$lib = "$work/package/lib/arm64-v8a"
$licenses = "$work/package/assets/licenses"
# The work directory is reused; stale notices from earlier builds must not ship.
if (Test-Path -LiteralPath $licenses) { Remove-Item -LiteralPath $licenses -Recurse -Force }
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
# Only notices for components shipped in the Host APK. The archived NEXTVM
# Input Runtime stays in the repository but is no longer distributed here.
$notices = @(
    'ANDROIDX-WINDOW-NOTICE.txt', 'Apache-2.0.txt', 'EdDSA-CC0-LICENSE.txt',
    'FreeRDP-LICENSE.txt', 'Kotlin-NOTICE.txt', 'OpenSSL-LICENSE.txt',
    'THIRD_PARTY_NOTICES.txt', 'WingRDP-Input-NOTICE.txt'
)
foreach ($name in $notices) {
    Copy-Item -LiteralPath "$repo/third-party/$name" -Destination $licenses
}
Copy-Item -LiteralPath "$repo/third-party/w2in/LICENSE" -Destination "$licenses/W2IN-LICENSE.txt"
Copy-Item -LiteralPath "$repo/third-party/w2in/NOTICE" -Destination "$licenses/W2IN-NOTICE.txt"
# The in-app license catalog reads these names from assets/licenses.
$requiredLicenseAssets = @(
    'SWingRDP-LICENSE', 'Apache-2.0.txt', 'ANDROIDX-WINDOW-NOTICE.txt',
    'EdDSA-CC0-LICENSE.txt', 'FreeRDP-LICENSE.txt', 'Kotlin-NOTICE.txt',
    'OpenSSL-LICENSE.txt', 'THIRD_PARTY_NOTICES.txt', 'W2IN-LICENSE.txt',
    'W2IN-NOTICE.txt', 'WingRDP-Input-NOTICE.txt'
)
foreach ($name in $requiredLicenseAssets) {
    if (!(Test-Path -LiteralPath "$licenses/$name")) { throw "Missing license asset: $name" }
}


$gradleOutput = (New-Item -ItemType Directory -Force "$work/gradle-host").FullName
$env:ANDROID_HOME = (Resolve-Path -LiteralPath $AndroidSdk).Path
$env:ANDROID_SDK_ROOT = $env:ANDROID_HOME
$env:GRADLE_USER_HOME = (Resolve-Path -LiteralPath $GradleUserHome).Path
$gradle = Get-ChildItem -LiteralPath "$env:GRADLE_USER_HOME/wrapper/dists/gradle-8.9-bin" -Recurse -File -Filter gradle.bat | Select-Object -First 1
if (!$gradle) { throw "Gradle 8.9 is required in the existing Android build cache" }
& $gradle.FullName -p $repo --max-workers 3 :host:assembleRelease "-PswingHostPackage=$work/package" "-PswingHostOutput=$gradleOutput"
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
$unsigned = Get-ChildItem -LiteralPath "$gradleOutput/outputs/apk/release" -Filter "*-release-unsigned.apk" -File | Select-Object -First 1
if (!$unsigned) { throw "Gradle did not create the unsigned Host APK" }
& "$tools/zipalign.exe" -f 4 $unsigned.FullName "$work/aligned.apk"
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
$apk = "$work/SWingRDP.apk"
$signArgs = @(
    'sign', '--ks', $SigningKeystore, '--ks-type', $KsType,
    '--ks-key-alias', $KeyAlias, '--ks-pass', "env:$StorePassEnv"
)
if ($KeyPassEnv) { $signArgs += @('--key-pass', "env:$KeyPassEnv") }
if ($Lineage) {
    # minSdk 33 supports APK Signature Scheme v3, so the rotated signer alone is
    # enough; the oldest lineage signer is only needed for v1/v2.
    $signArgs += @(
        '--lineage', $Lineage, '--rotation-min-sdk-version', "$RotationMinSdkVersion",
        '--v1-signing-enabled', 'false', '--v2-signing-enabled', 'false'
    )
}
$signArgs += @('--out', $apk, "$work/aligned.apk")
& "$tools/apksigner.bat" @signArgs
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
& "$tools/apksigner.bat" verify --min-sdk-version 33 --verbose --print-certs $apk
exit $LASTEXITCODE
