# Phase 3　統合検証

2026-12-12（JST）。実測環境はWSA 2407.40000.4.0、Android 13（API 33）、端末ABI x86_64、ARM64変換対応。物理端末と、証明書を正しく検証できる実RDP接続先は今回の試験環境で利用できなかった。

## 検証結果

| 項目 | 判定 | 証跡 |
| --- | --- | --- |
| Phase 2の基準点 | 成功 | `.git/baselines/phase2-separate-uid/` の19ファイルをSHA-256で照合。Phase 1の基準点も保持した。 |
| 別UIDの設定画面と復帰 | 成功 | Host UID 10052、Runtime UID 10048。未改変VN v1.0.1で「キー割り当て設定」を開き、閉じるボタンで通常画面へ戻った。両画面は540×620 pxの27:31領域内。 `settings-repeat.png`、`settings-return.png`、`settings-return.log`。 |
| プリセット作成ダイアログ | 失敗 | 「新規」でRuntime UIDの別 `APPLICATION` Windowを生成。親は元のRuntime Window、フレームは864×190 px、描画面なし（`NO_SURFACE`）。埋め込み画面上では表示・操作できなかった。採取画像では領域外に表示されず、別Windowの座標は領域を超えていた。 `dialog-attempt.png`、`dialog-windows.log`。 |
| ドロップダウン・IME | 未検証 | ドロップダウン試行では表示・操作の証跡を採れなかった。プリセット名入力の試行でWSAのInputMethod Windowには描画面がなく、テキスト入力の成立を確認できなかった。 |
| タッチ・ドラッグ・Runtime再起動 | 部分成功 | 設定の開閉タッチと、検証プロセスを停止・再起動して再収容を確認。通常面のドラッグはPhase 2の再現基準。長押し、複数指、ゲスト異常終了からの自動復帰、Androidの戻る、別Activity遷移、サイズ変更、回転、テーマ、Foldは未検証。 |
| 従来TCPの明示受付 | 成功 | 初期状態と無効化後はconnection refused。明示有効時は制御クライアントが接続・再接続でconfigを受信。WSAの通常Hostから受理したソケットの接続元を診断した値は `uid=-1`。 `legacy-toggle.log`。 |
| 収容VN専用の通信経路 | 未成立 | 現状の収容VN・外部クライアントは同じループバック・未認証プロトコル。従来受付を無効にすると、収容VNが使用できる経路も閉じる。 |
| FreeRDPの統合ビルド | 成功 | ARM64用ネイティブライブラリを再ビルドしたHostをWSAにインストールし、JNIの読み込みを確認。資格情報なしで `127.0.0.1:1` への接続を2回実行し、いずれも `ERRCONNECT_CONNECT_FAILED (0x00020006)`。失敗後に新規接続を開始できた。 `native-final.log`、`native-smoke.log`。 |
| 切替時のInput状態 | 部分成功 | JVMの記録用送信先で、所有者切替・切断による押下解除、明示Ctrlとキーの修飾フラグの重複、旧所有者の破棄、マウス移動・クリック・ホイール・Unicode、同一送信先への継続を確認。 |
| 実RDP描画・操作・セッション維持 | 未検証 | 今回のAPKではFreeRDP Hostと別UID描画の検証アプリは独立。実セッション、VN→FX→Runtime再起動→外部→内部の連続試験、およびリモート側での押下解放には、統合配置と試験サーバーが必要。 |
| 物理端末・Bluetooth RFCOMM | 未検証 | ADBに接続された端末はWSA。実機の手順は下記。 |

証跡は `.git/phase3/` に保存。通常インストールInputの順次起動・接続は `installed-inputs.log`。統合Hostのアイドル時実測はPSS 46,623 KiB、RSS 155,328 KiB（JNIロード済み、RDP未接続、1回測定）。Phase 2のRuntime APKは19,882,338 bytes。実RDP中のCPU、Runtimeの追加RAM、展開後のストレージ、描画負荷は未計測。

## 通信と権限の境界

