# SWingRDP 開発方針

SWingRDP（Software-defined Wing.）は、WingRDPのRDP表示と既存Inputをソフトウェアで配置する独立派生プロジェクト。作業先は `H:/AIcoder/SWingRDP`。

## 現行方針（v1.0.0）

- 標準InputはW2IN。Host単一APKにRuntimeを統合し、RDPへHost内の入力経路で接続する。
- 外部互換向けに従来TCPを維持する。利用者の明示的な有効化がある場合のみ、IPv4 `127.0.0.1:3390` で待ち受ける。ループバックは接続元認証を提供しない。
- NEXTVMによる未改変APK収容のA案は製品計画から除外し、isolatedProcessを使うC案は凍結する。旧資料・コード・ブランチは保全する。以下の記述は方針転換前の検証記録として扱う。
- 接続先・資格情報・証明書信頼、RDPセッションと描画の分離、論理画面分割と内蔵Trackpadを維持する。設計・保全先は[W2IN統合計画](docs/W2IN-INTEGRATION.md)と[ロードマップ](docs/roadmap.md)に記載する。

## 初期検証（過去の記録）

- 最優先は、配布時のままのVN APKをSWingRDP内の指定領域で実行・表示し、その領域で操作すること。次にFXとWingRDP V1.2.10の純正Inputを評価する。
- 既存APKの変更、再署名、専用SDK、専用ビルドを互換条件にしない。Androidホストへの通常インストール不要は理想要件。Androidゲスト内に公式APKをインストールする方式も調査対象とする。
- Androidの標準Embeddingに加え、APK仮想化エンジンおよびAndroidゲストを実行するコンテナ・VMを評価する。通常の分割画面、外部ウィンドウ、アプリの起動のみ、TCP通信のみは収容の合格条件に含まれない。
- ダミーDisplayと27:31のInput領域で検証する。論理解像度、densityDpi、Insets、タッチ座標を記録する。初期設計では回転やFold姿勢で領域を変更できる構造を採る。
- RDPセッションとInputランタイムの境界を保つ。RDP統合に先立ち収容を実証する。

## 実装と運用

- WingRDPの資産を再利用する際は、著作権表示、ライセンス、第三者の通知を維持する。参照リポジトリは調査用に使用する。
- TCP/JSONの互換性は既存仕様に合わせる。サーバーはIPv4ループバック `127.0.0.1:3390` で待ち受け、Input切断時に押下状態を解放する。
- AndroidホストのRoot、Shizuku、特権入力、現行純正Input用の署名保護Binderを動作要件にしない。InputコードとRDP資格情報の隔離を検証し、同一UID内の動的ロードやプロセス分割を隔離として扱わない。
- 既存のJDK・Android SDK・Gradle・ADBとWSAを優先する。WSAの初期化・再インストールは行わない。WSAでの結果とAndroid実機での結果をそれぞれ記録する。
- 技術検証の結果はMarkdownに記録し、ソース確認、実測、未検証を明記する。署名鍵やパスワードはGit管理しない。保存先は `KAKURITU-P/SWingRDP`。公開やPushは別途の指示を受けて行う。

## Phase 2の設計と検証順序

- WingRDPはLG WING向け、SWingRDPは汎用端末向けの独立した姉妹プロジェクト。SWingRDP独自コードの公開ライセンスはApache 2.0を前提とする。
- [Phase 1の再現基準](docs/phase1-baseline.md)を固定し、別UID検証用のアプリID・作業コピーを使用する。先に実UID、内部ストレージへのアクセス拒否、描画と操作を検証し、その後に入力経路と互換性を検証する。
- RDP Engine、Input Protocol、APK Runtime、仮想画面、タッチ配送、選択管理、権限境界を独立させる。Input終了・クラッシュ・切替では、そのInputの押下状態を解放し、RDPセッションの終了と結び付けない。
- 標準画面比率は27:31。固定ピクセル数は使わず、dp、density、利用可能領域、縦横方向で計算する。ヒンジ・折り目を除く領域をレイアウトへの入力として扱う。
- 仮想サブ画面内のAPK、通常インストールしたAPK、WingRDPass、任意の互換クライアントで既存TCP仕様を共有する。外部受付は利用者が切り替えられる方針とし、同時所有者の方針を明記する。LANを無条件に待ち受けない。従来プロトコルで接続元を認証できない前提で、将来の認証拡張を設計する。

Phase 2の実測と採用判定は[別UIDの収容とループバック入力](docs/phase2-uid-and-input.md)を参照。

