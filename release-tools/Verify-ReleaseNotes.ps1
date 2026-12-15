# SPDX-License-Identifier: Apache-2.0
# Validates a Release Notes Markdown file before publishing it with gh or the GitHub API.
param(
    [Parameter(Mandatory)][string]$Path
)
$ErrorActionPreference = 'Stop'
$file = Get-Item -LiteralPath $Path
$bytes = [IO.File]::ReadAllBytes($file.FullName)
$strict = New-Object System.Text.UTF8Encoding($false, $true)
try {
    $text = $strict.GetString($bytes)
}
catch {
    Write-Host "FAIL $($file.Name): invalid UTF-8"
    exit 2
}
$issues = New-Object System.Collections.Generic.List[string]
if ($bytes.Length -ge 3 -and $bytes[0] -eq 0xEF -and $bytes[1] -eq 0xBB -and $bytes[2] -eq 0xBF) {
    [void]$issues.Add('UTF-8 BOM present (prefer a BOM-less file)')
}
if ($text.Contains([char]0xFFFD)) {
    [void]$issues.Add('Unicode replacement character U+FFFD')
}
if ($text -match '\{"value"\s*=>|PSPath|PSParentPath|ReadCount') {
    [void]$issues.Add('serialized PowerShell object instead of Markdown')
}
if ($text -match '[\u7E2A\u7E27\u8B41]|[\u00C3\u00E2][\u0080-\u00BF]') {
    [void]$issues.Add('mojibake sequence')
}
if ($text -match '\?{3,}') {
    [void]$issues.Add('run of three or more question marks')
}
$fences = [regex]::Matches($text, '(?m)^\s*```').Count
if ($fences % 2 -ne 0) {
    [void]$issues.Add('unbalanced Markdown code fences')
}
if ($text -notmatch '(?m)^#{1,6}\s') {
    [void]$issues.Add('no Markdown heading')
}
$sha = [Security.Cryptography.SHA256]::Create().ComputeHash($bytes)
$hex = ($sha | ForEach-Object { $_.ToString('x2') }) -join ''
if ($issues.Count -eq 0) {
    $lines = ([regex]::Matches($text, "`n")).Count + 1
    Write-Host "OK $($file.Name): utf8, $($text.Length) chars, $lines lines, sha256=$hex"
    exit 0
}
Write-Host "FAIL $($file.Name): sha256=$hex"
foreach ($issue in $issues) {
    Write-Host " - $issue"
}
exit 1
