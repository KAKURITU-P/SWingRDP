# SWingRDP 開発引き継ぎ

この文書は、会話履歴なしで `main` からW2IN統合を再開するための入口です。設計の詳細は[W2IN統合計画](W2IN-INTEGRATION.md)、工程の全体像は[ロードマップ](roadmap.md)、取得済み資産と更新方法は[統合準備README](../third-party/w2in/README.md)を参照してください。作業上の方針は[AGENTS.md](../AGENTS.md)にあります。

## 開発基準

SWingRDPは、一般のAndroid端末に論理Display領域とInput領域を設けるWingRDPの姉妹RDPクライアントです。v1.0.0は単一Host APKを目標とし、W2INを標準Input、既存APKやWingRDPass向けのLegacy TCPを任意の外部入力経路とします。方針変更のコミットは `efb15f6`、この文書の親である統合準備基準は `63b03ca9e7d9cfa5d4c099f1742a3d7ea703041a` です。再開時は現在の `main` とこの基準の差分を確認してください。

LG WING上で報告されたBox経由のVN／FX基本操作、WingRDP Displayへの配送、FXの旧JSON取込を根拠に、既存資産を使えるW2INを製品の標準に選びました。この報告はSWingRDP内での動作検証を含みません。

| 保全ブランチ | 基準 | 扱い |
| --- | --- | --- |
| [archive/pre-w2in-main](https://github.com/KAKURITU-P/SWingRDP/tree/archive/pre-w2in-main) | `601dcac` | v0.3.1の方針変更前基準。公開v0.3.0以降の6コミットを含む |
| [archive/plan-a-apk-runtime](https://github.com/KAKURITU-P/SWingRDP/tree/archive/plan-a-apk-runtime) | `151ec28` | NEXTVMによる未改変APK収容。別APK配布、別Window・IMEなどの互換性保守が必要なため、新製品の前提から外した |
| [research/plan-c-isolated](https://github.com/KAKURITU-P/SWingRDP/tree/research/plan-c-isolated) | `6a1a211` | 単一パッケージ内のisolatedProcess研究。UID隔離の実験は成立したが、一般のActivity・Windowを扱うFrameworkの制約が残り、長期研究として凍結した |

具体的な異常と実験記録は[統合計画の保全節](W2IN-INTEGRATION.md#構成と保全)から辿れます。

## v1.0.0 正式リリース（2026-12-15）

- `feature/wingrdp-faithful-ui`（`65eef51`）をmainへマージして公開した。ブランチは保全済み。
- versionCode **21**、versionName **1.0.0**、applicationId `dev.swingrdp.app`。公開済み v1.0.0-beta.1 は versionCode 20、v0.3.0 は 10 で、いずれも同じ WingRDP 署名証明書（SHA-256 `7fbd1083ef5ad508424999a40fc9991db2a4a995943f552e7db7629e86a7cc1d`）。同一署名・増加した versionCode のため上書き更新できる。
- W2IN Core 70テスト、Host JVM 24テスト、Lint、Debug／Releaseビルドに成功。
- GitHub Release **v1.0.0**（Stable）: https://github.com/KAKURITU-P/SWingRDP/releases/tag/v1.0.0
- 配布物は `SWingRDP.apk` と `SHA256SUMS.txt` のみ。旧Input Runtime APKは含まない。APKは 22,333,493 バイト、SHA-256 `D34EC77BF9FF287ACBD385B4320DB70B63759E4FD8EB4A187250BC9E5D3B3E36`（公開後に再取得して照合済み）。
- 実機での目視・操作、Fold、回転、Activity再生成、認証済みRDPへの入力は未検証。 [既知の制限](known-limitations.md)

## 統合の現在地と維持事項

`third-party/w2in/` に上流 `de9ecd26a6b9dea84ca8c585585655af4e243904` のCore・テスト、SDK、JSON Schema、Android側の `WebRuntime.kt`、`PackageStore.kt`、`PrefsPackageStorage.kt`、Apache-2.0のLICENSE・NOTICEを配置済み。Kotlin JVM 1.9.23、JDK 17、EdDSA、JVM用org.jsonとJUnitの詳細は[統合準備README](../third-party/w2in/README.md)を参照してください。上流更新は固定コミットから同じパスを一括取得し、差分・互換性・帰属表示を確認したうえで参照を更新します。

Coreは `settings.gradle.kts` の `includeBuild("third-party/w2in")` で製品Gradleに接続した。`InternalInputTransport` は W2IN の型付きイベントを TCP・JSON を介さず `InputDispatcher` へ渡し、所有権のない入力を `send() == false` として返す。イベント対応、受理結果の意味、所有権、倍率、試験結果は[W2IN内部Input Transport](w2in-input-transport.md)に記録した。

Android側は制限済みWebView、パッケージ管理、権限承認、Inputペインの切替、管理画面まで接続済み。物理端末で独自Probeと公式VN/FX v0.2.2の起動、origin分離、保存データ維持、外部通信・遷移の拒否を確認した。RDP未接続時の入力は成功扱いせず `NOT_CONNECTED` として拒否される。詳細と未検証範囲は[W2IN Android Runtime](w2in-android-runtime.md)を参照。

## W2IN beta.9 取り込み（2026-12-15）

- 参照コミット: `2b0fed6`（`v0.1.0-beta.9`）。以前は `de9ecd26a6b9dea84ca8c585585655af4e243904`。
- 上流の変更: Runtime Core の `Manifest.kt`、`PackageReader.kt`、`WebOriginPolicy.kt`、新規 `PackageUpdate.kt`・`PackageVersion.kt`、対応テスト、`schemas/manifest.schema.json`、参照用 `PackageStore.kt`・`PrefsPackageStorage.kt`。SDK、LICENSE、NOTICE、CoreのGradle定義は不変。
- 取得方法: 上流を `2b0fed6` でチェックアウトし、`third-party/w2in/` と同じ相対パスだけをコピー。上流ソースは変更していない。
- SWingRDP側: パッケージ管理を上流 `PackageStore` のSWingRDP向け適応に置き換えた（staging→承認→commit、信頼主体ごとの現行版、ジャーナル復旧、展開後再検証、保持版・ロールバック）。権限承認は `W2inApprovals` に分離し、`PackageUpdate.assess` の判定・権限差分を使う。信頼主体変更時の保存データ移行は `W2inPackageStorage.copyInto` で明示承認時のみ行う。既存の保存ルートと設定キーは維持した。
- 互換性試験: W2IN Core 70テスト成功（JDK 17・Gradle 8.7の独立ビルドと製品composite build）、Host JVM 24テスト成功、`:host:assembleDebug` 成功。物理端末のProbeアプリを更新し、既存の導入済みパッケージと承認が新Storeから引き続き実行できることを確認した。更新・ロールバック・移行のUI操作はJVM試験までで、端末では未検証。
- 上流要求: `PackageUpdate` の共有は完了。`PackageStore` のAndroid非依存部分のライブラリ化は引き続き上流・企画との調整事項。

## v1.0.0 製品化（2026-12-15）

### Phase F: 旧Runtimeの除外

- `settings.gradle.kts` から `includeBuild("input-runtime")` を外し、`:host` のみの単一APKビルドにした。`assembleInputRuntime` タスクを削除した。
- 旧RuntimeのHost側UI・カタログ・Provider・状態管理を `archive/legacy-input-runtime/` へ移動し、ビルド対象から外した。Manifestの旧Provider／Activity／署名権限／queriesも削除した。
- Legacy TCP（`127.0.0.1:3390`、既定無効、明示的有効化）と内蔵Trackpadは維持した。
- 旧Runtime APK、ゲストデータ、プリセット、旧カタログAPKは削除しない。退避と移行の案は[アーカイブREADME](../archive/legacy-input-runtime/README.md)に記録した。
- `release-tools/Build-Apk.ps1` から Runtime APK の検証・同梱を削除した。`input-runtime/`、`runtime-preview/`、`poc/` は研究資料として残し、ビルドしない。

### Input UI（Phase E 再構成）

- 共通モデル `InputEntry`（内蔵Trackpad／W2INパッケージ）と `InputSelectionStore` を追加し、接続前と接続中で同じ `InputPickerView` を使う。選択は `interface` の `selectedInput` に保存する。
- Inputペイン全体を選択中のInput表示に使う。Android Backでペイン内メニューを開き、もう一度Backで元のInputへ戻る。メニューには共通Input一覧、Input追加、Input管理、画面表示切替、再接続、切断、接続画面、設定を置く。
- Display右上の常設フローティング「⋮」を削除した。全画面表示中のBackは復帰・再接続・切断・設定・接続画面のダイアログを開く。
- W2IN実行画面の常設管理バー（Input名・状態・取込・一覧・閉じる）を削除した。通常はInputペイン全体をパッケージに割り当て、管理は専用画面に分離する。
- `InputManagerActivity` は管理専用で、Inputの実行・プレビュー・RDP入力を開始しない。一覧、アイコン、版、ID、署名状態・署名者、権限、版管理、ロールバック、保存データ、更新、削除、取り込みを行う。
- メニュー表示中はTrackpadのSourceとW2INのTransportを解放する。同じパッケージへ戻る場合はWebViewを再生成せず `reconnect()` でTransportだけを再取得する。RDPセッションは切断しない。IME表示中のBackはIMEを閉じることを優先する。
- WingRDP本家 `MainActivity.kt`／`WingUi` の配色・boxパターンに合わせ、フォーム部品を角丸なし・1dp境界・surface背景・48dp高にした。色定義は本家と同一。独自の新規デザインシステムは作っていない。
- 不要になった旧 `InputSelection`、旧Runtime関連の文字列を整理した。新しいメニュー内の文言は日本語リテラルが残るため、英語ローカライズは未完了。

### 接続設定UIの確認

WingRDP本家 `main-client/.../MainActivity.kt` の接続フォームと比較した。SWingRDPの `ConnectionPage` と `WingUi` は同じ box／action／label のパターン、`app_bg`・`surface`・`accent`・`text_*` の配色、48dp の入力欄、accent の主操作と副操作の区別、上部ステータス、プリセット選択・保存・削除、詳細設定の分離を受け継いでいる。差分は Input 入口のみで、旧 Runtime の管理を W2IN 管理へ置き換えた。Phase E の再構成で、フォーム部品の角丸・境界・高さを本家の box スタイルに合わせた（上の「Input UI（Phase E 再構成）」参照）。

### アプリアイコン

- 原画を `docs/art/swingrdp-icon-original.png` に保存した。
- `release-tools/Generate-Icon.ps1` が原画の内容領域と半径を解析し、Adaptive Icon（背景 `#00E5FF`、前景は66dp安全円内）と従来形式の各密度（mdpi〜xxxhdpi、round含む）を生成する。
- Manifestに `android:icon`／`android:roundIcon` を追加。`aapt2 dump badging` で全密度がAdaptive Iconに解決されることを確認した。ランチャー上の目視確認は未実施。

### Release成果物と署名の状況

- 署名鍵は既存の WingRDP 系列を継続使用する。鍵ストアは `H:\Keyback\WingRDP\wingrdp-release.jks`（バックアップ）と `H:\AIcoder\Bionic\WingRDP-src\keystore\wingrdp-release.jks`（原本）、エイリアス `wingrdp`、証明書 SHA-256 `7fbd1083ef5ad508424999a40fc9991db2a4a995943f552e7db7629e86a7cc1d`。パスワードは `H:\Keyback\WingRDP\local.properties` にあり、リポジトリ・ログ・文書へは出力しない。
- 既存の署名系譜を確認した。公開 v0.3.0 APK は現在署名者が `CN=WingRDP`（`7fbd1083…`）で、v3 lineage は2件（`CN=SWingRDP Release` と `CN=WingRDP`）。インストール済み v0.3.1 も `CN=WingRDP` 署名。今回は鍵変更をせず、同じ WingRDP 鍵で署名するため lineage の変更も不要。
- `release-tools/Build-Apk.ps1` はパスワードを環境変数名（`-StorePassEnv`／`-KeyPassEnv`）で受け取る。秘密値を引数・ファイル・Gitに残さない。`-Lineage` は将来の鍵変更時のみ使用する。
- `:host:assembleRelease` から次の成果物を作成した。
  - `build/release-work/SWingRDP.apk`
  - applicationId `dev.swingrdp.app`、versionCode 20、versionName 1.0.0、minSdk 33、targetSdk 34
  - v3署名、署名者 `CN=WingRDP`（`7fbd1083…`）。v0.3.0公開APKと同一証明書で、versionCodeは既存インストールより大きい。
- 製品APKを検査し、旧Runtimeのクラス・Provider・Activity・権限・Runtime APK資産が含まれないことを確認した。`classes.dex`／`classes2.dex` に NEXTVM／旧 Runtime のクラスなし。assets は W2IN SDK と現行ライセンスのみ。
- Phase E 再構成後の署名済み検証APK（未公開）: `build/release-work/SWingRDP.apk`、22,239,285 バイト、SHA-256 `19fe73c5824f201b6111ac0abeb9cfa63f115220408266f448026fa2cec5b7b7`、v3署名 `CN=WingRDP`。代表者のUI確認後に新規Releaseを判断する。
- GitHub Pre-release `v1.0.0-beta.1` を、単一の `SWingRDP.apk` と `SHA256SUMS.txt` だけで公開した（タグは `1ef672a`）。旧 Input Runtime APK は配布しない。公開後に再取得し、SHA-256 `1535bb17e47875b035d019726bad6d68cb17c6230ed3d9e7db5ca3ec3ef9dfd4`、署名者 `CN=WingRDP`（`7fbd1083…`）、`dev.swingrdp.app`、versionCode 20、versionName 1.0.0、minSdk 33 を再検証した。`gh` は環境にないため GitHub REST API で公開した。URL: https://github.com/KAKURITU-P/SWingRDP/releases/tag/v1.0.0-beta.1

### 公式VN/FX v0.2.3の検証（JVM）

`W2In-Pads v0.2.3` の VN/FX を取得し、SHA256SUMS と一致することを確認したうえで Runtime Core で検証した。

| 対象 | 結果 |
| --- | --- |
| VN 0.2.3 | `dev.w2in.vn`、署名あり・検証成功、`signerKeyId=dev.w2in.pads`、署名者鍵 SHA-256 `e03a55d8…` |
| FX 0.2.3 | `dev.w2in.fx`、署名あり・検証成功、同じ署名者 |
| VN 0.2.2（未署名）→ 0.2.3 | `TRUST_CHANGE` / `UPGRADE` / `SIGNATURE_ADDED`。install ID・保存領域・承認を継承せず、保存データ移行の判断が必要 |
| 0.2.3 → 0.2.3 | `REINSTALL` / `SAME_VERSION_SAME_HASH` / `SAME_SIGNER` |
| 0.2.3 → 0.2.2 | `TRUST_CHANGE` / `DOWNGRADE` / `SIGNATURE_REMOVED` |

端末上での取り込み・操作は、接続中の端末が別アプリ使用中だったため未実施。JVMの判定と署名検証までを記録する。

- FreeRDPセッションをActivity、描画Surface、Inputの寿命から分離する。Input切替やSurface再生成でRDPを再接続させない。
- 既存の証明書検証、接続先に紐付く信頼記録、資格情報・プロファイルを維持する。WebViewやパッケージからこれらを読み取れるAPIを作らない。
- 論理画面分割、Fold対応、内蔵Trackpadを維持する。リモート解像度とInputペインのviewportは独立に扱う。
- Legacy TCPは既定無効・明示的な有効化・IPv4 `127.0.0.1:3390`。接続元認証がないことを利用者向けにも明記する。
- 旧Runtimeを維持する構成ではHostとの別UIDを保つ。W2IN側はWebコンテンツ、origin、世代、権限、ネットワークを制限し、ブリッジはHost側で認可する。異なる信頼境界として検証する。

## WingRDP UI移植（2026-12-15、feature/wingrdp-faithful-ui）

- WingRDP `f2656aa`（v1.4.2）をUIの原本として、`WingUi` を共通デザイン基盤に拡張した。配色は本家と同一、タイトル20sp・48/40/48/16、接続フォーム32dp、設定24dp、角丸なし1dp境界の48dp箱型部品、アンカー付きSpinner、accentの主操作とbuttonの副操作を踏襲した。
- 接続画面: プリセットをAlertDialogからSpinnerへ変更。Inputは現在値を表示するコンパクトなSpinnerへ変更し、全一覧を常時展開しない。パスワードは `PasswordTransformationMethod` で既定マスク。詳細設定は専用 `SettingsActivity` に分離した。
- 設定画面: 表示言語・テーマ・システムバー・ドメイン・証明書・Input配置・分割比率・内蔵Input設定・Legacy TCP・W2IN Input管理・アプリ情報をまとめ、保存／破棄／Backを本家に合わせた。Legacy TCPは保存時にDisplay側で適用する。
- 接続中のInputメニュー: 固定ヘッダー・スクロール領域・固定フッターに再構成。Input一覧を主役にし、表示切替をフッター、再接続・切断・接続画面・設定を二次メニューへ分離した。Back／IME／全画面復帰と、同一Input復帰時のTransport再接続の既存動作は維持した。
- Input管理: 一覧と詳細の2段にし、版・ロールバック・権限・保存データ・移行・削除・取込の既存機能を維持したまま、WingRDPの配色・余白・箱型部品へ統一した。
- 文言はすべて `ux_strings.xml`（英語）と `values-ja/ux_strings.xml`（日本語）へ移動した。
- 検証: Debugビルド、Host JVMテスト、Lint、既存WingRDP鍵（証明書SHA-256 `7fbd1083…`）によるRelease署名に成功。検証APKは `build/ui-port/SWingRDP.apk`。実機での目視・操作、Fold、回転、Activity再生成は未検証。詳細は [WingRDP UI移植](wingrdp-ui-port.md)。

## 再開手順と完了条件

リポジトリルートで最初に `git status --short --branch` を実行し、現在の枝と手元の変更を確認します。上流は別担当が開発中です。W2Inの現行仕様・Release・SDK／Schemaを固定コミットと比較し、前提が変わっていれば先に計画を更新してください。

| 工程 | 作業 | 完了条件 |
| --- | --- | --- |
| 独立Core | JDK 17・Gradle 8.7で `gradle -p third-party/w2in :runtime-core:assemble :runtime-core:test` | Coreを製品から独立してビルドでき、既存JVMテスト結果を記録 |
| イベント対応 | Coreの `Protocol.kt` とHostの `InputDispatcher.java`、`RdpController.java` を照合。Set-1／extended、Unicode、相対移動、ボタン、ホイール、接続状態を対応表にする | 倍率が重複せず、非対応イベントと失敗時の挙動が明確。偽RDP入力先で配送を確認 |
| 所有権 | 内蔵・W2IN・TCPで単一所有者とし、InputおよびRDP世代を区別。交代・背面化・クラッシュ・切断時に押下を解放する | 解放の順序、旧イベントの破棄、TCPによる所有権奪取の拒否をテスト。Input切替がRDP切断に伝播しない |
| Androidと管理 | 先に制限済みWebViewで最小パッケージを実行。次に選択・導入・承認・更新をペインへ統合する | 不正署名、未承認API、外部通信、他origin、旧世代の非同期結果を拒否。管理中は入力停止。IME・Back・viewport変更後も通常操作に戻れる |
| 製品検証 | JVM、Hostビルド、Android実機の順。公式VN／FX、従来Input・WingRDPass、再生成・Fold、認証済みRDPを確認 | 公式パッケージの操作とデータ保持、TCP既定無効、証明書・設定の更新互換を確認。認証済みRDPでは描画・入力とセッション継続を記録 |

2026-12-15時点: 独立Core、イベント対応、所有権、Android WebView・管理の最小統合まで完了。公式VN/FX v0.2.2を物理端末で起動し、origin分離と保存データ維持を確認した。次は認証済みRDP接続先での実入力、IME・Back・回転・再生成・Fold、Legacy TCP同時使用、管理ダイアログ（版・権限・データ）の端末操作を検証する。WSAは今回未使用。

検証用ビルドは既存アプリの applicationId・署名・データに触れない。`.\gradlew :host:assembleDebug "-PswingHostApplicationId=dev.swingrdp.probe" "-PswingHostPermissionPrefix=dev.swingrdp.probe" "-PswingHostLabel=SWingRDP-Probe"` で別アプリを生成し、`release-tools/Build-TestInput.ps1` が検証用 `.w2in` を作る。既定値はリリース済みの識別子のまま。

## 証拠の状態

| 状態 | 範囲 |
| --- | --- |
| 実装済み | 既存RDP・証明書管理・画面分割・Trackpad・Legacy TCPのコード。W2IN 23ファイル超の固定スナップショット。`includeBuild`によるCore接続、`InternalInputTransport`、`InputDispatcher`の受理結果（`boolean`）と所有権照会。WebView Runtime、パッケージStore・Storage、権限承認、Inputペイン内メニュー、管理Activity、Host Services。Phase Fの旧Runtime除外。Adaptive Icon |
| 検証済み | 固定上流スナップショットの更新とCore 70テスト（独立Gradle 8.7および製品composite build）、Host JVM 24テスト、`:host:assembleDebug`。物理端末（Galaxy A142 / Android 16）でProbeと公式VN/FX v0.2.2の起動、origin配信・分離、viewport実寸、保存、更新・ダウングレード、外部通信・遷移拒否、RDP未接続時の入力拒否。公式VN/FX v0.2.3の署名検証と信頼主体変更のJVM判定。Release署名APKのビルドとlineage・証明書の検証。Adaptive Iconのリソース解決。詳細は[W2IN内部Input Transport](w2in-input-transport.md)と[W2IN Android Runtime](w2in-android-runtime.md) |
| 未検証 | 認証済みRDP接続先での実入力とセッション継続、WSA、Inputペイン内メニューの端末操作、IME・回転・Activity再生成・Fold、WebView rendererクラッシュ復帰、Legacy TCPとの実機同時使用、署名付きv0.2.3の端末取り込み、既存インストールへの実更新（署名互換とversionCodeは確認済み、端末へのインストールは代表者が実施）、ランチャーアイコンの目視確認 |
| 設計段階 | 署名変更・更新失敗時の再承認と復旧、上流Coreの共有配布方式、旧ゲストデータの利用者向け移行手順の確定 |

既知の制約はLegacy TCPの接続元認証欠如、旧Runtime内のゲスト間のUID共有、W2INで実測前のWebView境界です。[既存ビルドの制限](known-limitations.md)と[新構成のセキュリティ設計](W2IN-INTEGRATION.md#セキュリティ境界)を参照してください。コンパイルやTCP疎通の成功は、実機動作や認証済みRDPの証明に使いません。

## 引き継ぎ先への注意

特定のエージェント・モデル・会話履歴を前提とせず、現行コード、コミット、実測記録を優先してください。過去の設計判断は、当時の根拠と現在の上流・Android制約を照合して再評価できます。凍結したA案・C案を承認なく製品要件へ戻さず、並行開発中のW2IN本体と公式パッドは参照先として扱います。
