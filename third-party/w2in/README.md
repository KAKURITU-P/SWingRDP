# W2IN 統合準備

移植元は [KAKURITU-P/W2In](https://github.com/KAKURITU-P/W2In/tree/2b0fed6) の `2b0fed6`（`v0.1.0-beta.9`）。以下を上流と同じ相対パスで配置し、ソースは変更していない。

| パス | 用途 |
| --- | --- |
| `runtime-core/` | JVM Coreのビルド定義・実装・回帰テスト。`PackageUpdate`／`PackageVersion`（SemVer・更新分類・権限差分）を含む |
| `sdk/`、`schemas/` | JS SDK・型定義とmanifest／protocol／preset-exportのJSON Schema |
| `app/src/main/java/dev/w2in/reference/` | `WebRuntime.kt`、`PackageStore.kt`、`PrefsPackageStorage.kt` の参照用スナップショット |
| `LICENSE`、`NOTICE` | Apache-2.0、W2IN contributorsの著作権と上流の第三者表示 |

`settings.gradle.kts` はSWingRDP側で追加した独立JVM構成。ルートGradle、Androidソースセット、APKには接続していない。CoreはKotlin JVM 1.9.23・JDK 17、`net.i2p.crypto:eddsa:0.3.0`、コンパイル／テスト用 `org.json:json:20240303`、テスト用JUnit 4.13.2。製品側はAndroid標準の `org.json` との互換性と推移依存の配布条件を確認する。Android側3ファイルはプラットフォームのWebView・Android APIとCoreに依存する。BoxのMainActivity、RuntimeBinding、開発者モード、TCPクライアントは上流参照のみ。

## 次回の着手

1. JDK 17とGradle 8.7で `gradle -p third-party/w2in :runtime-core:test` を実行し、独立ベースラインを記録する。`2b0fed6` では70テスト成功。
2. [統合計画](../../docs/W2IN-INTEGRATION.md)に沿って、`InputTransport` と既存 `InputDispatcher` のイベント・所有権・押下解放を対応表にし、JVMの直接入力試験を追加する。`2b0fed6` の `PackageUpdate`／`PackageVersion` はSWingRDP側のパッケージStoreで使用中。
3. Coreの共有配布方式を上流担当と決める。当面は `includeBuild` による固定ソース参照。Android側は必要なクラスを選び、WebView・権限・管理の境界を確認してから製品コードに接続する。

上流更新時は新しいコミットを選び、上記の同じ相対パスを一括で取得する。差分、Coreテスト、SDKとスキーマの互換性、NOTICEを確認してから参照コミットを更新する。SWingRDP固有のコードはこのスナップショットの外で管理する。
