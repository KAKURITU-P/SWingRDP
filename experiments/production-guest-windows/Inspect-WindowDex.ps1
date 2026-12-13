param([Parameter(Mandatory)][string]$Dexdump, [Parameter(Mandatory)][string]$Apk)
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem
$archive = [IO.Compression.ZipFile]::OpenRead((Resolve-Path -LiteralPath $Apk).Path)
try {
    foreach ($dex in $archive.Entries | Where-Object Name -Match '^classes(?:\d+)?\.dex$') {
        $temporary = Join-Path $PSScriptRoot ("dex-" + [guid]::NewGuid().ToString() + ".tmp")
        try {
            [IO.Compression.ZipFileExtensions]::ExtractToFile($dex, $temporary, $true)
            $class = ''
            $method = ''
            & $Dexdump -d $temporary | ForEach-Object {
                if ($_ -match "Class descriptor\s*:\s*'([^']+)'") {
                    $class = $Matches[1]
                    $method = ''
                } elseif ($class.StartsWith('Lcom/kakuritu/wingrdpad/')) {
                    if ($_ -match '\|\[[^\]]+\]\s+(.+)$') {
                        $method = $Matches[1]
                    } elseif ($_ -match 'invoke-.*Landroid/(?:app/AlertDialog(?:\$Builder)?|widget/Spinner);?\.') {
                        "$class | $method | $($_ -replace '^.*?\|', '')"
                    }
                }
            }
            if ($LASTEXITCODE) { throw 'dexdump failed' }
        } finally { if (Test-Path -LiteralPath $temporary) { Remove-Item -LiteralPath $temporary } }
    }
} finally { $archive.Dispose() }
