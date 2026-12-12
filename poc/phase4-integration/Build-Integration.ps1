param(
    [Parameter(Mandatory)][string]$AndroidSdk,
    [Parameter(Mandatory)][string]$WorkDirectory,
    [Parameter(Mandatory)][string]$WingRdpCheckout,
    [Parameter(Mandatory)][string]$NativeLibrary,
    [Parameter(Mandatory)][string]$DebugKeystore
)
$ErrorActionPreference='Stop'
$phase3=Join-Path $PSScriptRoot '../phase3-host'
$hostSource=Join-Path $WorkDirectory 'source'
New-Item -ItemType Directory -Force $hostSource | Out-Null
Copy-Item -LiteralPath "$phase3/Build-Host.ps1" -Destination $hostSource
Copy-Item -LiteralPath "$phase3/src" -Destination $hostSource -Recurse -Force
$target=Join-Path $hostSource 'src/main/java/dev/swingrdp/integration'
Get-ChildItem "$PSScriptRoot/java" -Filter '*.java' | Copy-Item -Destination $target
$utf8=[Text.UTF8Encoding]::new($false)
$manifest=Join-Path $hostSource 'src/main/AndroidManifest.xml'
$s=[IO.File]::ReadAllText($manifest).Replace('package="dev.swingrdp.integration"','package="dev.swingrdp.phase4.integration"')
$s=$s.Replace('<application android:label=', '<application android:debuggable="true" android:label=')
$activities='<activity android:name="dev.swingrdp.integration.InputCatalogActivity" android:exported="false" />' + "`n        " + '<activity android:name="dev.swingrdp.integration.DisplayActivity"'
$s=$s.Replace('<activity android:name=".DisplayActivity"',$activities)
[IO.File]::WriteAllText($manifest,$s,$utf8)
$file=Join-Path $target 'DisplayActivity.java'
$s=[IO.File]::ReadAllText($file).Replace('dev.swingrdp.integration.SET_LEGACY','dev.swingrdp.phase4.integration.SET_LEGACY').Replace('dev.swingrdp.integration.TEST_LOCAL_REFUSAL','dev.swingrdp.phase4.integration.TEST_LOCAL_REFUSAL')
$s=$s.Replace('            legacy.setChecked(intent.getBooleanExtra("enabled", false));',
    '            if (CatalogProbe.ACTION.equals(intent.getAction())) { CatalogProbe.run(context); return; }' + "`n" +
    '            legacy.setChecked(intent.getBooleanExtra("enabled", false));')
$s=$s.Replace('        registerReceiver(diagnosticTcpControl, diagnostics,',
    '        diagnostics.addAction(CatalogProbe.ACTION);' + "`n" +
    '        registerReceiver(diagnosticTcpControl, diagnostics,')
$controls=@(
    '        var catalog = new Button(this);',
    '        catalog.setText("Input catalog");',
    '        catalog.setOnClickListener(view -> startActivity(new Intent(this, InputCatalogActivity.class)));',
    '        controls.addView(catalog);',
    '        layout.addView(controls);'
) -join "`n"
$s=$s.Replace('        layout.addView(controls);',$controls)
[IO.File]::WriteAllText($file,$s,$utf8)
$file=Join-Path $target 'LoopbackInputServer.java'
$s=[IO.File]::ReadAllText($file).Replace('var reader = new BufferedReader(new InputStreamReader(peer.getInputStream(), StandardCharsets.UTF_8))','var reader = InputFrames.strictReader(peer.getInputStream())')
$start=$s.IndexOf('            long windowStart')
if ($start -lt 0) { throw 'Phase 3 server framing changed' }
$end=$s.IndexOf('                try { dispatch',$start)
if ($end -lt 0) { throw 'Phase 3 server dispatch changed' }
$framing=@(
    '            var rate = new InputFrames.RateLimit();',
    '            for (String line; (line = InputFrames.readLine(reader)) != null;) {',
    '                rate.accept(System.nanoTime());',
    ''
) -join "`n"
$s=$s.Substring(0,$start)+$framing+$s.Substring($end)
$s=[regex]::Replace($s,'(?s)    private static String readLine\(Reader reader\).*?(?=    @Override public synchronized void close\(\))','')
[IO.File]::WriteAllText($file,$s,$utf8)
$file=Join-Path $target 'InputDispatcher.java'
$s=[IO.File]::ReadAllText($file)
$s=$s.Replace('        void key(int scanCode, boolean down, boolean extended);', '        default boolean resetQueuedInput() { return false; }' + "`n" + '        void key(int scanCode, boolean down, boolean extended);')
$s=$s.Replace('        if (sink != null) {', '        if (sink != null && !sink.resetQueuedInput()) {')
[IO.File]::WriteAllText($file,$s,$utf8)
$file=Join-Path $target 'RdpController.java'
$s=[IO.File]::ReadAllText($file)
$s=$s.Replace('        public void key(int scanCode, boolean down, boolean extended) {', '        @Override public boolean resetQueuedInput() { session.nativeResetInput(); return true; }' + "`n" + '        public void key(int scanCode, boolean down, boolean extended) {')
[IO.File]::WriteAllText($file,$s,$utf8)
$file=Join-Path $hostSource 'src/main/java/com/wingrdp/main/FreerdpSession.java'
$s=[IO.File]::ReadAllText($file)
$s=$s.Replace('    public native void nativeKey(', '    public native void nativeResetInput();' + "`n" + '    public native void nativeKey(')
[IO.File]::WriteAllText($file,$s,$utf8)
$apkBuild=Join-Path $WorkDirectory 'apk-build'
& "$hostSource/Build-Host.ps1" -AndroidSdk $AndroidSdk -WorkDirectory $apkBuild -WingRdpCheckout $WingRdpCheckout -NativeLibrary $NativeLibrary -DebugKeystore $DebugKeystore
if ($LASTEXITCODE -ne 0){exit $LASTEXITCODE}
Copy-Item -LiteralPath "$apkBuild/phase3-host-debug.apk" -Destination "$WorkDirectory/phase4-integration-debug.apk"
