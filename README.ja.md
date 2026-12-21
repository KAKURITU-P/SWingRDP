# SWingRDP

[English](README.md) | [ポータル](https://kakuritu-p.github.io/W2IN-Family/) | [Wiki](https://github.com/KAKURITU-P/W2In/wiki)

一般的な Android 端末から Windows PC を RDP で操作できます。リモート画面と Input パネルを同じ画面に配置できるため、PC 画面を見ながらキーボード/マウス操作を送れます。

- **こんな用途に**: LG Wing 以外の Android 端末で、操作パネル付きの PC 遠隔操作をしたい方。
- **できること**: RDP 表示とソフトウェア Input レイアウト、W2IN Input パッケージ対応、接続プリセット保存、ローカル/LAN 入力経路オプション。

<img src="docs/images/desktop-and-input.webp" alt="1台の Android 端末にリモートデスクトップと Input パネルを表示した SWingRDP" width="280">

*SWingRDP: リモート画面と Input パネルを1台の Android 端末上で論理的に分割して表示します（LG Wing の物理2画面には依存しません）。*

## はじめに

- **ダウンロード**: [最新リリース](https://github.com/KAKURITU-P/SWingRDP/releases/latest)
- **直接ダウンロード**: [SWingRDP.apk](https://github.com/KAKURITU-P/SWingRDP/releases/latest/download/SWingRDP.apk)
- **動作環境**: Android 10（API 29）以降、ARM64（arm64-v8a）

代表が Android 17 実機で動作を確認しています。Android 10〜12L の実行時検証は未完了で、この確認は全機能の回帰結果ではありません。
- **ライセンス**: Apache License 2.0

インストール前に、リリースページの `SHA256SUMS.txt` と APK の SHA-256 を照合してください。

## 概要

SWingRDP は Android 向けの RDP クライアントです。画面を RDP 表示領域と Input 領域に分けて表示し、LG WING の物理構造には依存しません。UI は WingRDP のデザインと操作体系を踏襲しています。

接続には FreeRDP を使用し、Input には同じ APK に含まれる W2IN Runtime を使います。内蔵 Trackpad Input を利用でき、必要に応じて W2IN Input パッケージ（`.w2in`）の追加や、互換 Legacy TCP Input の利用もできます。

Display はリモート解像度や DPI を変えずにローカルで拡大・移動できます。第三者の W2IN Input は、SWingRDP の実験的な拡張 API を通じてこのローカル表示制御を要求できます。

## 主な機能

- **Windows PC の遠隔操作**: Android 端末から RDP で Windows PC に接続して操作できます。
- **論理二画面**: リモート表示と Input 領域を 1 台の端末に表示します。標準の分割比率は 27:31 で、端末がヒンジ情報を提供する場合は境界を避けます。分割比率と配置は変更できます。
- **Input の選択**: 内蔵 Trackpad Input を使えます。追加の W2IN Input パッケージ（`.w2in`）や互換 Legacy TCP Input も利用できます。内蔵 Input を使うだけなら、外部 Input パッケージの追加は不要です。
- **W2IN パッケージ管理**: **Input 管理** から `.w2in` の追加、権限確認、承認、更新、ロールバック、削除ができます。開発者が申告する情報と Runtime が確認した情報は分けて表示します。
- **セッション操作**: 接続中は Android Back で Input メニューを開けます。Input 切替、表示切替、全画面、再接続、切断、設定を利用できます。Back の動作や Input 端のジェスチャー保護も設定できます。
- **ローカル Display ズーム**: Display タッチ OFF 時に Display をピンチで拡大、2本指ドラッグで移動、ダブルタップ（またはメニュー）でリセットできます。内蔵 Trackpad のピンチでもリモートカーソル基準で拡大できます。Input は最前面のまま、RDP 解像度は変わりません。
- **SWingRDP 拡張 API**: W2IN Input は `content/extensions/SWingAPI.json` を宣言し、別途の利用者承認を得た場合に `display.zoomBy`、`display.panBy`、`display.reset`、`display.getState`、`describe` を呼べます。これは SWingRDP 固有の拡張で、W2IN 標準 API ではありません。
- **接続・表示設定**: 接続品質（自動/バランス/低帯域/カスタム）、日本語/英語 UI、ライト/ダーク/端末設定テーマを選べます。
- **Legacy TCP（互換）**: 既定は無効です。利用者が有効化したときだけ IPv4 ループバック `127.0.0.1:3390` で待ち受けます。接続元は認証されません。
- **証明書確認**: 未信頼の証明書ではホスト・ポート・SHA-256 を表示します。その接続先の信頼例外は、承認して接続に成功した場合だけ保存します。

## 動作環境と互換性

| 項目 | 要件 |
| --- | --- |
| プラットフォーム | Android 10（API 29）以降 |
| CPU | arm64-v8a |
| RDP | 接続先 PC でリモートデスクトップが有効であること |
| Input | 内蔵 Trackpad、W2IN パッケージ（`.w2in`）、または互換 Legacy TCP Input |
| 言語 | 日本語 / 英語 |

16 KiB ページ端末、Bluetooth RFCOMM、ChromeOS、Fold 実機など、未検証の環境と現時点の制限は[既知の制限](docs/known-limitations.md)を参照してください。

## 導入と更新

1. `SWingRDP.apk` を ARM64 の Android 10 以降端末へインストールします。
2. 接続画面でプリセット、ホスト、ユーザー名、パスワード、リモート解像度、Input を設定して接続します。
3. 追加の W2IN Input を使う場合は、**Input 管理** から `.w2in` を追加し、権限を承認してから選択します。
4. 更新: 同じ applicationId と署名系譜のビルドは上書き更新でき、アプリデータは引き継がれます。異なる署名の APK ではアンインストールが必要で、保存データは失われるため、必要な設定は事前に控えてください。
5. 旧 Input Runtime APK は不要です。旧 Runtime のゲストデータは自動削除されませんが、現行版では使用しません。

<img src="docs/images/reinstall-confirmation.webp" alt="再インストールの確認画面" width="220">

*再インストール確認: 表示内容を確認してから承認してください。*

## 使い方

- 接続先を登録し、一覧から接続します。
- セッション中は Input メニューから Input の切替、表示の切替、全画面、再接続、切断、設定を開けます。
- Input 領域では、内蔵 Trackpad、選択した W2IN Input、または互換 Legacy TCP Input を操作します。
- 設定では、表示言語、テーマ、Input 配置、分割比率、接続品質、Legacy TCP、W2IN Input 管理、アプリ情報・ライセンス、セッション表示（全画面、Back、ジェスチャー保護）を変更できます。

| 接続画面 | Input の選択 |
| --- | --- |
| <img src="docs/images/connection-settings.webp" alt="保存済みの接続先を表示した接続設定画面" width="220"> | <img src="docs/images/input-selection.webp" alt="Input の選択画面" width="220"> |

*接続画面: 保存した接続先の管理と接続を行います。*

内蔵 Trackpad、W2IN パッケージ、互換 Legacy TCP Input から選べます。W2IN パッケージは Input 管理で追加・承認します。

### 使用例

<img src="docs/images/task-manager-and-input.webp" alt="リモートデスクトップのタスクマネージャーと同じ画面に Input パネルを表示" width="220">

*例: リモート PC のタスクマネージャーを、同じ Android 画面の Input パネルから操作します。*

## 既知の制限

- 実機での UI 表示、RDP 接続・描画・入力、証明書検証の一部は未検証です。
- 拡張 API は SWingRDP 固有で、W2IN 標準 API ではありません。契約 1.0 は文書化された互換方針に従いますが、実機での網羅確認は未完了です。
- 半角／全角キーの IME 問題は、代表の Windows 環境で日本語キーボード配列 DLL を `KBD106.DLL` へ変更して改善しました。アプリが自動変更するものではありません。[Windows のキーボード配列](docs/windows-keyboard-ime.md)
- Legacy TCP は接続元を認証しません。有効化中は同じ端末の他のアプリも接続できます。
- 16 KiB ページ端末、Bluetooth RFCOMM、ChromeOS、Fold 実機などは未検証です。

最新の一覧は[既知の制限](docs/known-limitations.md)にあります。

## 関連プロジェクト

- [Split GODAN](https://github.com/AoneSenbongi/SplitGODAN) - SWingRDP の Display ズーム拡張を利用する第三者の W2IN Input（独立開発）。
- [WingRDP](https://github.com/KAKURITU-P/WingRDP) - LG Wing 向け RDP クライアント。Input プロトコルと UI の参照元。
- [W2In](https://github.com/KAKURITU-P/W2In) - W2IN 規格、Runtime、W2IN Box。
- [W2In-Pads](https://github.com/KAKURITU-P/W2In-Pads) - W2IN 向け VN / FX パッケージ。
- [WingRDPad VN](https://github.com/KAKURITU-P/WingRDPad-VN) / [WingRDPad FX](https://github.com/KAKURITU-P/WingRDPad-FX) - WingRDP 用カスタム Input（レガシー TCP）。
- [W2IN Family ポータル](https://kakuritu-p.github.io/W2IN-Family/) - 全製品の案内。

## ドキュメントと開発

- [W2IN 統合計画](docs/W2IN-INTEGRATION.md)
- [既知の制限](docs/known-limitations.md)
- [セッション表示・Back・ジェスチャー](docs/session-controls.md)
- [v1.4.1 Input UX とチュートリアル原本の記録](docs/input-ux-1.4.1.md)
- [ローカル Display ズーム](docs/local-display-zoom.md)
- [Display Overlay](docs/display-overlay.md)
- [SWingRDP 拡張 API](docs/swing-extension-api.ja.md) / [English](docs/swing-extension-api.md)
- [W2IN Runtime Extension Design Guidance](https://github.com/KAKURITU-P/W2In/blob/main/docs/36-runtime-extension-guidance.md)（非規範の参考文書）
- [Windows のキーボード配列と半角／全角キー](docs/windows-keyboard-ime.md)
- [Android 10 互換性](docs/android10-compatibility.md)
- [接続品質](docs/quality-settings.md)
- [パッケージ情報表示](docs/package-info-presentation.md)
- [ビルド手順](docs/building.md)（日本語）
- [リリース履歴](docs/release-history.md)（日本語、旧 README から移設）
- [リリースノート](https://github.com/KAKURITU-P/SWingRDP/releases)

## コントリビューター

- [AoneSenbongi](https://github.com/AoneSenbongi) - Display Overlay の原案・初期実装（PR #4）、分割GODANの開発。
- [KAKURITU-P](https://github.com/KAKURITU-P) - SWingRDP メンテナー。

## ライセンスと帰属

SWingRDP 独自のコードは Apache License 2.0（[LICENSE](LICENSE)）です。再利用したコードと同梱ライブラリの条件は [third-party](third-party) を参照してください。FreeRDP、OpenSSL、W2IN などの第三者の著作権表示とライセンス通知を保持します。
