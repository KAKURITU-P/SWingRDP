# Phase 4　Runtimeと入力処理の検証

2026-12-12（JST）。WSA 2407.40000.4.0、Android 13（API 33）、x86_64。FreeRDP検証HostはARM64ビルドをWSAの変換環境で実行した。WSA操作はADBの試験操作。通常動作にはroot、Shizuku、システム入力注入を要求しない。Phase 4のパッケージIDと作業コピーを分け、公式Inputと既存参照リポジトリのコードは変更していない。

## 結果

| 項目 | 判定 | 実測・残件 |
| --- | --- | --- |
| Phase 1〜3検証資産 | 成功 | Phase 1・2の固定マニフェストとPhase 3の統合APKのSHA-256を照合。 |
| VN設定の収容 | 成功済み | Phase 3で別UIDの設定画面を開閉。再現手順と証跡は[Phase 3](phase3-integration.md)。 |
| VNプリセット作成ダイアログ | 失敗 | Phase 3では元のActivity側に別Windowができ、`NO_SURFACE`。Phase 4のVirtualDisplay方式ではVNのActivityを通常アプリの権限で起動できなかった。閉じる操作・IME・ドロップダウンは未検証。 |
| VirtualDisplay | 部分成功 | 540×620 pxの私有Displayを作成。公開APIの起動可否確認では通常インストール版VNが `false`。同じアプリの対照Activity起動もWSAのActivityTaskManagerが `Permission Denial`。自アプリの標準Presentationは表示でき、親SurfaceViewへのタップは親Displayで観測した。`virtual-display.log`、`presentation.log`、`virtual-display-presentation.png`。 |
| 内部／外部通信の分離 | 未成立 | 未改変VN／FX用に共通の `127.0.0.1:3390` を使う限り、Phase 4の普通のHostでも接続元UIDは `-1`。収容Input専用経路は実装していない。互換受付は明示的に有効化し、初期値は無効。 |
| 収容FX v1.0.1 | 部分成功 | 未改変FXをHost UID 10087、Runtime UID 10065に分け、540×620 pxで表示。タッチ・22回のMOVEを含むドラッグをRuntimeで処理。手動でRuntimeを再起動し、再収容・再接続を確認。通常ボタンのキー配送は単独で確認できなかった。TCPは `hello app=wingrdpad-fx` とconfig送信。設定操作では領域内に安定した編集画面を確認できなかった。追加・移動・サイズ変更・プリセット保存と読み込み・ダイアログ・変更した設定の保存は未検証。 |
| RDPの入力処理 | 部分成功 | JVMで押下解放、修飾キーの重複、旧所有者の破棄を確認。C単体試験で上限、過負荷のリセット、切替後の配送を確認。実RDP上の解放・描画・セッション維持は未検証。 |
| TCPの異常入力 | 成功 | JVMで行上限・UTF-8・フレームレートを確認。WSAで過長行と不正UTF-8による切断、次の接続のconfig受信。互換受付を無効に戻した。 |
| Inputカタログ | 部分成功 | 検証Hostにローカルファイル選択と一覧画面を実装。固定FXをアプリ私有領域から取り込む無人試験で、バージョン・署名証明書のSHA-256・APK SHA-256と一覧登録を確認。システムファイル選択UIの一連の操作は未検証。カタログはAPKを実行しない。既知VN／FXの起動・停止・切替は別の検証Runtimeに限定したADB手順で行う。 |
| Android実機・実RDP・WingRDPass RFCOMM | 未検証 | 今回はWSAのみ。実機用APKと手順を用意した。 |

FX原本は `2f8c8652dc7d19026102afa3d0b20b3e377762559cc3afe3a220a320c9a3b7a8`。カタログで読み取った現在の署名証明書のSHA-256は `7fbd1083ef5ad508424999a40fc9991db2a4a995943f552e7db7629e86a7cc1d`。許可や真正性の判断を一覧の署名表示だけで代替しない。収容ハーネスはテスト対象のファイル名・パッケージ・原本SHA-256を固定している。同じRuntime UIDを使うため、ゲスト間のアクセス制御は未実証。

## Window・フォーカス・IME

