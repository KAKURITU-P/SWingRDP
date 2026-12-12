param(
    [Parameter(Mandatory)][string]$ApkSigner,
    [Parameter(Mandatory)][string]$UnsignedHost,
    [Parameter(Mandatory)][string]$UnsignedRuntime,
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
$artifacts = @(
    @{ Source = $UnsignedHost; Name = 'SWingRDP-v0.2.0-arm64-v8a.apk' },
    @{ Source = $UnsignedRuntime; Name = 'SWingRDP-InputRuntime-v0.2.0.apk' }
)
$checksums = foreach ($artifact in $artifacts) {
    $file = Join-Path $dir $artifact.Name
    & $ApkSigner sign @old --next-signer @new --lineage $Lineage --rotation-min-sdk-version 33 --out $file $artifact.Source
    if ($LASTEXITCODE -ne 0) { throw "APK signing failed: $($artifact.Name)" }
    $verification = & $ApkSigner verify --min-sdk-version 33 --print-certs $file
    if ($LASTEXITCODE -ne 0 -or !($verification | Select-String "^Signer #1 certificate SHA-256 digest: $expectedSigner$")) {
        throw "Unexpected APK signer: $($artifact.Name)"
    }
    $hash = (Get-FileHash -LiteralPath $file -Algorithm SHA256).Hash.ToLowerInvariant()
    "$hash  $($artifact.Name)"
}
$checksums | Set-Content -LiteralPath (Join-Path $dir 'SHA256SUMS') -Encoding ascii
$checksums
