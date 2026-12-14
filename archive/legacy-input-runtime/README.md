# 旧 Input Runtime（v1.0.0 で製品から除外）

SWingRDP v1.0.0 は W2IN を標準 Input とし、Host 単一 APK で動作する。このディレクトリは、それ以前の NEXTVM ベース Input Runtime に属していた Host 側ソースのアーカイブであり、製品ビルドには含まれない。

## 除外したもの

- 別 APK の Input Runtime を起動・描画する `RuntimePane` と関連 UI
- APK Input のカタログ、取り込み、承認、バージョン試行
- Runtime APK の配布・検証・インストールと ContentProvider
- 旧 Runtime の状態管理（旧 `InputUiState`）

旧 Runtime 本体のソースはリポジトリ直下の `input-runtime/`、`runtime-preview/`、`poc/` と、保全ブランチ `archive/pre-w2in-main`、`archive/plan-a-apk-runtime`、`research/plan-c-isolated` に残る。これらはビルド対象ではない。

## 既存データの扱い

v1.0.0 は次を削除しない。

- 端末にインストール済みの旧 Runtime アプリ（`dev.swingrdp.input.runtime`）とそのゲストデータ・プリセット
- Host の私有領域に保存された旧カタログ APK
- 既存の接続先、証明書信頼、設定

v1.0.0 に更新しても旧 Runtime アプリは別パッケージのまま残るが、新しい Host UI からは起動しない。

## 移行案

1. 必要な VN／FX のプリセットを、旧 Runtime の画面から JSON 等へエクスポートする。
2. W2IN 版の公式 VN／FX（W2In-Pads）を SWingRDP に取り込み、承認する。旧パッケージが未署名、新版が署名付きの場合は信頼主体が変わるため、権限と保存データは自動継承されない。必要なデータは Input 自身のエクスポート／インポートで移す。
3. 旧 Runtime を引き続き使う必要がある場合は、公開済みの v0.3.1 以前へ戻せる。旧 Runtime APK とデータは残っているため、Host を戻すだけで再び接続できる。
4. 旧 Runtime とゲストデータが不要になった後、利用者自身の判断でアンインストールする。v1.0.0 は自動削除しない。
