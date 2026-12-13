param([Parameter(Mandatory)][string]$Device, [Parameter(Mandatory)][string]$Output, [switch]$UseInstalledPair)
$ErrorActionPreference = 'Stop'
$project = "$PSScriptRoot/task-embedding"
$outputDirectory = (New-Item -ItemType Directory -Force -Path $Output).FullName
$layoutPath = '/data/local/tmp/swing-taskwindow-layout.xml'
$hostPackage = 'dev.swingrdp.taskwindow.host'
$guestPackage = 'dev.swingrdp.taskwindow.guest'
$started = (Get-Date).ToString('MM-dd HH:mm:ss.fff')

function TapNode([string]$Package, [string]$Pattern) {
    & adb -s $Device shell uiautomator dump $layoutPath | Out-Null
    [xml]$layout = ((& adb -s $Device shell cat $layoutPath) -join '')
    $node = $layout.SelectNodes("//node[@package='$Package']") | Where-Object {
        $_.enabled -eq 'true' -and ($_.text -match $Pattern -or $_.'content-desc' -match $Pattern)
    } | Select-Object -First 1
    if (!$node -or $node.bounds -notmatch '\[(\d+),(\d+)\]\[(\d+),(\d+)\]') { throw "Visible test control missing: $Pattern" }
    $x = [int](([int]$Matches[1] + [int]$Matches[3]) / 2)
    $y = [int](([int]$Matches[2] + [int]$Matches[4]) / 2)
    & adb -s $Device shell input tap $x $y
    Start-Sleep -Milliseconds 400
}

function Snapshot([string]$Stage) {
    $remote = "/data/local/tmp/swing-taskwindow-$Stage.png"
    & adb -s $Device shell screencap -p $remote
    & adb -s $Device pull $remote "$outputDirectory/task-$Stage.png"
    & adb -s $Device shell dumpsys window windows | Select-String 'Window #.*(dev.swingrdp.taskwindow|PopupWindow)|mCurrentFocus=.*dev.swingrdp.taskwindow' -Context 0,19 |
        Out-File "$outputDirectory/task-$Stage-window.log" -Encoding utf8
}

if (!$UseInstalledPair) {
    & adb -s $Device install -r --no-incremental "$project/guest/build/outputs/apk/debug/guest-debug.apk"
    if ($LASTEXITCODE) { throw 'Guest fixture install failed' }
    & adb -s $Device install -r --no-incremental "$project/host/build/outputs/apk/debug/host-debug.apk"
    if ($LASTEXITCODE) { throw 'Host probe install failed' }
}
& adb -s $Device shell pm list packages -U dev.swingrdp.taskwindow | Tee-Object "$outputDirectory/task-uids.log"
& adb -s $Device shell am start -W -n "$hostPackage/.SplitProbeActivity"
try {
    TapNode $hostPackage 'Open trusted guest pane'
    Snapshot 'before'
    TapNode $guestPackage 'Open dialog and IME'
    Snapshot 'dialog'
    TapNode $guestPackage 'Dialog text'
    & adb -s $Device shell input text 'SWingFixture'
    Start-Sleep -Milliseconds 300
    Snapshot 'ime'
    & adb -s $Device shell input keyevent 4
    Start-Sleep -Milliseconds 350
    TapNode $guestPackage 'Open nested alert'
    Snapshot 'nested'
    & adb -s $Device shell input keyevent 4
    Start-Sleep -Milliseconds 350
    TapNode $guestPackage '^Save$'
    Snapshot 'saved'
    TapNode $guestPackage 'Open popup and dropdown'
    Snapshot 'popup'
    TapNode $guestPackage '^Alpha$'
    Snapshot 'dropdown'
    TapNode $guestPackage '^Beta$'
    Snapshot 'selected'
} finally {
    & adb -s $Device logcat -d -T $started -s SwingTaskEmbedding:I InputFixture:I AndroidRuntime:E |
        Select-String 'SwingTaskEmbedding|InputFixture|dev.swingrdp.taskwindow' |
        Tee-Object "$outputDirectory/task-device.log"
}
