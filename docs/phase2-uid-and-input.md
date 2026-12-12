# Phase 2　別UIDの収容とループバック入力

2026-12-12（JST）。実測環境 WSA 2407.40000.4.0、Android 13、API 33、x86_64。ADBに映った端末はWSAのみ。公式VN v1.0.1はPhase 1と同じSHA-256。成功済み検証APK・パッチ・ログを再利用できるように固定した。[Phase 1の基準](phase1-baseline.md)

## 別UIDの描画と操作

| 検証 | 結果 |
| --- | --- |
| 同じHostウィンドウへの描画 | 成功。Host UID 10052、NEXTVM Runtime UID 10048。RuntimeのゲストActivityが作ったVNのViewをSurfaceControlViewHostでホスト側のSurfaceViewに取り付けた。各APKは別パッケージ。ウィンドウ1280×720 px、Input 540×620 px（27:31）。HostウィンドウのHAS_DRAWN、SurfaceFlingerのSurfaceControlViewHostレイヤーと、WSAのscreencapを照合した。 |
| Android入力配送 | 成功。ADBのテストタップとドラッグを送信。MotionEventはHostの入力配送を経てRuntimeまで到達し、Runtimeがタップと21回のACTION_MOVEを含むドラッグを処理した。PoCの運用に入力注入権限は使っていない。 |
| 設定・画面遷移・ダイアログ | 設定ボタンとプリセット付近へのタップはRuntimeに届いた。WSAのフォーカスが外れる試行があり、切替後の設定画面や別Windowのポップアップ・ダイアログがHost内に収まることは実証できなかった。Phase 1の同一UIDで確認した設定操作とは別結果。IME、戻る、アプリ内Activity遷移、回転、設定保持も未検証。 |
| 私有ファイル | HostがMODE_PRIVATEで作成したダミー秘密をRuntimeのプロセスから開くとENOENT。Hostの作成ログとRuntimeの結果を照合。実認証情報を使ったテストではない。 |
| サービスの接続制限 | Surfaceサービスに署名権限を要求し、Runtime側でMessengerの送信元UIDをHostの実UIDと照合。ADBシェルから直接サービスを起動すると署名権限エラーで拒否された。 |

描画面が分かれていてもゲストはNEXTVM Runtimeと同一UIDで走る。ゲストがRuntimeの権限や他ゲストのデータへ到達できる範囲、Binderの悪用耐性、漏えい防止、複数インスタンスごとのトークン破棄は未検証。実用品ではRuntimeの権限を必要最小限にし、Hostの資格情報やファイルをRuntimeへ渡さない。検証コードは単一ゲストスロットで、起動と切替は診断手順で行った。

