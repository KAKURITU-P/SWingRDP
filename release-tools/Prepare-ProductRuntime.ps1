param([Parameter(Mandatory)][string]$RuntimeSource)
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path -LiteralPath $RuntimeSource).Path
$repo = (Resolve-Path "$PSScriptRoot/..").Path

function Update-Source([string]$relative, [scriptblock]$edit) {
    $path = Join-Path $root $relative
    $old = [IO.File]::ReadAllText($path).Replace("`r`n", "`n")
    $new = & $edit $old
    if ($old -eq $new) { throw "Unexpected Runtime source: $relative" }
    [IO.File]::WriteAllText($path, $new)
}

Update-Source 'app/build.gradle.kts' { param($source)
    $source = $source.Replace('versionCode = 2','versionCode = 10')
    $source = $source.Replace('versionName = "0.1.3-preview"','versionName = "0.3.1"')
    $source = $source.Replace('minSdk = 26','minSdk = 33')
    $source = $source.Replace('isMinifyEnabled = true', 'isDebuggable = false' + "`n" + '            isMinifyEnabled = false')
    $source = $source.Replace('isShrinkResources = true','isShrinkResources = false')
    $source = [regex]::Replace($source, '(?m)^    implementation\(project\("(?::feature:[^"]+|:core:designsystem)"\)\)\n', '')
    $source = [regex]::Replace($source, '(?m)^    (?:debugImplementation|implementation)\((?:platform\()?libs\.(?:compose\.|activity\.compose|navigation\.compose|hilt\.navigation|lifecycle\.(?:runtime|viewmodel)).*\n', '')
    $source.Replace('    alias(libs.plugins.kotlin.compose)' + "`n",'').Replace('        compose = true' + "`n",'')
}

Update-Source 'app/src/main/AndroidManifest.xml' { param($source)
    $source = [regex]::Replace($source, '(?ms)^    <!-- Permissions.*?(?=    <application)', @"
    <uses-permission android:name="android.permission.INTERNET" />
    <uses-permission android:name="android.permission.ACCESS_NETWORK_STATE" />

"@ + "`n")
    $source = $source.Replace('SWingRDP Input Runtime (preview)','SWingRDP Input Runtime')
    $source = $source.Replace('        android:requestLegacyExternalStorage="true"' + "`n",'')
    [regex]::Replace($source, '(?ms)^        <!-- GMS version.*?(?=        <!-- ===+=)', '')
}

$debug = Join-Path $root 'app/src/debug/AndroidManifest.xml'
$release = Join-Path $root 'app/src/release'
New-Item -ItemType Directory -Force -Path "$release/java/com/nextvm/app" | Out-Null
Move-Item -LiteralPath $debug -Destination "$release/AndroidManifest.xml"
Update-Source 'app/src/release/AndroidManifest.xml' { param($source)
    $source.Replace('    <application>', @'
    <application>
        <service android:name=".RuntimeGuestUpdateService" android:exported="true"
            android:permission="dev.swingrdp.permission.OPEN_INPUT" />
'@.TrimEnd())
}
Remove-Item -LiteralPath (Join-Path $root 'app/src/debug/java/com/nextvm/app/SwingRdpStageOneActivity.kt')
Copy-Item -LiteralPath "$repo/runtime-preview/SwingRdpStageOneActivity.kt","$repo/runtime-preview/RuntimeGuestTrial.kt" -Destination "$release/java/com/nextvm/app/"
Remove-Item -LiteralPath (Join-Path $root 'app/src/main/java/com/nextvm/app/MainActivity.kt')
foreach ($source in @('NextVmFcmService.kt', 'NextVmC2dmReceiver.kt')) {
    Remove-Item -LiteralPath (Join-Path $root "app/src/main/java/com/nextvm/app/fcm/$source")
}

$engine = 'core/virtualization/src/main/java/com/nextvm/core/virtualization/engine'
Update-Source "$engine/VirtualEngine.kt" { param($source)
    $source.Replace('systemServiceProxyManager.installAllProxies(context)', 'systemServiceProxyManager.installInputProxies(context)')
}

Update-Source 'core/binder/src/main/java/com/nextvm/core/binder/proxy/SystemServiceProxyManager.kt' { param($source)
    $start = '    fun installAllProxies(context: Context) {'
    if (!$source.Contains($start)) { throw 'Expected system proxy initialization' }
    $inputProxies = @"
    fun installInputProxies(context: Context) {
        appContext = context
        installWindowProxy(context)
        installInputMethodProxy(context)
        installDisplayProxy(context)
    }

"@
    $source.Replace($start, $inputProxies + "`n" + $start)
}

& git -C $root apply --whitespace=nowarn "$repo/release-tools/NEXTVM-guest-update.patch"
if ($LASTEXITCODE -ne 0) { throw "Could not apply the guest update integration patch" }
Copy-Item -LiteralPath "$repo/runtime-preview/GuestUpdateJournal.kt" -Destination (Join-Path $root $engine)

$licenses = Join-Path $release 'assets/licenses'
New-Item -ItemType Directory -Force -Path $licenses | Out-Null
Copy-Item -LiteralPath "$root/LICENSE" -Destination "$licenses/NEXTVM-LICENSE"
Copy-Item -LiteralPath "$repo/LICENSE" -Destination "$licenses/SWingRDP-LICENSE"
Copy-Item -LiteralPath "$repo/third-party/NEXTVM-NOTICE.txt" -Destination $licenses
Get-ChildItem -LiteralPath "$repo/third-party/nextvm" -File | Copy-Item -Destination $licenses