## Phase 3の設計と検証

- Phase 2の固定基準は `.git/baselines/phase2-separate-uid/` に保持し、`SHA256SUMS` で照合する。作業コピーでPhase 3を検証する。[Phase 3の結果・実機手順](docs/phase3-integration.md)
- 既存TCPは利用者が有効にする互換経路として扱う。ループバックやRuntimeの署名・UIDをゲスト自身の認証に使わない。Hostは資格情報をRuntimeに渡さない。診断用のADBコンポーネントは製品用経路から除外する。
- RDP接続・描画にFreeRDPを再利用し、NLA/TLSと証明書検証を維持する。Inputの停止・切替は押下解放と所有権の更新のみを行う。実セッションの維持はサーバー側も照合する。
- `poc/phase3-host/` は検証コード。別UIDの収容表示、通信分離、FreeRDPをそれぞれ実測し、ダイアログ・IME・実機・ライセンス全体を確認してからNEXTVMの正式採用を判断する。

## Phase 4の設計と検証

- Phase 1〜3の検証APK・証跡を保持し、新規アプリIDと作業コピーを使用する。[Phase 4検証](docs/phase4-runtime-refinement.md)
- 既存APKは変更せず、別Windowと入力・IMEの境界を公開APIで実測する。VirtualDisplayの画素と入力配送をそれぞれ判定する。
- 従来のTCP互換受付は初期無効とする。署名・UIDはRuntimeの認証に用い、同一UIDで走るゲストの認証には用いない。入力所有権、押下状態、送信待ちキューを接続から独立して管理する。
- InputカタログはローカルAPKの情報表示を担当し、Runtimeで実行できるかの判断はRuntimeの許可条件で行う。今回のビルドは検証用。


## 別Windowの表示範囲

- 27:31はInputの通常画面の標準比率。Dialog・IME・PopupWindowはSWingRDP全体への表示を許容する。表示・操作・終了、RDPセッション維持、別UIDの境界維持を確認する。[WSA追試](docs/phase4-window-followup.md)

## Runtime前面化とRDP描画

- Runtimeを一時的に前面にし、アプリ内操作でHostへ戻す。別UIDと未改変APKを維持する。RDPセッションに対してSurfaceは着脱できる描画先として扱う。TCPの接続試行と認証済みRDPの維持は別に判定する。[再開試験](docs/foreground-validation.md)

## v0.1.0の公開方針

- 開発環境を兼ねる実RDPサーバーに開発エージェントから接続しない。認証済みの維持と実描画はHumanの試験結果が得られるまで未検証とする。
- 公開APKは通常インストールされたInputを別UIDで起動する。NEXTVMの検証APKと署名鍵は公開資産から除外する。 [検証結果](docs/release-v0.1.0.md)

## v0.2.0のNEXTVM採用方針

- NEXTVMを製品Runtimeの基盤とする。検証Runtimeは製品配布の基準と区別し、非デバッグ設定、Hostからの承認経路、同一Runtime UIDの権限範囲、署名権限、出自・依存の通知を含む採用監査を確認する。[v0.2.0採用監査](docs/nextvm-adoption-v0.2.0.md)

## v0.3.0の設計・検証

- Activity／Surface再生成と意図的なInput切替を別に扱い、通常の構成変更でTCP入力とRDP接続を張り直さない。版差し替えは原本SHA-256で承認し、旧APK・旧データを保持したまま初回描画を確認する。
- Fold配置は利用可能なウィンドウとヒンジの境界から決める。自由分割の配置と、RDPの要求解像度を別に管理する。検証記録は[統合検証](docs/v0.3.0-integration.md)を参照。

## v0.3.1以降の設計・検証

- 製品Runtimeの直接管理ソースは `input-runtime/`。既存のパッチや `runtime-preview/` は公開済み基準の再現に使う。HostとRuntimeをルートGradleからビルドし、既存のアプリIDと署名系譜を維持する。[統合ビルド](docs/runtime-source-build.md)
- 実RDP試験は独立試験用ホストを利用する。開発PCは接続先に使わない。端末側のPID・接続番号とサーバー側のTCP接続を合わせて確認し、Windowsセッションの維持と区別する。[RDPライフサイクル](docs/rdp-background-lifecycle.md)
- ゲストWindowの視認、タッチ、IME、戻る操作を別々に検証する。Runtimeタスクの前面化は診断結果として記録する。[別Window](docs/runtime-guest-windows.md)
