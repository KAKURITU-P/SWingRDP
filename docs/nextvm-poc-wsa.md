# NEXTVM 最小PoCの検証記録

2026-12-12（JST）。NEXTVMは軽量方式の実証候補。正式採用は保留。

## WSAのADB復旧

WSA 2407.40000.4.0 x64では開発者モードが有効だった。設定画面の「システム」から「ファイル」を開き、Android側を起動した後、WindowsのADBから `adb connect 127.0.0.1:58526` を実行。端末状態が `device` になり、`sys.boot_completed=1` を確認した。

- Android 13、API 33。ABI一覧は `x86_64,arm64-v8a,x86,armeabi-v7a,armeabi`。ネイティブブリッジは `libhoudini.so`。
- ADBシェルは `uid=2000(shell)`、ビルドタイプは `user`。PoCはADBの通常接続で実行する。WSAの構成変更や初期化は行っていない。
- 既存VN v1.0.0のインストールを確認。公式VN v1.0.1を `/sdcard/Download/SWingRDP-PoC-VN-V1.0.1.apk` へ転送し、端末上のSHA-256 `02a0a78f30f2b2ebed90913ec85fa8f5e31ef49d029d741d9ae3efd942fe7c2b` を取得元と照合した。
- WSA上の `uiautomator dump` はFiles画面で `null root node` を返した。画面の確認にはWindows側のアプリウィンドウ、Android側のActivity状態とログを使用する。

## Stage 1の検証条件

Apache 2.0表記のNEXTVM `f581a6642596db396a6fe606addd735979403b6b` を `.git/nextvm-validation/nextvm` に検証用コピーとして用意した。このコピーだけでデバイス識別の偽装、検出回避、GMSの仮想化ルーターと初期化、ネイティブフックの初期化・ビルドを外した。Activityの通常の生成とLifecycleに使う互換処理は維持した。NEXTVMのActivity再構成にはAndroidの非SDKインターフェースが残る。

既存JDK 17を再利用し、プロジェクト内の検証用SDKにAndroid SDK 35とBuild Tools 34.0.0、専用GradleキャッシュにGradle 8.9を用意した。VNのAPKファイルは配布時の状態を維持する。端末に通常インストール済みのVN 1.0.0を起動しても、NEXTVMによる実行の証拠には含めない。

## 今後の構成で維持する境界