別パッケージ化の初回は、NEXTVMの旧ホスト名を使う設定プロバイダ呼出しが失敗してゲストがクラッシュした。実際のRuntimeパッケージ名に統一して再検証した。Host側のJDKファイルAPIの一部もWSA Android 13で使えず、標準AndroidのMODE_PRIVATEファイル作成に置き換えた。描画受渡しは標準Android APIだが、NEXTVMによるActivity生成は引き続き非SDK APIに依存する。[SurfaceControlViewHost](https://developer.android.com/reference/android/view/SurfaceControlViewHost.html)・[Androidのアプリサンドボックス](https://source.android.com/docs/security/app-sandbox)

## Input Protocolと競合

Hostの診断サーバーをAndroid内の `127.0.0.1:3390` にのみバインドした。ADB reverseは使用しない。初期状態の接続拒否、明示的な有効化時のconfig受信、無効化後の接続拒否を確認。初回のActivity起動引数方式は、タスク復元で古い引数を再実行し得たため、最終版はActivityと独立した署名相当のDUMP権限付きテスト受信器からのみ切り替える。プロセス再起動時はオフ。

| 入力経路 | 実測・残件 |
| --- | --- |
| 別UIDに収容した公式VN v1.0.1 | Android内ループバックからhello、Hostからのconfig送信を確認。VNでconfig適用とキー・マウス送信を確認したのはPhase 1。Phase 2の別UIDでの設定反映と全操作の往復は未検証。 |
| 通常インストールした公式FX v1.0.1 | 無改変の署名済みAPKが接続しhello。Hostのconfig送信までを確認。FX側のconfig適用、長押し、ジェスチャー、プリセット管理、設定遷移、再接続は要実測。 |
| WingRDP同梱Inputサンプル | 固定した本家ソースのサンプルをソース無改変でビルド。hello、Aの押下・解放、左クリック、スクロールを観測。受付再有効化後にサンプルを起動し、接続を再確認した。サンプルはconfigの読み取り処理を持たず、自然再接続は別試験。 |
| 任意の互換実装 | ADBコマンドの行クライアントでconfig受信、Ctrlフラグ付きA、押下したマウスボタン、マウス移動、スクロールを確認。切断後に保持キーとボタンの解放を診断出力で確認。 |
| WingRDPass | コード上、Bluetooth受信からTCPへ渡す方向は同じループバック宛て。逆方向は同じポートを待ち受けるため同一端末で競合する。ペアリングしたRFCOMM端末を使う実測は未実施。 |
| 旧TCP公式Input | 優先対象の終了後に必要性を判断する。今回の実測対象外。 |

同時接続は先に確立した接続を所有者とし、2本目を閉じる動作を実測した。Runtimeの強制停止時にHost PID 9755が維持され、別クライアントが次の所有者になった。実RDPエンジンは接続しておらず、解放ログはRDP側へキーを送った記録ではない。RDP接続の継続や修飾キーの実解放は、別のエンジン統合試験で確認する。

従来プロトコルのhelloは自己申告。ループバックでも第三者の通常アプリが接続でき、同じソケットでは「収容VNだけ許可」と「他アプリを拒否」を保証できない。今回の受付オフは旧式TCPを利用する収容VNにも作用する。製品で内蔵・外部の受付を独立させる場合は、認証付き新経路か、検証可能な個別経路が必要。後から認証方式を追加する場合はバージョン付きの交渉を設計し、従来Input対応の明示設定を残す。LANには公開しない。[既存Input Protocol](https://github.com/KAKURITU-P/WingRDP/blob/f2656aa0c01b873eceffe755f3270c03134f9019/docs/INPUT_PROTOCOL.md)・[WingRDPassの通信実装](https://github.com/KAKURITU-P/WingRDPass/blob/7e79bed34426ce254ebd4dbed8fa74ee90374594/app/src/main/java/com/kakuritu/wingrdpass/BridgeService.kt)

## 再現と実機

- HostソースとSDKビルド手順は `poc/phase2-host/`。Runtimeの検証用差分は `poc/nextvm-phase2.patch`。別のNEXTVM作業コピーのコミット `f581a6642596db396a6fe606addd735979403b6b` に適用する。元コピーでパッチ適用チェック済み。RuntimeはGradle 8.9、JDK 17、SDK 35で `:app:assembleDebug`、Hostは同じデバッグ署名と `Build-Probe.ps1` を使用する。署名鍵は配布物に含めない。
- ローカル試験APK、ハッシュ、WSAの証跡は `.git/phase2/`。HostとRuntimeを同じ署名でインストールする。公式VN V1.0.1をADBで一時ディレクトリに置き、`run-as dev.swingrdp.phase2.runtime` で `files/swingrdp-vn.apk` にコピーしてSHA-256を照合する。
- Runtime起動は `adb shell am start -W -n dev.swingrdp.phase2.runtime/com.nextvm.app.SwingRdpStageOneActivity --ez remote true`。`guest content ready` の後に `adb shell am start -W -n dev.swingrdp.phase2.host/.ProbeActivity`。`adb shell pm list packages -U` と `adb logcat -s SWingRdpPhase2Host SWingRdpPhase2Runtime` で別UID、540×620相当の27:31（実機では寸法可変）、描画、秘密ファイルのアクセス不能を確認する。署名の不一致、見える範囲からのはみ出し、ゲスト停止時のHost終了は失敗。
- 外部受付は `adb shell am broadcast -a dev.swingrdp.phase2.SET_EXTERNAL -n dev.swingrdp.phase2.host/.ExternalInputControl --ez enabled true`。終了時は同じコマンドで `false`。未有効時・無効化後は接続拒否、有効時はconfigと選択したクライアントのhelloを確認する。
- 実機では物理タッチで設定の開閉・ドラッグ・プリセットのポップアップを確認し、IME、縦横切替、Fold、アプリ切替後の再表示を試す。別UIDのアプリ間アクセスは同じダミー秘密で確認する。WSAの結果を実機互換性の根拠にはしない。

## 採用判断

**保留**。別UIDで表示と基本タッチ配送は成立した。ダイアログ・Activity遷移の収容、ランタイム側の最小権限、実機互換性、RDPエンジンとの接続維持・押下解放は別に実証が必要。独自コードはApache 2.0を前提とする。NEXTVM本体のLICENSEと、HiddenApiBypass 6.1、Hilt、Gson、Timber、Kotlin Coroutines、Coil、AndroidX Coreの配布POMを確認し、いずれもApache 2.0表示。全推移依存、出典、NOTICE、公開時の配布条件は正式採用前に確認する。QEMU方式は比較対象に残す。

