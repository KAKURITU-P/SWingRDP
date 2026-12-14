[CmdletBinding(DefaultParameterSetName = 'Runtime')]
param(
    [Parameter(Mandatory)][string]$ApkSigner,
    [Parameter(Mandatory, ParameterSetName = 'Runtime')][string]$UnsignedRuntime,
    [Parameter(Mandatory, ParameterSetName = 'Pair')][string]$UnsignedHost,
    [Parameter(Mandatory, ParameterSetName = 'Pair')][string]$SignedRuntime,
    [Parameter(Mandatory)][string]$Lineage,
    [Parameter(Mandatory)][string]$PreviousKeystore,
    [Parameter(Mandatory)][string]$PreviousAlias,
    [Parameter(Mandatory)][string]$CurrentKeystore,
    [Parameter(Mandatory)][string]$CurrentAlias,
    [Parameter(Mandatory)][string]$OutputDirectory
)
$ErrorActionPreference = 'Stop'
foreach ($name in @('SWINGRDP_PREVIOUS_STOREPASS', 'SWINGRDP_CURRENT_STOREPASS')) {
    if (![Environment]::GetEnvironmentVariable($name, 'Process')) {
        throw "Set $name in the calling process before signing."
    }
}
$old = @('--ks', $PreviousKeystore, '--ks-key-alias', $PreviousAlias, '--ks-pass', 'env:SWINGRDP_PREVIOUS_STOREPASS')
$new = @('--ks', $CurrentKeystore, '--ks-key-alias', $CurrentAlias, '--ks-pass', 'env:SWINGRDP_CURRENT_STOREPASS')
if ($env:SWINGRDP_CURRENT_KEYPASS) { $new += @('--key-pass', 'env:SWINGRDP_CURRENT_KEYPASS') }
if ($env:SWINGRDP_PREVIOUS_KEYPASS) { $old += @('--key-pass', 'env:SWINGRDP_PREVIOUS_KEYPASS') }
$dir = (New-Item -ItemType Directory -Force -Path $OutputDirectory).FullName
$expectedSigner = '7fbd1083ef5ad508424999a40fc9991db2a4a995943f552e7db7629e86a7cc1d'

function Confirm-ReleaseSigner($file) {
    $verification = & $ApkSigner verify --min-sdk-version 33 --print-certs $file
    if ($LASTEXITCODE -ne 0 -or !($verification | Select-String "^Signer #1 certificate SHA-256 digest: $expectedSigner$")) {
        throw "Unexpected APK signer: $file"
    }
}
function Sign-ReleaseApk($source, $destination) {
    & $ApkSigner sign @old --next-signer @new --lineage $Lineage --rotation-min-sdk-version 33 --out $destination $source
    if ($LASTEXITCODE -ne 0) { throw "APK signing failed: $destination" }
    Confirm-ReleaseSigner $destination
}

$runtime = Join-Path $dir 'SWingRDP.InputRuntime.apk'
if ($PSCmdlet.ParameterSetName -eq 'Runtime') {
    Sign-ReleaseApk $UnsignedRuntime $runtime
    return
}

$staged = (Resolve-Path -LiteralPath $SignedRuntime).Path
Confirm-ReleaseSigner $staged
$runtimeHash = (Get-FileHash -Algorithm SHA256 -LiteralPath $staged).Hash.ToLowerInvariant()
$zip = [IO.Compression.ZipFile]::OpenRead((Resolve-Path -LiteralPath $UnsignedHost).Path)
try {
    $entry = $zip.GetEntry('assets/runtime-release.sha256')
    if (!$entry) { throw 'Host is missing its Runtime pin' }
    $reader = [IO.StreamReader]::new($entry.Open())
    try { $pin = $reader.ReadToEnd().Trim() } finally { $reader.Dispose() }
    if ($pin -cne $runtimeHash) { throw 'The Host pins a different signed Runtime APK' }
    $bundled = $zip.GetEntry('assets/SWingRDP.InputRuntime.apk')
    if (!$bundled) { throw 'The signed Runtime APK is missing from the Host' }
    $sha256 = [Security.Cryptography.SHA256]::Create()
    $stream = $bundled.Open()
    try {
        $bundledHash = [BitConverter]::ToString($sha256.ComputeHash($stream)).Replace('-', '').ToLowerInvariant()
    } finally { $stream.Dispose(); $sha256.Dispose() }
    if ($bundledHash -cne $runtimeHash) { throw 'The Host bundles a different signed Runtime APK' }
} finally { $zip.Dispose() }

if ($staged -ne $runtime) { Copy-Item -LiteralPath $staged -Destination $runtime -Force }
$hostApk = Join-Path $dir 'SWingRDP.apk'
Sign-ReleaseApk $UnsignedHost $hostApk
$hostHash = (Get-FileHash -Algorithm SHA256 -LiteralPath $hostApk).Hash.ToLowerInvariant()
$checksums = @("$hostHash  SWingRDP.apk", "$runtimeHash  SWingRDP.InputRuntime.apk")
[IO.File]::WriteAllLines((Join-Path $dir 'SHA256SUMS'), $checksums, [Text.UTF8Encoding]::new($false))
$checksums