Phase 2系では `RemoteGuestContent.takeIfRequested()` がActivityのcontentのViewを取り外し、 `RemoteGuestSurfaceService` が `SurfaceControlViewHost` のwindowlessなViewツリーに追加する。ゲストのActivityと元のWindow/Activity tokenはRuntime側に残る。Hostの `SurfaceView.getHostToken()` はリモートの描画と入力の関連付けに使われる。Dialogの `WindowManager.addView()` やフレームワーク外の別Windowすべてを移すAPIは、この呼び出しには含まれない。[SurfaceControlViewHost](https://developer.android.com/reference/android/view/SurfaceControlViewHost)、[AOSP実装](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/core/java/android/view/SurfaceControlViewHost.java)

| 候補 | 収容条件と判断 |
| --- | --- |
| Dialog／DialogFragment | Dialogは通常別Window。DialogFragmentはDialogの生成とライフサイクルを管理するので、ActivityのViewだけを移してもDialogが追従する保証はない。個々のDialogを同じUI内のViewとして組み替える案は、未改変APKに対する共通の公開APIにならない。フォーカス、Android Back、IME入力対象まで同じWindowの構造で処理する必要がある。 |
| PopupWindow | アンカーのWindow token、focusable・入力方式モードやWindow種別が関わる。既存のサブウィンドウが自動的に収容されるとは判断できない。アンカー位置、クリッピング、外側タップ、戻る操作、IMEの表示位置を別に検証する。 |
| 複数SurfacePackage | Runtimeの協調コードが自分の描画面を個別に提供する構成は比較候補。未改変APKの任意の別WindowのSurface取得、順序・タッチ領域・フォーカスを管理する公開APIは今回確認できなかった。Window tokenの差し替えや秘匿Windowの表示抑制解除は行わない。 |
| VirtualDisplay／Presentation | 描画先をDisplayごとにまとめられる。WSAでは通常アプリのActivity起動権限に阻まれた。自アプリのPresentationを表示した対照試験では、親のタップは親DisplayのSurfaceViewで受けた。画面キャプチャだけで他Displayの入力・Windowフォーカス・IME・戻るが追従したとは判断しない。 |

公開APIで対応するには、ゲストのウィンドウ、入力、フォーカスを同じ表示境界で扱える構成が必要。ダイアログのタップやIMEを保証するために、システム管理の入力を横取りする実装は追加していない。[DialogFragment](https://developer.android.com/reference/android/app/DialogFragment)、[PopupWindow](https://developer.android.com/reference/android/widget/PopupWindow)、[AndroidのDisplay間Activity起動制約](https://source.android.com/docs/core/display/multi_display/activity-launch)、[Presentation](https://developer.android.com/reference/android/app/Presentation)

## 通信の比較

- 既存Loopbackの待受をRuntimeへ移しても、同じネットワーク名前空間で待受に到達する他アプリと収容Inputを、ポート番号だけで区別できない。Javaソケットの中継や書換えは、未改変APKがすべてその経路を通ることと、Runtime／ゲストの権限分離を別々に証明する必要がある。
- 署名保護Binderと実UID照合はHostとRuntimeの描画サービスに用いる。Hostも応答元UIDを照合する。準備待ちには350 ms間隔・最大8回の再要求を設け、世代が変わった要求は破棄する。Runtimeと同じUIDで走るゲストがRuntimeとして振る舞えないことの証明には使えない。実資格情報、RDP接続設定、Host内部データをBinder経由でRuntimeへ渡さない。
- VPN経由のネットワーク制限と接続元UIDの照会は、VPNに収容される通信や呼出元の観測権限に依存する。 `127.0.0.1` 接続の透過隔離を実測できた経路はない。OEMの特権機構やrootを前提にしない。このため従来TCPを明示的な互換モードとして維持する。LAN向けの待受は設けない。[ConnectivityManager](https://developer.android.com/reference/android/net/ConnectivityManager#getConnectionOwnerUid(int,%20java.net.InetSocketAddress,%20java.net.InetSocketAddress))、[Androidのアプリサンドボックス](https://source.android.com/docs/security/app-sandbox)

## 入力処理とコードの分離

`poc/phase4-integration` はPhase 3 Hostのコードを作業先へコピーし、フレーム処理・カタログ・検証用JNIを追加する。 `InputFrames` は4096文字までの改行フレーム、厳格なUTF-8、1秒の固定窓あたり1024フレームを担当し、不正JSONはサーバーで破棄する。未終端の行は適用しない。Inputの所有権と状態管理は既存の `InputDispatcher` に置く。Runtimeの停止やInput切替でRDPの開始・終了APIを呼ばない構造を維持する。

FreeRDP側の256件キューは、満杯時のマウス移動・ホイールを破棄する。キー・マウスボタン等を入れられない場合と所有者が終了・切替した場合は未送信分を捨て、次のイベントに先立って送信済みのキー・ボタンを解放する。Unicodeの押下・解放は1件のキュー項目で処理する。送信中のフレームの取り消しはできず、実ネットワークでの配達保証や実サーバーでの復旧は未検証。TCPの認証・アイドル接続占有の課題は残る。

WSAではFreeRDP JNIロード後、資格情報なしで `127.0.0.1:1` へ2回接続を試行し、両方 `ERRCONNECT_CONNECT_FAILED 0x00020006` で復帰した。WSAのMediaCodecはH.264初期化エラー `-10000` を記録した。RDP成功時のコーデック互換性は未検証。Phase 3のTLS/NLAと証明書検証の設定を維持する。既存FreeRDP 3.34.2／WinPRとOpenSSLの通知はAPKに同梱。NEXTVMの全依存・派生元の監査は正式採用前に残る。

## ビルド・無人検証・実機準備

- RuntimeはNEXTVM `f581a6642596db396a6fe606addd735979403b6b` の別チェックアウトに `poc/nextvm-phase4.patch` を適用し、Phase 2と同じSDK 35・JDK 17・Gradle 8.9で `gradlew.bat --offline :app:assembleDebug`。パッチは基準コミットへの適用をチェック済み。描画Hostは `poc/phase4-surface-host/Build-Probe.ps1`、Window対照は `poc/phase4-window-probe/Build-Probe.ps1`。
- RDP検証Hostは[Phase 3のNDK・CMake手順](phase3-integration.md)を使い、WingRDP元ソースへPhase 3のJNI差分、次いで `poc/phase4-integration/native/phase4-queue.patch` を適用し、同じディレクトリに `input_queue.h` を置いてARM64でビルド。その `libwingrdp.so` を `poc/phase4-integration/Build-Integration.ps1` の `-NativeLibrary` に渡す。成果物は開発検証用のデバッグ署名。ADB診断を利用するため、検証用APKとして扱う。
- 4つのAPKとSHA-256は `.git/phase4/artifacts/`。物理端末では `adb -s <serial> install -r <APK>` で対象を明示する。Runtimeと描画Hostは同じ署名。検証Hostは別アプリ。Android 13 / API 33以上とARM64をFreeRDP検証APKの条件にする。
- 公式APK原本をADBで一時配置し `adb shell run-as dev.swingrdp.phase4.runtime mkdir -p files` の後、 `adb shell run-as dev.swingrdp.phase4.runtime cp /data/local/tmp/<APK名> files/swingrdp-fx.apk`（VNなら `swingrdp-vn.apk`）で検証データとして配置。SHA-256を照合する。 `adb shell am start -W -n dev.swingrdp.phase4.runtime/com.nextvm.app.SwingRdpStageOneActivity --es input fx --ez remote true` を実行し、 `guest content ready` 後に `adb shell am start -W --activity-single-top -n dev.swingrdp.phase4.host/.ProbeActivity`。切替は検証Runtimeだけを `am force-stop` し、 `--es input vn` または `fx` で再起動する。自動クラッシュ復帰と画面外の別Windowへの対処は別試験。
- 物理端末では `adb shell pm list packages -U dev.swingrdp.phase4`、 `adb logcat -d -s SWingRdpPhase2Host SWingRdpPhase2Runtime SWingRdpExternal SWingRDP4-Windows SWingRDP4-Catalog SWingRDP3 SWingRDP3-Input WingRDP`、 `adb shell dumpsys window windows`、画面キャプチャを保存する。実タッチで画面内のFX/VN操作、入力先、別WindowとIME、縦横・density・Insetsを記録する。WSAのタッチ座標は機種に合わせて取り直す。
- FreeRDP試験は管理下のRDP先を用意できた時点で、信頼済み証明書と一致するホスト名を使い、描画・入力・証明書拒否を確認する。通常インストール版Inputで独立した実RDP経路を試せる。収容Inputを同一RDPセッションで切り替える試験には、RDPとRuntimeのUI統合が必要。WingRDPassのRFCOMMは[Phase 3の手順](phase3-integration.md)に沿って、Bluetooth → TCPを実機で検証し、再接続と切断時の解放をサーバー側にも照合する。

## 採用判断

**NEXTVMの正式採用は引き続き保留。** 未改変FXの別UID描画と基本入力には範囲を広げられた。未改変VNの別Window、編集とIME、内部・外部の認証境界、実機・実RDPとライセンス監査が残る。RDP専用Hostと明示TCP互換モードは、この方式の採否と独立して検証を進められる。


## 別Window要件の追記

27:31を超えるDialog・IME・PopupWindowの表示を許容する。WSAでの前面化、文字入力、終了の結果は[別Windowとフォーカスの追試](phase4-window-followup.md)。この追試は上表の後に実施した。
