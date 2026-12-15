# WingRDP UI移植（feature/wingrdp-faithful-ui）

WingRDP本家のデザイン言語・操作体系をSWingRDPへ移植し、SWingRDP固有の
機能（W2IN Input、論理二画面、Legacy TCP）を同じ規則で統合した記録です。
内部機能（FreeRDPセッション、証明書、資格情報、W2IN Runtime、署名検証）は
変更していません。

## 参照元

| 用途 | 参照 | 基準 |
| --- | --- | --- |
| UI・UXの原本 | [KAKURITU-P/WingRDP](https://github.com/KAKURITU-P/WingRDP) | `f2656aa`（v1.4.2、ローカル `H:/AIcoder/Bionic/WingRDP-src` と同一） |
| W2IN管理の参照 | [KAKURITU-P/W2In](https://github.com/KAKURITU-P/W2In) | `2b0fed6`（v0.1.0-beta.9、`third-party/w2in` の固定スナップショット） |
| 機能の原本 | SWingRDP `main` | 引継ぎ基準 `74279ba` |

参照したWingRDPのファイル:

- `main-client/.../MainActivity.kt`（接続フォーム、プリセット、解像度、状態表示）
- `main-client/.../SettingsActivity.kt`（設定画面、保存・破棄、`field`／`spinner`）
- `main-client/.../ThemeHelper.kt`、`LocaleHelper.kt`（テーマ・言語の適用）
- `main-client/.../AppSettings.kt`、`ProfileStore.kt`（設定・プリセットの保存先）
- `input-pad/.../PadActivity.kt`（Inputパネルのヘッダー構成）
- `main-client/src/main/res/values{,-night}/{colors,themes,strings}.xml`

## 共通デザイン基盤（WingUi）

`WingUi.kt` をWingRDPの部品定義へ合わせて拡張し、全画面で共有しています。

- 配色はWingRDPの `colors.xml`／`values-night/colors.xml` と同一（変更なし）。
- 画面タイトル: 20sp、`text_strong`、余白 48/40/48/16。
- 接続フォーム: 左右32dp、設定画面: 四周24dp。
- 入力欄・スピナー・ボタン: 角丸なし、1dp境界、48dp最小高。
- スピナーは `simple_spinner_item` を本家と同じ文字色・余白で装飾した
  アンカー付きドロップダウン。選択肢をAlertDialogへ置き換えない。
- 主操作は `accent` 背景、副操作は `button`／`button_alt` 背景。
- `field(label, control)` は本家設定画面と同じ 16dp上余白＋ラベル14sp＋6dp間隔。
- ライト／ダークは `values-night` を利用し、表示言語・テーマは
  `DisplayUi.wrap` でActivityのContextへ適用する（本家のLocaleHelper／ThemeHelper相当）。

## 画面ごとの変更

### 接続設定

| 変更前 | 変更後 |
| --- | --- |
| 独自ヘッダー（25sp太字、4dp余白） | WingRDPのタイトル（20sp、48/40/48/16）＋状態行 |
| プリセット選択が中央のAlertDialog | プリセットパネル内のアンカー付きSpinner（本家と同じ構成） |
| Input一覧を常時展開 | 現在のInputだけを表示するコンパクトなSpinner。タップで一覧を展開 |
| Input追加・管理が一覧内 | 選択欄直下の「Input管理」 |
| 独自の横幅4dpフォーム | 32dpフォーム、48dp箱型入力欄 |
| パスワードは入力タイプ任せ | `PasswordTransformationMethod` を明示適用（既定でマスク） |
| 詳細設定がAlertDialog | 専用 `SettingsActivity` へ分離 |
| 解像度・接続・保存・削除の配置が独自 | 本家の順序（解像度 → 接続 → 保存 → 削除 → 詳細）に合わせ、Input欄だけを固有に挿入 |

プリセットの保存仕様（名前・ホスト・ポート・ユーザー・ドメイン・解像度・
証明書ピン・暗号化保存）とInput選択の永続化キー `selectedInput` は維持して
います。

### 詳細設定（SettingsActivity）

WingRDPの `SettingsActivity` と同じ構成で、単一の巨大ダイアログを廃止しました。

- 一般: 表示言語（端末設定／日本語／英語）、テーマ（端末設定／ダーク／ライト）、
  接続中のシステムバー非表示
- RDP接続: ドメイン、証明書SHA-256、確認済み接続先の表示
- 表示とレイアウト: Input配置（自動／上下／左右）、分割比率スライダー、初期値へ戻す
- Inputと操作: 内蔵Input設定、Legacy TCP（既定無効・明示的有効化・127.0.0.1:3390）、
  W2IN Input管理
- アプリ情報: バージョン、GitHub Releases、オープンソースライセンス
- 保存: 「設定を保存して戻る」で確定、「保存せずに戻る」／Backで破棄

### 接続中のInputメニュー

- 固定のコンパクトなヘッダー、重み1のスクロール領域、固定フッターの3領域に整理。
- 主役はInput一覧。選択中のInputは2dpのaccent境界・太字・チェックで識別。
- Input追加・管理は一覧の直後。
- 「表示切替」をフッターに常設し、再接続・切断・接続画面・設定は
  「その他」の二次メニューへ分離。
- 先頭項目が見切れないよう、一覧は先頭から描画し自動スクロールしない。
- Backは内蔵Input／W2INで共通してメニューを開閉。IME表示中はIMEを閉じる。
- メニュー表示中は入力を停止し、同じInputへ戻るときはWebViewを再生成せず
  Transportのみ再接続する既存動作を維持。

### Input管理（InputManagerActivity）

W2IN Box beta.9の管理機能（一覧、版、ロールバック、権限、保存データ、
信頼主体変更、移行、削除、取込）を維持しつつ、実行と管理の分離を維持。
画面を一覧と詳細の2段にし、すべての行をWingRDPの角丸なし・1dp境界に統一。
W2IN固有の配色は使用していません。

## 検証

- `:host:assembleDebug`: 成功
- `:host:testDebugUnitTest`: 成功（既存のHost JVMテスト、W2IN Coreテストは既存基準）
- `:host:lintDebug`: エラーなし（既存の警告のみ）
- `:host:assembleRelease` + 既存WingRDP鍵で署名: 成功
- 署名証明書 SHA-256: `7fbd1083ef5ad508424999a40fc9991db2a4a995943f552e7db7629e86a7cc1d`
- 検証APK（UI確認用）: `build/ui-port/SWingRDP.apk`
  （SHA-256は同ディレクトリの `SHA256SUMS.txt`）
- 正式版APK: `build/release-v1.0.0/SWingRDP.apk`（versionCode 21、22,333,493バイト、
  SHA-256 `D34EC77BF9FF287ACBD385B4320DB70B63759E4FD8EB4A187250BC9E5D3B3E36`）

## 未検証・残件

- 実機での目視比較（余白、文字サイズ、色、ライト／ダーク、日本語／英語）
- 縦・横・Fold、分割比率変更、Activity再生成
- 接続中の実RDPでの描画と入力、IME、Back、全画面復帰
- W2IN Box beta.9の管理UIそのものはローカルに無いため、UIはWingRDPの規則で
  構成し、管理機能の意味は同梱の上流参照実装（`PackageStore.kt`、
  `PrefsPackageStorage.kt`）と既存SWingRDP実装で照合した。

代表者が実機を使用中のため、ADB操作・APKインストール・データ消去は
行っていません。
