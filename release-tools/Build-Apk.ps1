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
# License texts come from one manifest shared by the build and the JVM tests.
$licenseManifest = "$repo/third-party/license-assets.txt"
if (!(Test-Path -LiteralPath $licenseManifest)) { throw "Missing license manifest: $licenseManifest" }
$licenseEntries = @()
$seenAssets = @{}
foreach ($line in Get-Content -LiteralPath $licenseManifest) {
    $trimmed = $line.Trim()
    if (!$trimmed -or $trimmed.StartsWith('#')) { continue }
    $parts = $trimmed -split "`t", 2
    if ($parts.Count -ne 2) { throw "Invalid license manifest line: $line" }
    $asset = $parts[0].Trim()
    $source = $parts[1].Trim()
    if (!$asset -or !$source) { throw "Invalid license manifest line: $line" }
    if ($seenAssets.ContainsKey($asset)) { throw "Duplicate license asset: $asset" }
    $seenAssets[$asset] = $true
    $sourcePath = Join-Path $repo $source
    if (!(Test-Path -LiteralPath $sourcePath)) { throw "Missing license source: $source" }
    if ((Get-Item -LiteralPath $sourcePath).Length -eq 0) { throw "Empty license source: $source" }
    Copy-Item -LiteralPath $sourcePath -Destination "$licenses/$asset"
    $licenseEntries += [pscustomobject]@{ Asset = $asset; Source = $sourcePath }
}
if ($licenseEntries.Count -eq 0) { throw "The license manifest is empty" }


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
$verifyExit = $LASTEXITCODE
if ($verifyExit -ne 0) { exit $verifyExit }
# Verify the final signed APK, not just the staging directory: every manifest
# entry must exist at the path the app reads and match its source bytes.
Add-Type -AssemblyName System.IO.Compression.FileSystem
$archive = [IO.Compression.ZipFile]::OpenRead((Resolve-Path -LiteralPath $apk).Path)
try {
    foreach ($entry in $licenseEntries) {
        $zipEntry = $archive.GetEntry("assets/licenses/$($entry.Asset)")
        if (!$zipEntry) { throw "License asset missing from APK: $($entry.Asset)" }
        if ($zipEntry.Length -le 0) { throw "Empty license asset in APK: $($entry.Asset)" }
        $stream = $zipEntry.Open()
        try {
            $sha = [Security.Cryptography.SHA256]::Create()
            try { $digest = $sha.ComputeHash($stream) } finally { $sha.Dispose() }
        }
        finally {
            $stream.Dispose()
        }
        $apkHash = ($digest | ForEach-Object { $_.ToString('x2') }) -join ''
        $sourceHash = (Get-FileHash -LiteralPath $entry.Source -Algorithm SHA256).Hash.ToLower()
        if ($apkHash -ne $sourceHash) { throw "License asset content mismatch: $($entry.Asset)" }
        Write-Host "verified license asset: $($entry.Asset) sha256=$apkHash"
    }
}
finally {
    $archive.Dispose()
}
exit 0
