# C案の研究引き継ぎ

## 目標と境界

インストールするAndroidパッケージは一つ。Hostと未信頼Inputコードは別Linux UIDとし、OSで権限と私有データを隔離する。署名済みRuntimeをHostに同梱して別途インストールする製品のA案は、Androidでは2パッケージのまま。C案では未改変VN・FX・旧Inputを参考に、Android 13〜16の通常端末でActivity、Resources、XML、View、Dialog、PopupWindow、IME、永続化、既存Input Protocolの互換性を調べる。標準Androidを再利用し、ゲスト側フックをセキュリティ境界にしない。

RDP資格情報、証明書信頼、承認記録、Host私有ファイル、RDPセッションは信頼済みHost側に置く。ゲストに任意のパス、ソケット、特権Binder、OS権限を渡さず、許可された操作とデータの範囲をHostが独立に検証する。root・SELinux変更・特権権限は前提にしない。

## Android 16実測と制約

| 項目 | 到達点 |
| --- | --- |
| `isolatedProcess` とコード実行 | 1 APKの検証アプリでHostとワーカーのUIDが分離。限定Binder、read-only DEX、外部コード実行を確認。Hostの合成テストファイルは読み書きとも `ENOENT`、ワーカーは `INTERNET` 権限なし、IPv4ソケット生成 `EACCES`。 |
| Activityと標準UI | 未改変Fixture APKの原本DEXからActivityオブジェクトを生成できた。Windowなし。通常起動用の最小プローブは端末で `NullPointerException`、公開Instrumentationでの接続は隔離呼び出しの `SecurityException`、ゲスト `onCreate` 前。Androidの標準Viewは `ViewConfiguration` コンストラクタの `NullPointerException`、XMLは `InflateException`。独立Dialogは隔離呼び出しで拒否、Popup/IMEはViewの生成より先へ到達しなかった。正確なサービス依存の全列挙は未実施。 |
| Surfaceと入力 | `SurfaceControlViewHost` はA142で `OutOfResourcesException`。同時に `SurfaceFlingerAIDL` へのSELinux拒否を採取。別経路で一枚の224×80ソフトウェアBitmapをHostへ送り、試験座標をBinderで返す操作は成功した。標準Viewのボタン状態やWindow・IME互換には到達していない。 |
| 永続化とIPC | Hostが決めたキー・領域に限るブローカーで、スコープの分離、プロセス再起動後の読み戻し、偽のスコープ指定の拒否を確認。旧JSON形式のキー・相対マウス2種をダミー受け口へ送り、不正UTF-8・複数行・サイズ超過等を拒否し、キー解放を確認。未改変APKのSharedPreferences・SQLite・TCPソケットを透過接続する仕組みは未成立。 |

## 比較と次の研究

- 現行NEXTVMのスタブActivityは通常権限のRuntime UIDと正規Activity起動に依存する。コード・リソース・リソース探索の資産は再利用候補。隔離UIDへそのまま移してActivity・Windowを維持できると判断する証拠はない。
- WindowlessWindowManagerもViewRootImpl、SurfaceControl、入力チャネルと関連する。単なるSurface転送ではActivityのライフサイクルを移せない。A案の別UIDWindow実験は通常UIDでの結果。
- Boxifyは旧AndroidでTarget/Brokerにより未改変APKを実行した。論文4.2・4.3、図5〜8のライフサイクル転送と権限分離を参考にする。現在のSDKでの再現性は未確認。SDK Runtimeは専用の `sdk_sandbox` ドメインとSDK向けContextを前提にする。Chromiumは制限付きIPCと描画／合成の分離を参考にできる。Layoutlibはデスクトップ向けFramework変更を含み、そのまま実機で使う候補ではない。WebViewはWeb向け、AVF/Microdroidはペイロードと利用条件が異なる。
- 再開する場合はC1 `ViewConfiguration` の完全な例外と最小の読取依存、C2 Choreographerの単発・反復コールバック、C3 detached Viewのレイアウト・入力・クリック・フォーカス・遅延処理を独立に測る。標準ViewRootImplを使える場合のみ正規初期化を広げる。実質的なWMS再実装、ARTへの不安定な介入、隔離の弱体化が必要なら結果を記録して停止する。VN／FX評価は一般FixtureのUI成立後。

## 保存先と参照

- ローカル `experimental/isolated-runtime` は `9177a4d`（UID/Dex）、`cef6df5`（Surface制限）、`f607e86`（ソフトウェアフレーム）、`8108ad3`（Activity）、`6a1a211`（ブローカー）。同ブランチの `experiments/isolated-runtime/README.md` と `BROKER-RESULTS.md`。テストAPKと撮影結果はローカルの既存出力に保持。元のBoxify PDFはチャット添付の `sec15-paper-backes_1_.pdf`。
- [Boxify論文ページ](https://www.usenix.org/conference/usenixsecurity15/technical-sessions/presentation/backes) · [Chromium Android sandbox](https://chromium.googlesource.com/chromium/src/+/main/docs/security/android-sandbox.md) · [SDK Runtime](https://developer.android.com/design-for-safety/privacy-sandbox/reference/sdksandbox/SdkSandboxManager) · [Layoutlib](https://android.googlesource.com/platform/frameworks/layoutlib/)
- [AndroidのisolatedProcess](https://developer.android.com/guide/topics/manifest/service-element#isolated) · [AOSP Activityの起動チェック](https://android.googlesource.com/platform/frameworks/base/+/a113e9971a714f56e8d187742cc432add19b7d93/services/core/java/com/android/server/wm/ActivityTaskManagerService.java#1115) · [Android 16 WindowlessWindowManager](https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/android16-release/core/java/android/view/WindowlessWindowManager.java)