Inputランタイムは独立したライフサイクルを持ち、RDPセッションはDisplay側が保持する。将来のサブ画面ランチャーは選択したInputの起動・切替・フォーカスを管理する。切替時に前のInputの押下状態を解放し、RDPセッションを維持する。別アプリ・別UID化ではRDP資格情報をInput側と共有せず、画面・操作のためのIPCとTCP Input Protocolの範囲を検証する。Androidの `SurfaceControlViewHost` は別プロセスのView階層を収容する候補であり、既存Activityから取り出したViewのLifecycle・ダイアログまで扱えるかは別途確認する。[AndroidのAPIリファレンス](https://developer.android.com/reference/android/view/SurfaceControlViewHost.html)

## Stage 1実測　未改変VNの起動

**合格（ゲストActivityの実行）**。NEXTVMのAPKをビルド、署名検証、WSAへADBインストールした。WSAのUI Automatorと標準スクリーンキャプチャでは操作対象の画面を安定取得できなかったため、デバッグ専用ActivityからNEXTVMの既存APK取込・起動APIを呼び出した。入口はシェルが持つDUMP権限を要求し、指定した公式VNのSHA-256以外のAPKを受け付けない。

- 公式VN v1.0.1を取り込み、NEXTVMの仮想ディレクトリにコピーされたAPKのSHA-256も一致した。
- NEXTVMの別プロセス `:p0` でゲストApplicationへのResources注入と初期化を確認。AndroidのActivity記録は `com.nextvm.app/.stub.P0$Standard00` が再開状態、Windowの実体は `com.kakuritu.wingrdpad.vn.MainActivity`。Windowの実UIDはNEXTVMと同じ10047だった。既存の通常インストールVNはv1.0.0のまま。
- この段階での起動成功は、ホスト内の指定領域への表示・操作や、RDP資格情報からのUID分離を含まない。描画の確認はStage 2で行う。

## Stage 2実測　同一ウィンドウ内への描画

**合格（VNの既存View階層の収容）**。VNのActivityが生成したコンテンツを取り出し、同じNEXTVMスタブウィンドウ内の上下レイアウトに取り付けた。実測はウィンドウ1280×720 px、上段1280×69 px、下段567×651 px（27:31）。AndroidのActivityTaskManagerのDisplayed記録と、同じView階層から描画したPNGで、上段のダミーDisplayと下段のVNが同時に描かれることを確認。キャプチャはローカル検証領域の stage2-pane.png。

アプリ起動時に渡す検証フラグでこのレイアウトを選ぶ。RDP実画面・ランチャー統合、複数のゲストActivityやダイアログ窓、一般化した別UID収容は未検証。

## Stage 3実測　タッチ・ドラッグ・設定

**View階層への入力は合格**。27:31の下段に標準MotionEventの押下・移動・解放を配送した。設定ボタンのタップは処理されてキー割り当て設定が開いた。設定内のドラッグでScrollViewの位置は0から461 pxへ進んだ。VNの戻る処理で設定が閉じ、送りのタップとバックログのドラッグも対象Viewが処理した。設定とスクロール後のPNGをローカル検証領域に保存した。

Windowsのマウス・実機のタッチからAndroidフレームワークを経由する入力は未確認。計測時のWSAはInputDispatcherのFocusedWindowsを持たなかったため、試験では収容ViewのdispatchTouchEventから入力を開始した。別Windowで開く設定ダイアログ、IME、長押し・複数指、回転、設定変更後の永続化は未検証。

## Stage 4実測　TCP Input Protocol

**基本イベントの往復は合格**。WSAの `127.0.0.1:3390` を試験時間だけADB reverseでWindows側のエフェメラルなループバック待受へ接続した。未改変VNから、`hello`（`app=wingrdpad-vn`、`v=1`）、Enter（`sc=28`）の押下・解放、Page Up（`sc=73`、拡張キー）の押下・解放、マウスモードでの相対移動 `mouse` を受信。初回のバックログ操作はPage Upの設定であり、ホイールイベントにはならなかった。Windows側から接続時に送った `config` に対し、VNの仮想インスタンスの設定ファイルへ `ui_language` が保存されたことを確認した。試験後にADB reverseを取り除き、一覧が空であることを確認。

実際のRDPセッションへのイベント適用と、プロトコル全イベントの網羅は未検証。交換データはローカルの `.git/nextvm-validation/stage4-pointer.jsonl` に保存した。

## Stage 5検討　別アプリ・別UID

**構成を検討し、現PoCの境界を実測**。NEXTVM本体とゲスト `:p0` は同じUID 10047。既存のWingRDP表示アプリはUID 10003。NEXTVMのデバッグUIDからWingRDPのアプリデータディレクトリへ入れるかの検査は拒否された。実際の資格情報にはアクセスしていない。この結果はAndroidの既存アプリ間の境界の観測であり、SWingRDPとInputランタイムの分離を実装した結果ではない。

次の検証案では、SWingRDP本体がRDP接続と資格情報を所有し、別パッケージ・別UIDのInput実行アプリがゲストの起動と描画を担当する。表示は限定したBinderインターフェースで `SurfacePackage` を渡す構成を試す。画面領域・入力フォーカス・破棄の通知を共有し、資格情報や汎用のファイルアクセスは公開しない。Androidホスト内のTCPループバックは別UIDでもアドレスを共有するため、表示IPCの境界とTCPサーバーの接続管理はそれぞれ検証する。ゲストWindowのダイアログ、IME、フォーカスを跨ぐ操作が残る。ランチャーによるInputの切替は、RDPセッションの所有権をDisplay側に保ったまま行う。

## Stage 6実測　CPU・RAM・ストレージ

WSA Android 13 / x64上で、NEXTVM本体とゲスト1インスタンスを測定。Windows側の仮想マシン基盤の使用量は含まない。

| 指標 | WSAでの観測値 |
| --- | --- |
| CPU アイドル | 1秒間隔6回。NEXTVM本体・ゲストともtop表示は全回0.0% |
| CPU コールド起動＋診断操作 | 1秒間隔11回。topの単一コア基準で本体の最大表示70%、ゲスト90%。最終累積CPU時間は本体1.04秒、ゲスト1.86秒 |
| RAM（PSS） | 本体97,116 KiB（94.8 MiB）、ゲスト104,584 KiB（102.1 MiB）、合計201,700 KiB（197.0 MiB） |
| ストレージ | デバッグAPK 19,914,273バイト（19.0 MiB）。アプリ専用データ14,860 KiB（14.5 MiB、VNの検証用原本と仮想格納コピーを含む）。合計約33.5 MiB |

CPUは起動、ローカルの診断用PNG生成、設定とマウス操作を含む単回の試験。実機での外部入力を使った継続負荷、実RDP接続時の負荷、QEMUとの同条件比較は未測定。ストレージには外部の検証用複製、インストール最適化のシステム領域、WSAイメージを含めていない。生データは `.git/nextvm-validation/stage6-*.txt` に保存。

## 再現用コードと判定

- `poc/nextvm-wsa.patch` は上記NEXTVMコミットに適用する検証専用差分。元の参照コピーで `git apply --check` に成功した。公式VN APK、NEXTVM本体のバイナリ、RDP資格情報は差分に含まれない。
- デバッグ版はGradle 8.9、JDK 17、Android SDK 35で `:app:assembleDebug`。公式VN v1.0.1をデバッグアプリの `files/swingrdp-vn.apk` にADBの `run-as` で配置し、ハッシュを照合する。起動だけは `.SwingRdpStageOneActivity`。 `--ez pane true` で収容し、`--ez exercise true` を追加すると診断用のView操作を実行する。
- 次段階へ進む根拠は、VNの起動、指定領域への実描画、View内入力、基本TCP Input Protocol。**採用判定は保留**。実機での物理入力、別Windowのダイアログ、別アプリUIDでの表示と操作、RDPセッション継続中のランチャー切替を見極めてから判断する。
