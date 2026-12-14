# SWingRDP v1.0.0 W2IN 統合計画

状態は内部Input Transport、Android/WebView、Inputペイン内メニュー、W2INパッケージ管理、旧Runtime除外まで実装し、物理端末で公式VN/FX v0.2.2の起動、VN/FX v0.2.3の署名と信頼主体変更のJVM判定まで検証済み。認証済みRDPへの実入力は未検証。製品の標準InputにW2INを採用し、配布はHost単一APK。SWingRDP内で `.w2in` を追加・承認・実行し、既存の外部APK InputとWingRDPassは明示的に有効化された従来TCPを使用する。LG WINGでのBox経由の基本操作、WingRDP Displayへの入力配送、FXの既存JSON取り込みは開発側共有の確認結果であり、SWingRDP自身の統合検証はこれから行う。

## 構成と保全

| 項目 | 方針転換前 | v1.0.0の目標 |
| --- | --- | --- |
| 配布 | HostとNEXTVM由来Runtimeを個別のAndroidパッケージとして配布 | Host単一APK。W2IN RuntimeのAndroid側を組み込む |
| 標準Input | 内蔵Inputと、別UID Runtimeでの未改変APK収容 | W2INパッケージ。既存の内蔵Trackpadも残す |
| 外部互換 | APK収容と従来TCP | 通常インストール等で動く互換InputやWingRDPass向けに従来TCP |
| アプリ内の実行境界 | HostとAPK RuntimeのAndroid UID境界 | WebViewのコンテンツ分離と厳格なブリッジ。ネイティブHost内の権限境界は別途設計 |
| RDP | FreeRDP、接続先・認証・証明書信頼、Surfaceとセッションの寿命分離 | 既存資産を継続。Inputや画面の再生成から切り離す |

