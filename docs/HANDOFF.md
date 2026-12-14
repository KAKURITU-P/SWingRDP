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
- 上流要求: `PackageUpdate` の共有は完了。`PackageStore` のAndroid非依存部分のライブラリ化、パッケージアイコンの表示、権限の個別取消UIは引き続き上流・企画との調整事項。

- FreeRDPセッションをActivity、描画Surface、Inputの寿命から分離する。Input切替やSurface再生成でRDPを再接続させない。
- 既存の証明書検証、接続先に紐付く信頼記録、資格情報・プロファイルを維持する。WebViewやパッケージからこれらを読み取れるAPIを作らない。
- 論理画面分割、Fold対応、内蔵Trackpadを維持する。リモート解像度とInputペインのviewportは独立に扱う。
- Legacy TCPは既定無効・明示的な有効化・IPv4 `127.0.0.1:3390`。接続元認証がないことを利用者向けにも明記する。
- 旧Runtimeを維持する構成ではHostとの別UIDを保つ。W2IN側はWebコンテンツ、origin、世代、権限、ネットワークを制限し、ブリッジはHost側で認可する。異なる信頼境界として検証する。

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
| 実装済み | 既存RDP・証明書管理・画面分割・Trackpad・Legacy TCPのコード。W2IN 23ファイルの配置と独立Gradle設定。`includeBuild`によるCore接続、`InternalInputTransport`、`InputDispatcher`の受理結果（`boolean`）と所有権照会。WebView Runtime、パッケージStore・Storage、権限承認、Inputペイン切替、管理Activity、Host Services |
| 検証済み | 固定上流と23ファイルのGit blob一致、保全ブランチ・統合準備コミットのGitHub反映。W2IN Core 70テスト（独立Gradle 8.7および製品composite build）、Host JVM 24テスト、`:host:assembleDebug`。物理端末（Galaxy A142 / Android 16）でProbeと公式VN/FX v0.2.2の起動、origin配信・分離、viewport実寸、保存、更新・ダウングレード、外部通信・遷移拒否、RDP未接続時の入力拒否。詳細は[W2IN内部Input Transport](w2in-input-transport.md)と[W2IN Android Runtime](w2in-android-runtime.md) |
| 未検証 | 認証済みRDP接続先での実入力とセッション継続、WSA、IME・Back・回転・Activity再生成・Fold、WebView rendererクラッシュ復帰、Legacy TCPとの実機同時使用、パッケージアイコン、権限取消、複数版履歴UI、署名付き公式パッケージの信頼変更 |
| 設計段階 | 旧カタログとゲストデータの扱い、署名変更・更新失敗時の再承認と復旧、上流Coreの共有配布方式 |

既知の制約はLegacy TCPの接続元認証欠如、旧Runtime内のゲスト間のUID共有、W2INで実測前のWebView境界です。[既存ビルドの制限](known-limitations.md)と[新構成のセキュリティ設計](W2IN-INTEGRATION.md#セキュリティ境界)を参照してください。コンパイルやTCP疎通の成功は、実機動作や認証済みRDPの証明に使いません。

## 引き継ぎ先への注意

特定のエージェント・モデル・会話履歴を前提とせず、現行コード、コミット、実測記録を優先してください。過去の設計判断は、当時の根拠と現在の上流・Android制約を照合して再評価できます。凍結したA案・C案を承認なく製品要件へ戻さず、並行開発中のW2IN本体と公式パッドは参照先として扱います。
