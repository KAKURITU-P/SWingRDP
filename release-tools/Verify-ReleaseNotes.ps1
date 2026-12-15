# SPDX-License-Identifier: Apache-2.0
# Project-independent Release Notes validator.
# Checks strict UTF-8, common mojibake, serialized PowerShell objects,
# question-mark corruption and Markdown structure before publishing.
param(
    [Parameter(Mandatory = $true, Position = 0, ValueFromRemainingArguments = $true)]
    [string[]]$Path,
    [switch]$AllowBom,
    [int]$MaxQuestionRun = 3,
    [switch]$SkipHeadingCheck,
    [string[]]$ExtraPattern,
    [switch]$Json
)
$ErrorActionPreference = 'Stop'
$results = New-Object System.Collections.Generic.List[object]
$exitCode = 0
# Accept both a real PowerShell array and a comma-separated argument from -File.
$items = foreach ($entry in $Path) { $entry -split ',' | Where-Object { $_.Length -gt 0 } }
foreach ($item in $items) {
    $issues = New-Object System.Collections.Generic.List[string]
    $file = $null
    try {
        $file = Get-Item -LiteralPath $item
    }
    catch {
        $results.Add([pscustomobject]@{
            Path = $item; Status = 'missing'; Chars = 0; Lines = 0
            Sha256 = ''; Issues = @('file not found')
        })
        $exitCode = 2
        continue
    }
    $bytes = [IO.File]::ReadAllBytes($file.FullName)
    $strict = New-Object System.Text.UTF8Encoding($false, $true)
    $text = $null
    try {
        $text = $strict.GetString($bytes)
    }
    catch {
        $sha = [Security.Cryptography.SHA256]::Create().ComputeHash($bytes)
        $hex = ($sha | ForEach-Object { $_.ToString('x2') }) -join ''
        $results.Add([pscustomobject]@{
            Path = $file.FullName; Status = 'invalid-utf8'; Chars = 0; Lines = 0
            Sha256 = $hex; Issues = @('invalid UTF-8')
        })
        $exitCode = 2
        continue
    }
    $hasBom = $bytes.Length -ge 3 -and $bytes[0] -eq 0xEF -and
        $bytes[1] -eq 0xBB -and $bytes[2] -eq 0xBF
    if ($hasBom) {
        $text = $text.TrimStart([char]0xFEFF)
    }
    if ($hasBom -and !$AllowBom) {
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
    if ($MaxQuestionRun -gt 0 -and $text -match ('\?{' + $MaxQuestionRun + ',}')) {
        [void]$issues.Add("run of $MaxQuestionRun or more question marks")
    }
    $fences = [regex]::Matches($text, '(?m)^\s*```').Count
    if ($fences % 2 -ne 0) {
        [void]$issues.Add('unbalanced Markdown code fences')
    }
    if (!$SkipHeadingCheck -and $text -notmatch '(?m)^#{1,6}\s') {
        [void]$issues.Add('no Markdown heading')
    }
    foreach ($pattern in $ExtraPattern) {
        if ($pattern -and $text -match $pattern) {
            [void]$issues.Add("extra pattern matched: $pattern")
        }
    }
    $sha = [Security.Cryptography.SHA256]::Create().ComputeHash($bytes)
    $hex = ($sha | ForEach-Object { $_.ToString('x2') }) -join ''
    $lines = ($text -split "`n").Count
    $status = if ($issues.Count -eq 0) { 'ok' } else { 'failed' }
    if ($issues.Count -ne 0 -and $exitCode -eq 0) {
        $exitCode = 1
    }
    $results.Add([pscustomobject]@{
        Path = $file.FullName; Status = $status; Chars = $text.Length; Lines = $lines
        Sha256 = $hex; Issues = @($issues)
    })
}
if ($Json) {
    ConvertTo-Json -InputObject $results.ToArray() -Depth 5
}
else {
    foreach ($result in $results) {
        if ($result.Status -eq 'ok') {
            Write-Host "OK $($result.Path): utf8, $($result.Chars) chars, $($result.Lines) lines, sha256=$($result.Sha256)"
        }
        else {
            Write-Host "FAIL $($result.Path): $($result.Status), sha256=$($result.Sha256)"
            foreach ($issue in $result.Issues) {
                Write-Host " - $issue"
            }
        }
    }
}
exit $exitCode
