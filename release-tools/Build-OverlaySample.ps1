param(
    [string]$OutputDirectory = "$PSScriptRoot/../build/test-inputs"
)
$ErrorActionPreference = 'Stop'
$source = (Resolve-Path "$PSScriptRoot/../test-fixtures/overlay-input").Path
$output = (New-Item -ItemType Directory -Force $OutputDirectory).FullName
$packagePath = Join-Path $output 'overlay-sample.w2in'
if (Test-Path -LiteralPath $packagePath) { Remove-Item -LiteralPath $packagePath }

$manifest = Get-Content -Raw -LiteralPath (Join-Path $source 'manifest.json') | ConvertFrom-Json
$contentRoot = Join-Path $source 'content'
$contentFiles = Get-ChildItem -LiteralPath $contentRoot -Recurse -File | ForEach-Object {
    $relative = 'content/' + $_.FullName.Substring($contentRoot.Length + 1).Replace('\', '/')
    [pscustomobject]@{
        Relative = $relative
        FullName = $_.FullName
        Sha256 = (Get-FileHash -LiteralPath $_.FullName -Algorithm SHA256).Hash.ToLower()
    }
} | Sort-Object Relative
$integrityFiles = [ordered]@{}
foreach ($file in $contentFiles) { $integrityFiles[$file.Relative] = $file.Sha256 }
$manifest | Add-Member -NotePropertyName integrity -NotePropertyValue ([ordered]@{
    algorithm = 'sha256'
    files = $integrityFiles
}) -Force
$manifestJson = $manifest | ConvertTo-Json -Depth 10

Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem
$archive = [System.IO.Compression.ZipFile]::Open($packagePath, 'Create')
try {
    $utf8 = New-Object System.Text.UTF8Encoding($false)
    function Add-TextEntry([string]$name, [string]$text) {
        $entry = $archive.CreateEntry($name, [System.IO.Compression.CompressionLevel]::Optimal)
        $stream = $entry.Open()
        $writer = New-Object System.IO.StreamWriter($stream, $utf8)
        try { $writer.Write($text) } finally { $writer.Dispose(); $stream.Dispose() }
    }
    Add-TextEntry 'manifest.json' $manifestJson
    foreach ($file in $contentFiles) {
        $entry = $archive.CreateEntry($file.Relative, [System.IO.Compression.CompressionLevel]::Optimal)
        $input = [IO.File]::OpenRead($file.FullName)
        $outputStream = $entry.Open()
        try { $input.CopyTo($outputStream) } finally { $outputStream.Dispose(); $input.Dispose() }
    }
}
finally {
    $archive.Dispose()
}
Write-Output $packagePath