| 保全先 | コミット | 内容 |
| --- | --- | --- |
| [archive/pre-w2in-main](https://github.com/KAKURITU-P/SWingRDP/tree/archive/pre-w2in-main) | `601dcac03d8ce97d047a96c67f5a414657560fd3` | v0.3.1のローカルmain基準。公開v0.3.0以降の6コミットを含む |
| [archive/plan-a-apk-runtime](https://github.com/KAKURITU-P/SWingRDP/tree/archive/plan-a-apk-runtime) | `151ec28e211cfac4aca7b4aa6837ff3fef4ef2ad` | A案の別Window・同梱RuntimeのWIPと引き継ぎ。旧 `fix/runtime-guest-windows` と同一 |
| [research/plan-c-isolated](https://github.com/KAKURITU-P/SWingRDP/tree/research/plan-c-isolated) | `6a1a2117ae5433edad883cd57aace00dc5727538` | isolatedProcessの実験と検証記録。旧ローカル `experimental/isolated-runtime` と同一 |

上記の3つの作業ツリーは方針転換開始時にクリーン。GitHub側の変更前mainは公開v0.3.0と同じ `102a386` で、ローカルの方が6コミット先行していた。A案は製品ロードマップから除外し、C案は長期研究として凍結する。既存のソース、実験、コミット、公開タグとReleaseを維持する。旧APK Runtime、ビルド手順、検証資料は方針転換時点のスナップショットであり、W2IN統合時に既存ビルドを維持しながら段階的に製品構成から外す。

- [A案の未解決事項と検証記録](https://github.com/KAKURITU-P/SWingRDP/blob/151ec28e211cfac4aca7b4aa6837ff3fef4ef2ad/problem.md)
- [C案の研究引き継ぎ](https://github.com/KAKURITU-P/SWingRDP/blob/151ec28e211cfac4aca7b4aa6837ff3fef4ef2ad/docs/research/C-plan.md) · [C案の実験記録](https://github.com/KAKURITU-P/SWingRDP/tree/6a1a2117ae5433edad883cd57aace00dc5727538/experiments/isolated-runtime)

## 参照リビジョンと既知の課題

調査時点で4リポジトリはApache-2.0表記。GitHubの公開一覧にOpenのIssue・PRはなかった。以下の課題はソースと上流文書に基づく。

| リポジトリ | 調査時の公開main | 最新の公開Releaseと確認範囲 |
| --- | --- | --- |
| SWingRDP | [`102a386`](https://github.com/KAKURITU-P/SWingRDP/commit/102a386f2b1c69a4d9af4c0ad4965d4d7b64e0e5) | [v0.3.0 Pre-release](https://github.com/KAKURITU-P/SWingRDP/releases/tag/v0.3.0)。旧2 APK、[既知の制限](known-limitations.md) |
| WingRDP | [`f2656aa`](https://github.com/KAKURITU-P/WingRDP/commit/f2656aa0c01b873eceffe755f3270c03134f9019) | [v1.4.2](https://github.com/KAKURITU-P/WingRDP/releases/tag/v1.4.2)。Display・Input。互換基準は [TCP仕様](https://github.com/KAKURITU-P/WingRDP/blob/f2656aa0c01b873eceffe755f3270c03134f9019/docs/INPUT_PROTOCOL.md) |
| W2In | [`de9ecd2`](https://github.com/KAKURITU-P/W2In/commit/de9ecd26a6b9dea84ca8c585585655af4e243904) | [v0.1.0-beta.7 Pre-release](https://github.com/KAKURITU-P/W2In/releases/tag/v0.1.0-beta.7) は `f933ebd39fa0cfd1e06c7cb9bc565d59e8136a6e`。BoxとVN/FXサンプル。mainにはlegacy相対ポインター値の変更なし転送を明文化・テストする追加コミットあり |
| W2In-Pads | [`b9c3c50`](https://github.com/KAKURITU-P/W2In-Pads/commit/b9c3c50c130c3ed85272f8f232cc2a036b936f90) | [v0.2.1 Pre-release](https://github.com/KAKURITU-P/W2In-Pads/releases/tag/v0.2.1) はmainと同じ。公式VN/FXの `.w2in` とチェックサム。仕様0.1・プロトコル1、Box beta.7のスキーマと型定義に固定 |

Boxのロードマップには鍵ローテーション、版比較・ロールバック方針、失効・監査、SAF等の実機証跡、WebView境界の追加回帰が残る。PadsはBack、viewport/insets、extendedキーなどを仕様確認に挙げている。ポインターの既存仕様記述のずれはW2In mainで補正されたが、SWingRDP内部経路の移動量は別途合わせる。 [W2Inロードマップ](https://github.com/KAKURITU-P/W2In/blob/de9ecd26a6b9dea84ca8c585585655af4e243904/docs/09-roadmap.md) · [Pads仕様確認](https://github.com/KAKURITU-P/W2In-Pads/blob/b9c3c50c130c3ed85272f8f232cc2a036b936f90/docs/spec-questions.md)

## 再利用と依存関係

以下のW2Inパスは調査HEAD `de9ecd2` 基準。技術・仕様と公式パッドの保守は各上流担当に残す。

| 資産 | 所在地 | 方針 |
| --- | --- | --- |
| Runtime Core | `:runtime-core` の `core/Session.kt`、`Protocol.kt`、`InputLedger.kt` | Kotlin/JVMの共有候補。入力検証、セッションと権限チェック、入力保持、`InputTransport` と `HostServices` 契約を再利用 |
| パッケージと署名 | Coreの `PackageReader.kt`、`Manifest.kt`、`Ed25519.kt` | ZIP・manifest・整合性・署名検証を共有。配布元の信頼、再承認、更新失敗時の扱いは製品側で定義 |
| WebView | `:app` の `WebRuntime.kt`、Coreの `WebOriginPolicy.kt` | Coreのoriginポリシーを共有。WebViewはAndroidアプリ側にあるので上流と共有API・ライブラリ化の境界を相談する |
| 保存・管理・権限 | Box `:app` の `PackageStore.kt`、`PrefsPackageStorage.kt`、`MainActivity.kt` | パッケージ管理と保管、初回鍵ピン・権限承認の実装を参考。管理UI、権限を取るAndroid側操作、更新方針はSWingRDPの責務 |
| セッション、Host API、viewport | Box `MainActivity.kt` 内の `RuntimeBinding`、`AndroidHostServices`、`currentViewport()` | 世代、画面の可視性、保留操作の結び付けを参考。Boxの全画面仮定をSWingRDPのInputペイン実寸に置き換える |
| SDKとスキーマ | `sdk/w2in-sdk.js`、`sdk/w2in-sdk.d.ts`、`schemas/` | 参照Coreと互換な版を固定して取り込む。公式パッドの移植元・仕様の変更は各上流で管理 |
| BoxのUIと開発ツール | `:app` の `MainActivity.kt`、debug/releaseの `TestHooks.kt`、`:tools` | Input-first、管理画面、診断の設計を参照。Box本体・開発者向け操作を製品にそのまま載せない |
| 回帰試験と外部互換 | Coreの `SessionTest`、`InputLedgerTest`、`PackageReaderTest`、`ManifestParserTest`、`WebOriginPolicyTest`、`:transport-legacy` の `LegacyTcpTransportTest` | 上流の検証資産を再利用。BoxのTCPアダプターはDisplayへ接続するクライアントのため参照用途。SWingRDPの既存サーバーは維持 |

[W2Inモジュール構成](https://github.com/KAKURITU-P/W2In/blob/de9ecd26a6b9dea84ca8c585585655af4e243904/settings.gradle.kts) · [Core](https://github.com/KAKURITU-P/W2In/tree/de9ecd26a6b9dea84ca8c585585655af4e243904/runtime-core) · [Box Android実装](https://github.com/KAKURITU-P/W2In/tree/de9ecd26a6b9dea84ca8c585585655af4e243904/app/src/main/java/dev/w2in/reference) · [公式パッド](https://github.com/KAKURITU-P/W2In-Pads/tree/b9c3c50c130c3ed85272f8f232cc2a036b936f90/packages)

**依存候補**。CoreはJVM 17、`net.i2p.crypto:eddsa:0.3.0`、JVMのコンパイル・試験では `org.json:json:20240303` を使用。Androidではプラットフォームの `org.json` を使う構成を維持し、競合・署名検証・Java/Kotlinバイナリ互換を確認する。BoxはminSdk 28・compile/target 34、現行SWingRDP HostはminSdk 33・compileSdk 35・targetSdk 34。BoxのSDK値を製品へ一括移植する必要はない。製品同梱前に上流LICENSE/NOTICEと推移依存の帰属・配布条件を確認する。

**供給方法**。共有可能なCoreは上流のバージョン固定モジュールを優先。公開済みで再現可能なモジュール配布が確認できるまで、初回PoCでは明示的にピン留めした参照チェックアウトでAPI互換を確認できる。BoxのAndroid側境界は保守担当と抽出・共有を調整する。恒久forkやBoxのAPK依存を避け、ソース参照から再現可能な統合ビルドへ進む。

## 内部Input Transportと既存TCP

```text
.w2in → origin制限済みWebView → W2inSession → ホスト内InputTransport
                                                   ↓
内蔵Trackpad ────────────────→ InputDispatcher → RdpController → FreeRDP
互換Input／WingRDPass → 127.0.0.1:3390 ────────────────↑
```

- W2INの `InputTransport` をHost内で実装する。Coreの型付きイベントから既存RDP処理へ写像し、TCP・JSONを介さない。適切な接続状態とリモート画面情報だけをCoreへ返し、プロファイルや認証情報は渡さない。
- イベント対応表でSet-1・extended、BMP Unicode、ボタン・パルス、相対移動、スクロール、Display touchを照合する。倍率適用を一か所に限定し、非対応イベントは明示する。W2IN側の切断要求がRDPセッション自体の終了を意味するかは製品側で決める。初期案ではInputの解放・解除までに限定する。
- 同時に1つの入力所有者とする。既存 `InputDispatcher` の所有者取得・交代・押下解放を利用し、W2IN Runtimeの世代とRDP接続の世代を区別する。明示切替、管理画面表示、背面化、クラッシュ、TCP切断、RDP再接続で該当所有者の保留入力を解放し、古いキューと応答を落とす。押下解放は前世代の有効な接続へ順序を保って配送し、再接続先へ持ち込まない。明示的な入力切替はRDPを切断しない。
- TCPは既存プロトコル・IPv4 `127.0.0.1:3390` を維持。初期状態は無効とし、利用者が明示的に有効にした場合だけ待ち受ける。接続元の認証はないため、任意の到達可能なローカルアプリによる接続・入力注入・占有が起こり得る。内部入力が選択中ならTCPによる所有権奪取を許さず、設定無効化時は既存接続も閉じる。外部Inputとの切替UXと旧設定の移行は確定時に文書化する。

## セキュリティ境界

- BoxはパッケージIDと署名鍵、または未署名インストールIDからoriginを分離し、ローカルアセット応答、ネットワーク禁止、CSP、ナビゲーション制限、ファイル・コンテンツアクセスの無効化を組み合わせる。既存の `addJavascriptInterface` は呼出し元フレームのoriginをネイティブ側で識別できないため、frame・remote navigation・危険なURLを閉じる。統合時にorigin・main frameを検査できるブリッジへの移行可否を評価する。
- HostはWebViewと同じアプリにRDP接続用の `INTERNET` 権限と秘密情報を持つ。WebViewのレンダラ構成・コンテンツ隔離はA案のHost/Runtime別UIDと同じ保証を与えない。単一APKは単一プロセスを意味しない。パッケージにはWebコンテンツだけを実行させ、ネイティブコード、任意ファイル、任意ソケット、Binderの汎用プロキシを公開しない。サービスワーカー、リダイレクト、サブフレーム、外部URLとループバックを含めてネットワーク遮断を確認する。
- パッケージ保存、WebView origin、HostのRDPプロファイル／資格情報／証明書信頼を分離する。同時に使う別プレビューやブラウザにRuntime用originを持たせない。ログ・エラー応答にも秘密情報を含めない。
- 鍵ピンと新しい権限への再承認を継承する。署名は鍵保有者を識別し、安全性や権限の許可は別途判定する。署名変更・署名なし・バージョン降格・破損・新版失敗時の扱いと旧データ保持を明文化する。
- Host APIは必要機能だけを許可リスト化する。SAF文書、触覚、クリップボード書込み、共有などは機能別の承認と可視性を確認する。非同期処理は開始時と結果受領時の両方でパッケージの識別子とセッション世代、現在の権限を照合し、切替後は結果を破棄する。
- 管理画面、画面非表示、Input交代では入力権限とフォーカスを無効化し、保持キー・ボタンを解放する。RDPセッションを終了する操作は製品の信頼されたUIで行う。

## UI候補と変更予定

既存のInput対RDPの標準分割比率27:31とFoldレイアウトを維持する。BoxのInput-firstを参考に、通常状態ではInputペインにパッケージを表示し、軽い選択UIと、追加・更新・権限を扱う管理画面を分ける。管理中もRDP描画を維持する案を優先する。切替や全画面復帰はRDPのセッション・リモート解像度への変更と分離する。

InputペインのCSS viewport・densityとInsets、RDP側の解像度を分ける。Android BackはIME、Inputの一時UI、SWingRDP画面の順序を検討し、パッケージへ通知する方法は上流仕様確認まで保留する。IMEリサイズと回転・Activity再生成でviewportを更新し、背面化とは別に入力の受理可否を管理する。選択・パッケージデータは保持し、必要ならWebViewを安全に再生成する。最終導線は企画担当が決める。

| 変更候補 | 予定範囲 |
| --- | --- |
| 新規 `app/src/main/kotlin/dev/swingrdp/w2in/` | Android Runtime Binding、Host Services、コアへの直接Transport、管理アダプターの候補 |
| 既存の `app/src/main/kotlin/dev/swingrdp/integration/` | `DisplayActivity.kt`、`WorkspacePanes.kt`、`InputPane.kt`、`InputUiState.kt`、`InputSelection.kt`でペイン・選択・寿命を統合。接続画面・ProfileStoreは保存互換を維持 |
| 既存の `app/src/main/java/dev/swingrdp/integration/` | `HostRuntime.java` と `InputDispatcher.java` に所有者・世代の結線。 `RdpController.java`、既存証明書処理と `LoopbackInputServer.java` は維持し、必要な接点だけを変更 |
| Gradle・配布・通知 | `settings.gradle.kts`、`release-tools/host-gradle/`、`third-party/` は依存と単一APKビルドが確定した段階で更新。A案の設定・ゲストデータは移行設計が決まるまで削除しない |

## 統合順序と検証計画

1. **Core境界の確認**。公開beta.7と調査HEADの差分を固定し、Core供給方法、SDKとパッド版、イベント写像を決める。先にJVMで偽Transportを使って世代切替、保持入力解放、範囲やレート、接続状態、Legacy TCP排他を確認する。
2. **最小Androidペイン**。制限したWebViewで公式 `.w2in` を開き、パッケージ検証、origin・署名・承認、実寸viewport、WebView終了とプロセス復帰を確認。署名・整合性エラー、ネットワーク・フレーム・非同期承認の拒否と、Host秘密情報に届かないことを先に試験する。
3. **RDP・管理統合**。既存のRDP描画を維持しながらVN/FXと内蔵Input、従来TCPの切替を確認する。FX旧JSON、保存、更新、IME・Back、管理画面時の入力停止、回転・Fold・再生成を試験する。
4. **製品受入**。Android実機の認証済みRDPで描画、キー・ポインター・持続入力、バックグラウンド復帰、再認証なしのセッション維持を確認。従来外部InputとWingRDPassの再接続、接続先・証明書信頼・設定の上書き更新、署名と単一APK成果物を確認する。JVM・WSAと物理Androidの結果を分ける。

## 未決事項と次回の着手点

Coreは当面 `includeBuild("third-party/w2in")` による固定ソース参照で製品Gradleに接続した（[内部Input Transport](w2in-input-transport.md)）。恒久的な共有配布方式とAndroid側共有境界は引き続き上流担当と調整する。他の未決事項は正式に固定するコミット、未署名・鍵変更・ロールバックの承認方針、非同期Host APIの初期公開範囲、Back/IMEと管理UI、旧カタログ・ゲストデータの扱い、既存TCP設定の移行。

2026-12-15時点の実測はW2IN Core 70テスト、Host JVM 24テスト、`:host:assembleDebug`、物理端末（Galaxy A142 / Android 16）でのProbe・公式VN/FX v0.2.2起動、origin分離、保存データ維持、外部通信・遷移拒否、RDP未接続時の入力拒否まで。記録は[W2IN Android Runtime](w2in-android-runtime.md)。WSAと認証済みRDPでの実入力は未検証。

次回は **mainの既存 `InputDispatcher` とW2INの `InputTransport` を並べ、イベントと所有権の対応表を作り、JVMの最小直接Transport試験から開始**する。Coreの共有方式が決まるまでBoxのUI移植やA案コードの削除を先行させない。
