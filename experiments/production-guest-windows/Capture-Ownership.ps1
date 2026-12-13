param([Parameter(Mandatory)][string]$Device, [Parameter(Mandatory)][string]$Output, [Parameter(Mandatory)][string]$Name)
$dir = (New-Item -ItemType Directory -Force -Path $Output).FullName
$foreground = & adb -s $Device shell dumpsys activity activities |
    Select-String 'topResumedActivity=.*dev.swingrdp.taskwindow' | Select-Object -First 1
if (!$foreground) { throw 'The test APK is not in the foreground' }
$remote = "/data/local/tmp/swing-window-owner-$Name.png"
& adb -s $Device shell screencap -p $remote
& adb -s $Device pull $remote "$dir/$Name.png"
& adb -s $Device shell dumpsys window windows |
    Select-String 'Window #.*(dev.swingrdp.taskwindow|SecondaryWindowOwnershipFixture)|mCurrentFocus=.*dev.swingrdp.taskwindow' -Context 0,43 |
    Out-File "$dir/$Name-windows.log" -Encoding utf8
& adb -s $Device shell dumpsys window displays |
    Select-String 'mCurrentFocus=.*dev.swingrdp.taskwindow|mFocusedApp=.*dev.swingrdp.taskwindow|Ime(Input|Layer|Control)Target.*dev.swingrdp.taskwindow' |
    Out-File "$dir/$Name-focus.log" -Encoding utf8
& adb -s $Device shell dumpsys SurfaceFlinger --layers |
    Select-String 'Layer Hierarchy|dev.swingrdp.taskwindow|SecondaryWindowOwnershipFixture|SurfaceControlViewHost|Dialog:' |
    Out-File "$dir/$Name-surfaces.log" -Encoding utf8
& adb -s $Device shell dumpsys input |
    Select-String 'FocusedWindows|dev.swingrdp.taskwindow|SecondaryWindowOwnershipFixture' |
    Out-File "$dir/$Name-input.log" -Encoding utf8
& adb -s $Device logcat -d -t 2500 -s SwingWindowOwnership:I AndroidRuntime:E |
    Select-String 'SwingWindowOwnership|dev.swingrdp.taskwindow' | Out-File "$dir/$Name-device.log" -Encoding utf8
