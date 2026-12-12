param(
 [Parameter(Mandatory)][string]$AndroidSdk,
 [Parameter(Mandatory)][string]$WorkDirectory,
 [Parameter(Mandatory)][string]$WingRdpCheckout,
 [Parameter(Mandatory)][string]$NativeLibrary,
 [Parameter(Mandatory)][string]$DebugKeystore
)
$ErrorActionPreference='Stop'
$work=(New-Item -ItemType Directory -Force $WorkDirectory).FullName
$phase4=Join-Path $PSScriptRoot '../phase4-integration/Build-Integration.ps1'
& $phase4 -AndroidSdk $AndroidSdk -WorkDirectory $work -WingRdpCheckout $WingRdpCheckout -NativeLibrary $NativeLibrary -DebugKeystore $DebugKeystore
if($LASTEXITCODE -ne 0){exit $LASTEXITCODE}
$src=Join-Path $work 'source'
$java=Join-Path $src 'src/main/java/dev/swingrdp/integration'
Get-ChildItem "$PSScriptRoot/java" -Filter '*.java' | Copy-Item -Destination $java
$utf8=[Text.UTF8Encoding]::new($false)
function Edit-Source([string]$file, [scriptblock]$edit) {
 $old=[IO.File]::ReadAllText($file)
 $next=& $edit $old
 if($next -eq $old){throw "No change: $file"}
 [IO.File]::WriteAllText($file,$next,$utf8)
}
Edit-Source "$src/src/main/AndroidManifest.xml" {
 param($s)
 $s=$s.Replace('dev.swingrdp.phase4.integration','dev.swingrdp.foreground.host')
 $s=$s.Replace('    <application',('    <uses-permission android:name="dev.swingrdp.foreground.permission.OPEN_INPUT" />'+"\n"+'    <application').Replace('\n',"`n"))
 $provider='<provider android:name="dev.swingrdp.integration.CatalogApkProvider" android:authorities="dev.swingrdp.foreground.host.input" android:exported="false" android:grantUriPermissions="true" />'
 $s=$s.Replace('        <activity android:name="dev.swingrdp.integration.InputCatalogActivity"','        '+$provider+"`n"+'        <activity android:name="dev.swingrdp.integration.InputCatalogActivity"')
 $s.Replace('android:name="dev.swingrdp.integration.DisplayActivity" android:exported="true"','android:name="dev.swingrdp.integration.DisplayActivity" android:exported="true" android:launchMode="singleTask"')
}
Edit-Source "$src/src/main/java/com/wingrdp/main/FreerdpSession.java" {
 param($s)
 $s.Replace('    public native void nativeResetInput();','    public native void nativeSetSurface(Surface surface);'+"`n"+'    public native void nativeResetInput();')
}
Edit-Source "$java/RdpController.java" {
 param($s)
 $s=$s.Replace('/** One RDP connection owns the rendering surface; changing input sources never changes that connection. */','/** Owns one connection and accepts optional, replaceable rendering surfaces. */')
 $s=$s.Replace('    private final Consumer<String> status;',(@('    private Consumer<String> observer;', '    private String currentStatus = "FreeRDP ready";', '    private final SurfaceBinding<Surface> output = new SurfaceBinding<>();') -join "`n"))
 $s=$s.Replace('RdpController(InputDispatcher dispatcher, Consumer<String> status)','RdpController(InputDispatcher dispatcher)').Replace('        this.status = status;' , '')
 $s=$s.Replace('    void start(Surface surface, String host,',(@(
  '    void observe(Consumer<String> listener) { observer = listener; listener.accept(currentStatus); }',
  '    void unobserve(Consumer<String> listener) { if (observer == listener) observer = null; }',
  '    private void show(String label) { currentStatus = label; if (observer != null) observer.accept(label); }',
  '    void attach(Object owner, Surface target) {',
  '        output.attach(owner, target, this::renderTo);',
  '        android.util.Log.i("SWingForeground", "surface attached active=" + (current != null));',
  '    }',
  '    void detach(Object owner) {',
  '        output.detach(owner, this::renderTo);',
  '        android.util.Log.i("SWingForeground", "surface detached active=" + (current != null));',
  '    }',
  '    private void renderTo(Surface target) {',
  '        if (current != null) current.nativeSetSurface(target);',
  '    }',
  '',
  '    void start(String host,'
 ) -join "`n"))
 $s=$s.Replace('status.accept(', 'show(').Replace('session.connect(surface, host,','session.connect(null, host,')
 $s.Replace('            dispatcher.setSink(new NativeSink','            output.bindCurrent(this::renderTo);'+"`n"+'            dispatcher.setSink(new NativeSink')
}
Edit-Source "$java/DisplayActivity.java" {
 param($s)
 $s=$s.Replace('    private final InputDispatcher dispatcher = new InputDispatcher();',(@(
  '    private static final InputDispatcher dispatcher = new InputDispatcher();',
  '    private static final RdpController connection = new RdpController(dispatcher);',
  '    private java.util.function.Consumer<String> statusObserver;'
 ) -join "`n"))
 $s=$s.Replace('        rdp = new RdpController(dispatcher, status::setText);','        rdp = connection;'+"`n"+'        statusObserver = status::setText;'+"`n"+'        rdp.observe(statusObserver);')
 $s=$s.Replace('            status.setText("FreeRDP ready");','')
 $s=$s.Replace('                    rdp.start(surface, "127.0.0.1",','                    rdp.start("127.0.0.1",').Replace('            rdp.start(screen.getHolder().getSurface(), host.getText().toString().trim(),','            rdp.start(host.getText().toString().trim(),')
 $s=$s.Replace('    @Override public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {}','    @Override public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) { rdp.attach(screen, holder.getSurface()); }')
 $s=$s.Replace('    @Override public void surfaceDestroyed(SurfaceHolder holder) { rdp.stop(); }','    @Override public void surfaceDestroyed(SurfaceHolder holder) { rdp.detach(screen); }')
 $s=$s.Replace('        rdp.close();','        rdp.detach(screen);'+"`n"+'        rdp.unobserve(statusObserver);')
 $s=$s.Replace('            if ("dev.swingrdp.phase4.integration.TEST_LOCAL_REFUSAL".equals(intent.getAction())) {', (@(
  '            boolean pendingProbe = "dev.swingrdp.foreground.host.TEST_LOCAL_PENDING".equals(intent.getAction());',
  '            if (pendingProbe || "dev.swingrdp.phase4.integration.TEST_LOCAL_REFUSAL".equals(intent.getAction())) {'
 ) -join "`n"))
 $s=$s.Replace('rdp.start("127.0.0.1", 1, "", "", "",','rdp.start("127.0.0.1", pendingProbe ? 33991 : 1, "", "", "",')
 $s=$s.Replace('        diagnostics.addAction(CatalogProbe.ACTION);','        diagnostics.addAction(CatalogProbe.ACTION);' + "`n" + '        diagnostics.addAction("dev.swingrdp.foreground.host.TEST_LOCAL_PENDING");')
 $s=$s.Replace('            boolean pendingProbe =', (@(
  '            if ("dev.swingrdp.foreground.host.TEST_OPEN_VN".equals(intent.getAction())) {',
  '                ForegroundInput.open(DisplayActivity.this, ForegroundInput.VN);',
  '                return;',
  '            }',
  '            boolean pendingProbe ='
 ) -join "`n"))
 $s=$s.Replace('                if (surface.isValid()) {', (@(
  '                if (pendingProbe) {',
  '                    screen.postDelayed(() -> screen.setVisibility(android.view.View.GONE), 450);',
  '                    screen.postDelayed(() -> screen.setVisibility(android.view.View.VISIBLE), 1150);',
  '                }',
  '                if (surface.isValid()) {'
 ) -join "`n"))
 $s=$s.Replace('        diagnostics.addAction("dev.swingrdp.foreground.host.TEST_LOCAL_PENDING");', '        diagnostics.addAction("dev.swingrdp.foreground.host.TEST_LOCAL_PENDING");' + "`n" + '        diagnostics.addAction("dev.swingrdp.foreground.host.TEST_OPEN_VN");')
 $s.Replace('dev.swingrdp.phase4.integration.', 'dev.swingrdp.foreground.host.')
}
Edit-Source "$java/InputCatalogActivity.java" {
 param($s)
 $s=$s.Replace('    private TextView entries;', '    private TextView entries;'+"`n"+'    private LinearLayout launches;')
 $s=$s.Replace('        layout.addView(scroll);','        launches = new LinearLayout(this);'+"`n"+'        launches.setOrientation(LinearLayout.VERTICAL);'+"`n"+'        layout.addView(launches);'+"`n"+'        layout.addView(scroll);')
 $s=$s.Replace('            for (var item : catalog.list()) {','            var inventory = catalog.list();'+"`n"+'            for (var item : inventory) {')
 $s.Replace('                    entries.setText(message.toString());',(@(
  '                    entries.setText(message.toString());',
  '                    launches.removeAllViews();',
  '                    for (var item : inventory) {',
  '                        String hash = item.sha256();',
  '                        if (!ForegroundInput.VN.equals(hash) && !ForegroundInput.FX.equals(hash)) continue;',
  '                        var open = new Button(this);',
  '                        open.setText("Open " + item.title());',
  '                        open.setOnClickListener(view -> ForegroundInput.open(this, hash));',
  '                        launches.addView(open);',
  '                    }'
 ) -join "`n"))
}
& "$src/Build-Host.ps1" -AndroidSdk $AndroidSdk -WorkDirectory "$work/foreground-apk" -WingRdpCheckout $WingRdpCheckout -NativeLibrary $NativeLibrary -DebugKeystore $DebugKeystore
if($LASTEXITCODE -ne 0){exit $LASTEXITCODE}
Copy-Item -LiteralPath "$work/foreground-apk/phase3-host-debug.apk" -Destination "$work/foreground-host.apk"
