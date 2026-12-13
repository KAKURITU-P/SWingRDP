param(
 [Parameter(Mandatory)][string]$AndroidSdk,
 [Parameter(Mandatory)][string]$SigningKeystore,
 [Parameter(Mandatory)][string]$SigningPasswordFile,
 [Parameter(Mandatory)][string]$WorkDirectory,
 [string]$InputApksDirectory,
 [string]$RuntimeCandidate
)
$ErrorActionPreference='Stop'
$dir=(New-Item -ItemType Directory -Force $WorkDirectory).FullName
$test=Join-Path $PSScriptRoot '../app/src/test-device'
$android=Join-Path $AndroidSdk 'platforms/android-35/android.jar'
$t=Join-Path $AndroidSdk 'build-tools/34.0.0'
New-Item -ItemType Directory -Force "$dir/classes","$dir/dex" | Out-Null
javac -encoding UTF-8 -classpath $android -d "$dir/classes" "$test/LocalSmoke.java" "$test/RuntimeSmoke.java" "$test/RuntimeInstallSmoke.java" "$test/GuestUpdateSmoke.java" "$test/WorkspaceSmoke.java"
if($LASTEXITCODE -ne 0){exit $LASTEXITCODE}
jar --create --file "$dir/classes.jar" -C "$dir/classes" .
& "$t/d8.bat" --min-api 33 --lib $android --output "$dir/dex" "$dir/classes.jar"
if($LASTEXITCODE -ne 0){exit $LASTEXITCODE}
& "$t/aapt2.exe" link -I $android --manifest "$test/AndroidManifest.xml" --min-sdk-version 33 --target-sdk-version 34 -o "$dir/base.apk"
if($LASTEXITCODE -ne 0){exit $LASTEXITCODE}
$assets = (New-Item -ItemType Directory -Force "$dir/assets").FullName
if (!(Test-Path "$assets/loopback-tls.p12")) {
    keytool '-J-Dkeystore.pkcs12.legacy' -genkeypair -alias loopback -keyalg RSA -keysize 2048 -dname 'CN=127.0.0.1' -ext 'SAN=ip:127.0.0.1' -validity 30 -storetype PKCS12 -keystore "$assets/loopback-tls.p12" -storepass local-test-only
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
}
$jarArguments = @('--update', '--file', "$dir/base.apk", '-C', "$dir/dex", 'classes.dex',
    '-C', "$dir", 'assets/loopback-tls.p12')
if ($InputApksDirectory) {
    foreach ($name in @('WingRDPad-VN.apk', 'WingRDPad-FX.apk', 'WingRDP-Input-v1.2.10.apk', 'Compatibility-Fixture.apk','Guest-Update-v1.apk','Guest-Update-v2.apk','Guest-Update-v3.apk')) {
        if (!(Test-Path (Join-Path $InputApksDirectory $name))) { continue }
        Copy-Item -LiteralPath (Join-Path $InputApksDirectory $name) -Destination $assets
        $jarArguments += @('-C', $dir, "assets/$name")
    }
}
if ($RuntimeCandidate) {
    Copy-Item -LiteralPath $RuntimeCandidate -Destination "$assets/Runtime-Candidate.apk"
    $jarArguments += @('-C', $dir, 'assets/Runtime-Candidate.apk')
}
jar @jarArguments
& "$t/zipalign.exe" -f 4 "$dir/base.apk" "$dir/aligned.apk"
if($LASTEXITCODE -ne 0){exit $LASTEXITCODE}
& "$t/apksigner.bat" sign --ks $SigningKeystore --ks-key-alias swingrdp --ks-pass "file:$SigningPasswordFile" --out "$dir/local-smoke.apk" "$dir/aligned.apk"
exit $LASTEXITCODE
