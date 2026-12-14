param(
    [string]$OutputDirectory = "$PSScriptRoot/../build/test-inputs"
)
$ErrorActionPreference = 'Stop'
$output = (New-Item -ItemType Directory -Force $OutputDirectory).FullName
$package = Join-Path $output 'probe-input.w2in'
if (Test-Path $package) { Remove-Item -LiteralPath $package }

$manifest = @'
{
  "specVersion": "0.1",
  "id": "dev.swingrdp.probe.input",
  "name": "Probe Input",
  "version": "1.0.0",
  "entry": "index.html",
  "description": "SWingRDP W2IN integration probe. Unsigned test content.",
  "publisher": { "id": "dev.swingrdp", "name": "SWingRDP test" },
  "protocol": { "min": 1, "max": 1 },
  "permissions": {
    "required": [
      { "id": "input.keyboard", "reason": "Send keys to the RDP target" },
      { "id": "input.text", "reason": "Send Unicode text" },
      { "id": "input.pointer", "reason": "Move the pointer and press buttons" },
      { "id": "input.scroll", "reason": "Scroll the RDP target" }
    ],
    "optional": [
      { "id": "storage.private", "reason": "Keep probe settings" },
      { "id": "input.display-touch", "reason": "Toggle display touch mode" },
      { "id": "session.disconnect", "reason": "Release input and disconnect" }
    ]
  }
}
'@