- 従来のTCP受付は初期無効、IPv4ループバック限定、一度に1接続。署名・鍵を持たないhelloは情報の自己申告として扱う。configを受け取れることも認証を意味しない。診断用の `SET_LEGACY` と、固定ループバック宛ての `TEST_LOCAL_REFUSAL` はActivityが動作中だけ登録し、OSの `android.permission.DUMP` を要求する。製品UIでは診断操作を含めない。[公開Input Protocol](https://github.com/KAKURITU-P/WingRDP/blob/f2656aa0c01b873eceffe755f3270c03134f9019/docs/INPUT_PROTOCOL.md)
- `ConnectivityManager.getConnectionOwnerUid` は呼出元の観測権限に依存し、WSA実測ではこの接続のUIDを得られなかった。Unixドメインソケットではピア資格情報を得られるが、配布VNは変更できないTCPソケットを使う。同じネットワーク名前空間の別ローカルポートも接続者の認証には使えない。VPNによるゲストの外部通信制限と、`127.0.0.1` の透過中継は実装・実測していない。[Android ConnectivityManager](https://developer.android.com/reference/android/net/ConnectivityManager#getConnectionOwnerUid(int,%20java.net.InetSocketAddress,%20java.net.InetSocketAddress))、[LocalSocket](https://developer.android.com/reference/android/net/LocalSocket#getPeerCredentials())
- Runtime→Hostを署名付きBinderで区切る方式は、Runtime自身の署名とUIDの確認に使える。現行NEXTVMではゲストがRuntimeと同じUIDで動くため、信頼できるブリッジとそのゲストを、Runtimeの署名権限だけで区別できない。Phase 2の描画サービス拒否とHost私有ダミーファイルへのアクセス拒否は、その試験の対象範囲に限る。資格情報およびRDP設定はHostに留める。ゲスト別データ・Runtime権限・公開コンポーネント・Binder・外部Intent／ネットワークの包括試験は残る。[Android Application Sandbox](https://source.android.com/docs/security/app-sandbox)
- TCP検証用Hostには4096文字のフレーム上限、毎秒1024フレームの上限、不正JSONの破棄、接続解除時の押下解放を実装。接続占有、キュー飽和、レート制御や他のHostアプリからの接続の耐性は別途検証する。FreeRDPの元来の256件リングバッファは満杯時に古いイベントを上書きするため、実RDPで押下解放が保持される保証は残課題。並行イベントとキー解放を含めて試験する。

## FreeRDPとInput互換性

WingRDPの固定コミット `f2656aa0c01b873eceffe755f3270c03134f9019` からCMake/JNI・ARM64のFreeRDP 3.34.2／WinPRを使用。OpenSSL 1.1.1wはWingRDPの同梱通知に基づくバージョン。ビルド済みFreeRDP/WinPRのSHA-256をリンク用prefixの実体と照合した。WingRDP、FreeRDP、OpenSSLのライセンス・通知をAPK内の `assets/licenses/` に同梱した。Android ABI追加、OpenSSL更新と配布条件・依存の再監査は公開前に必要。

証明書の無条件受諾と証明書無視設定を外し、FreeRDPの検証に委ねる。検証を通らずコールバックに到達した証明書は拒否する。NLA/TLSを有効とし、旧RDP Securityへの降格とクリップボード転送を無効にした。信頼済みCA・不一致証明書・未信頼証明書・誤った認証情報の各試験には、管理下のRDPサーバーを用意する。自己署名を無条件受諾する経路は設けていない。

Hostは `RdpController` が接続とSurface、`LoopbackInputServer` がTCP、`InputDispatcher` が所有者と押下状態を管理する。Inputの切断・所有者変更はRDPの開始／終了APIを呼ばない。最小実装は既存のkey、tapmod、mouse、btn、tap、scroll、BMP unicodeとconfigを対象にし、`display_touch` と `disconnect` は対象外。Display Activity再生成やSurface破棄後のRDP維持は未対応。公開プロトコル自体に変更を加えていない。

| Input | 確認した範囲 |
| --- | --- |
| 収容VN v1.0.1 | Phase 2で接続、キー、マウス、ドラッグ。Phase 3で設定を開閉。プリセット作成の別Windowは失敗。 |
| 通常インストールVN／FX v1.0.1 | Phase 3 Hostで通常インストール済みのVN・FXを順に起動し、各起動直後に1接続の受理を記録。Phase 2のFXではhelloとHost側のconfig送信を確認。Phase 3でのconfig適用、収容FX、ジェスチャー／長押し／プリセット管理、RDPへの実配送は未検証。 |
| WingRDP同梱サンプル | Phase 3 Hostでも起動直後のTCP接続受理を確認。Phase 2でhello、A、クリック、スクロール、再起動後の接続。サンプル側にconfigの読み取り処理はない。Phase 3の実RDPへの配送は未検証。 |
| 任意TCPクライアント | Phase 3で2回の接続でconfig受信。Phase 2ではキー、マウス、スクロール、切断による解放も観測。 |
| WingRDPass・旧TCP公式Input | WingRDPassはソース確認済み。RFCOMMの実通信と旧TCP公式Inputは未検証。 |

## ビルドと切り戻し

- Phase 2の固定先 `.git/baselines/phase2-separate-uid/` にHostソース、ビルド用スクリプト、NEXTVMパッチ、署名済みHost／Runtime／サンプル、スクリーンショット、検証ログ、`SHA256SUMS`、依存カタログ、Gradle wrapper設定を保存。Phase 2はNEXTVM `f581a6642596db396a6fe606addd735979403b6b`、Gradle 8.9、AGP 8.7.3、Kotlin 2.0.21、HiddenApiBypass 6.1、JDK 17・SDK 35。Runtimeはクリーンコピーで `git apply <nextvm-phase2.patch>`、`gradlew.bat :app:assembleDebug`。Hostは保存済み `phase2-host/Build-Probe.ps1` を使い、両者同じデバッグ署名を選ぶ。APKを使う切り戻しはハッシュ照合後に、同じデバッグ署名で対象の検証アプリIDにインストールする。[Phase 1](phase1-baseline.md)、[Phase 2](phase2-uid-and-input.md)
- Phase 3は `poc/phase3-host/`。WingRDPの単独チェックアウトから `main-client/src/main/cpp/{wingrdp.c,CMakeLists.txt}` を別の作業ディレクトリにコピーし、そこで `wingrdp-phase3.patch` を適用する。適用チェック済み。Phase 3 APKは `.git/phase3/host-build/phase3-host-debug.apk`、SHA-256 `02e434dba9dd9364f1bdad6d6782a4394dd0a0e87add0178102c6de0df6f6f84`（17216603 bytes）。ビルドはAndroid SDK 35、Build Tools 34.0.0、JDK 17、NDK 29.0.14206865、CMake 3.22.1、Ninja。FreeRDP install prefixには同じ3.34.2のヘッダーと同一ハッシュのARM64ライブラリを使う。
- JVMの検証は `javac -d <一時ディレクトリ> <InputDispatcher.java> <test/InputDispatcherTest.java>` と `java -cp <一時ディレクトリ> dev.swingrdp.integration.InputDispatcherTest`。入力テストはRDPネットワークを開かない。

```powershell
# パスは各検証環境に合わせる
git -C $nativeSource apply --check $nativePatch
git -C $nativeSource apply $nativePatch
& $cmake -S $nativeSource -B $nativeBuild -G Ninja "-DCMAKE_MAKE_PROGRAM=$ninja" `
  "-DCMAKE_TOOLCHAIN_FILE=$ndk/build/cmake/android.toolchain.cmake" `
  -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-28 -DCMAKE_BUILD_TYPE=RelWithDebInfo `
  "-DFREERDP_INSTALL_ROOT=$freerdpPrefix"
& $cmake --build $nativeBuild
& .\poc\phase3-host\Build-Host.ps1 -AndroidSdk $androidSdk -WorkDirectory $hostBuild `
  -WingRdpCheckout $wingRdpCheckout -NativeLibrary "$nativeBuild/libwingrdp.so" -DebugKeystore $testKey
```

`$nativeSource` はコピーしたCMake/JNIのディレクトリ、`$nativePatch` は絶対パス。署名鍵・資格情報は成果物に含めない。

## Android実機での確認手順

1. ARM64・Android 13以降を用意する。これはPhase 3 Hostの検証用ビルド条件。実機での対応範囲は未確定。Phase 3 Hostは通常権限 `INTERNET` と `ACCESS_NETWORK_STATE`、Phase 2はHost・Runtime間の署名権限を使う。ADBは診断とPhase 2検証用の初期配置に使用する。
2. `adb devices -l` で実機シリアルを確認。配布した3 APKのSHA-256を照合し、同じ署名のPhase 2 HostとRuntimeを `adb -s <端末> install -r <APK>` でインストールする。Phase 3 Hostも個別にインストールする。Runtimeを起動する前に、公式VN v1.0.1のSHA-256 `02a0a78f30f2b2ebed90913ec85fa8f5e31ef49d029d741d9ae3efd942fe7c2b` を照合。 `adb push <公式VN.apk> /data/local/tmp/swingrdp-vn.apk` の後、 `adb shell run-as dev.swingrdp.phase2.runtime mkdir -p files` と `adb shell run-as dev.swingrdp.phase2.runtime cp /data/local/tmp/swingrdp-vn.apk files/swingrdp-vn.apk` を実行する。通常インストールでのVN／FXは公式署名付きAPKを用いる。Phase 2 Runtimeの取り込みは固定VN向け。FXの収容やローカルAPKの任意取り込みUIは未実装。
3. `adb shell am start -W -n dev.swingrdp.phase2.runtime/com.nextvm.app.SwingRdpStageOneActivity --ez remote true`。Runtimeログの `guest content ready` 後に `adb shell am start -W -n dev.swingrdp.phase2.host/.ProbeActivity`。 `adb shell pm list packages -U` でUIDを比較。物理タッチで設定開閉、ドラッグ、長押し、プリセット編集・メニュー・IME・戻る・回転・画面サイズ変更を試し、描画領域外への表示も記録する。期待値は別UID、27:31、設定の開閉。ダイアログはWSAで失敗しているため実機でも個別に判定する。
4. Phase 3 Hostで管理下のRDPホスト名、ポート、試験ユーザー、パスワードを入力しConnect。サーバー名が一致し、FreeRDPから信頼できる証明書を使う。別名・未信頼証明書・無効資格情報からの接続は拒否されることを別々に確認する。Legacy local TCPを利用者が明示的に有効にした状態で、通常インストールのVN・FX・同梱サンプルのうち1つずつ起動。実RDP上でキー・修飾キー・マウス・スクロール・BMP Unicodeを観察し、クライアントの停止・再接続により押下状態が残らないことを確認する。切替中の接続維持はサーバー側の接続ログと描画を照合する。収容VNとFXの連続切替は、同じHostに収容とRDPを統合してから行う。
5. WingRDPassはペアリング済みRFCOMM試験機と `Bluetooth → TCP` 方向を使い、Host側のTCP有効／無効、往復、切断、再接続、キー解放を実RDPで記録する。反対方向のローカルTCP待受はHostの3390と競合するため、この同端末構成では別の試験とする。[WingRDPassの実装](https://github.com/KAKURITU-P/WingRDPass/blob/7e79bed34426ce254ebd4dbed8fa74ee90374594/app/src/main/java/com/kakuritu/wingrdpass/BridgeService.kt)
6. `adb logcat -d -s SWingRdpPhase2Host SWingRdpPhase2Runtime SWingRDP3 SWingRDP3-Input`、 `adb shell dumpsys window windows`、 `adb shell dumpsys meminfo <検証パッケージ>`、画面キャプチャを保存する。ログや画像に実資格情報を含めない。試験を終了したら互換受付をオフにし、一時配置したVNファイルを消す。検証アプリのデータを破棄できる場合だけ、 `adb uninstall dev.swingrdp.integration`、 `adb uninstall dev.swingrdp.phase2.host`、 `adb uninstall dev.swingrdp.phase2.runtime` を対象端末で実行する。

## NEXTVM採用判断と次の検証

**正式採用は保留。** 未改変VNの基本描画、別UID、設定の開閉は確認済み。元Activityに属する別WindowとIME、未改変Input用の認証された通信境界、Runtimeとゲストの権限分離、物理端末、FX収容、CPU／RAM／ストレージは採用判断に必要。Root・Shizuku・システム入力注入は通常動作に含めない。

NEXTVM本体とPhase 2で確認した直接依存にはApache 2.0表記がある。取り込むファイルの派生元、APK内の前ビルド物、推移依存とNOTICEの全監査は継続する。検出回避やアプリ偽装を統合要件にしない。既存NEXTVMパッチは再現用に保持。正式候補では使用するhookと権限を狭め、ゲスト単位の境界を証明する。NEXTVMやQEMUを将来交換しても、RDPと外部TCPの実装を独立させる。

優先する追加作業は、①ウィンドウトークンとIMEを扱える収容方式の比較、②配布VNのソケットを元のAPKのまま安全な経路へ導く可否の実証、③実RDPで証明書・描画・入力配送の確認、④同一RDPセッションでの切替、⑤Input署名／SHA-256の表示と明示起動を行う取り込み・管理、⑥実機とRFCOMM。ランチャーは取得元不明のAPKを自動実行せず、任意のAPKを受け入れる前にゲスト分離とRuntimeの権限を検証する。