$html = @'
<!doctype html>
<html lang="ja">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover">
<title>Probe Input</title>
<style>
  :root { color-scheme: dark; }
  body { margin: 0; padding: 8px; font: 13px system-ui, sans-serif; background: #101418; color: #d6e2ea;
         touch-action: none; user-select: none; }
  h1 { font-size: 14px; margin: 0 0 6px; }
  .row { display: flex; flex-wrap: wrap; gap: 4px; margin: 4px 0; }
  button { min-height: 34px; padding: 4px 9px; border: 0; border-radius: 4px; background: #1d2a33;
           color: #d6e2ea; font-size: 12px; }
  button:active { background: #2d4552; }
  input[type=text] { flex: 1; min-width: 80px; background: #0b1115; color: #d6e2ea;
                     border: 1px solid #2d4552; border-radius: 4px; padding: 4px; }
  #pad { height: 110px; margin: 6px 0; border: 1px dashed #2d4552; border-radius: 6px;
         display: flex; align-items: center; justify-content: center; color: #6f8390; }
  #state { font: 11px/1.4 ui-monospace, monospace; white-space: pre-wrap; color: #8fa3b0;
           border-top: 1px solid #1d2a33; padding-top: 4px; }
</style>
</head>
<body>
<h1>Probe Input <span id="transport" style="font-weight:400;font-size:11px"></span></h1>
<div class="row">
  <button data-key="A">A</button>
  <button data-key="ENTER">Enter</button>
  <button data-key="UP">↑</button>
  <button data-key="TAB">Tab</button>
  <button data-key="CTRL">Ctrl</button>
</div>
<div class="row">
  <input id="text" type="text" placeholder="text">
  <button id="send">送信</button>
</div>
<div id="pad">ここをドラッグ / タップ</div>
<div class="row">
  <button id="scrollUp">Scroll ↑</button>
  <button id="scrollDown">Scroll ↓</button>
  <button id="right">Right click</button>
  <button id="touch">Display touch</button>
  <button id="release">Release all</button>
  <button id="disconnect">Disconnect</button>
</div>
<div class="row">
  <button id="save">Storage save</button>
  <button id="load">Storage load</button>
</div>
<div id="state"></div>
<script>
(function () {
  var state = document.getElementById('state');
  var transportLabel = document.getElementById('transport');
  var lines = [];
  function log(line) {
    lines.push(new Date().toLocaleTimeString() + ' ' + line);
    if (lines.length > 12) lines.shift();
    state.textContent = lines.join('\n');
  }
  function report(name, ack) {
    log(name + ': ' + JSON.stringify(ack));
  }
  if (!window.W2IN) { log('W2IN SDK missing'); return; }
  W2IN.on('ready', function (s) {
    transportLabel.textContent = s.transport.kind + ' / ' + s.transport.state;
    log('ready ' + s.package.name + ' ' + s.package.version + ' viewport=' + s.viewport.widthCss + 'x' + s.viewport.heightCss);
  });
  W2IN.on('transport', function (t) { transportLabel.textContent = 'internal / ' + t.state; log('transport ' + t.state); });
  W2IN.on('viewport', function (v) { log('viewport ' + v.widthCss + 'x' + v.heightCss + ' @' + v.devicePixelRatio); });
  W2IN.on('error', function (e) { log('error ' + e.code + ' ' + (e.message || '')); });
  W2IN.on('released', function (r) { log('released ' + r.count + ' sent=' + r.sent + ' (' + r.reason + ')'); });

  document.querySelectorAll('[data-key]').forEach(function (button) {
    button.addEventListener('click', function () {
      report('key ' + button.dataset.key, W2IN.key.tap(button.dataset.key));
    });
  });
  document.getElementById('send').addEventListener('click', function () {
    var value = document.getElementById('text').value;
    report('text', W2IN.text(value));
  });
  document.getElementById('scrollUp').addEventListener('click', function () {
    report('scroll up', W2IN.pointer.scroll(0, 120));
  });
  document.getElementById('scrollDown').addEventListener('click', function () {
    report('scroll down', W2IN.pointer.scroll(0, -120));
  });
  document.getElementById('right').addEventListener('click', function () {
    report('right click', W2IN.pointer.click('right'));
  });
  document.getElementById('touch').addEventListener('click', function () {
    report('display touch', W2IN.displayTouch(true));
  });
  document.getElementById('release').addEventListener('click', function () {
    report('release', W2IN.releaseAll());
  });
  document.getElementById('disconnect').addEventListener('click', function () {
    report('disconnect', W2IN.disconnect());
  });
  document.getElementById('save').addEventListener('click', function () {
    W2IN.storage.set('probe', 'value-' + Date.now()).then(function () { log('storage saved'); },
      function (e) { log('storage save failed: ' + e.message); });
  });
  document.getElementById('load').addEventListener('click', function () {
    W2IN.storage.get('probe').then(function (value) { log('storage value: ' + value); },
      function (e) { log('storage load failed: ' + e.message); });
  });

  var pad = document.getElementById('pad');
  var last = null;
  var moved = false;
  pad.addEventListener('pointerdown', function (event) {
    pad.setPointerCapture(event.pointerId);
    last = { x: event.clientX, y: event.clientY };
    moved = false;
    report('button down', W2IN.pointer.button('left', true));
  });
  pad.addEventListener('pointermove', function (event) {
    if (!last) return;
    var dx = Math.round(event.clientX - last.x);
    var dy = Math.round(event.clientY - last.y);
    last = { x: event.clientX, y: event.clientY };
    if (dx || dy) { moved = true; W2IN.pointer.move(dx, dy); }
  });
  function end(event) {
    if (!last) return;
    last = null;
    report('button up', W2IN.pointer.button('left', false));
    if (!moved) report('click', W2IN.pointer.click('left'));
    event.preventDefault();
  }
  pad.addEventListener('pointerup', end);
  pad.addEventListener('pointercancel', end);
})();
</script>
</body>
</html>
'@

Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem
$archive = [System.IO.Compression.ZipFile]::Open($package, 'Create')
try {
    $utf8 = New-Object System.Text.UTF8Encoding($false)
    foreach ($item in @(@('manifest.json', $manifest), @('index.html', $html))) {
        $entry = $archive.CreateEntry($item[0], [System.IO.Compression.CompressionLevel]::Optimal)
        $stream = $entry.Open()
        $writer = New-Object System.IO.StreamWriter($stream, $utf8)
        try { $writer.Write($item[1]) } finally { $writer.Dispose(); $stream.Dispose() }
    }
} finally {
    $archive.Dispose()
}
Write-Output $package
