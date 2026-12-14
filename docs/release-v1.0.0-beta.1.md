# SWingRDP v1.0.0-beta.1

実機検証用の初回 Pre-release。単一の `SWingRDP.apk`（versionCode 20、versionName 1.0.0）。

## 内容

- W2IN を標準 Input として Host APK に統合した（W2IN Runtime Core と制限済み WebView。W2IN Box APK には依存しない）。
- `.w2in` の取り込み、署名・整合性検証、権限承認、更新判定、ダウングレード確認、保持版のロールバック、保存データ管理。
- W2IN の入力を内部の型付き Transport から `InputDispatcher` を経て RDP へ配送する。入力所有権がない場合は成功扱いにしない。
- Input ペイン内の Input 選択メニュー。内蔵 Trackpad と W2IN Input を同列に扱い、Android Back で開き、再度 Back で元の Input へ戻る。メニュー表示中は保持入力を解放する。
- Legacy TCP Input（IPv4 `127.0.0.1:3390`、既定無効、利用者が明示的に有効化）。接続元認証はない。
- 論理2画面、27:31 基準の分割比率、RDP 解像度と Input viewport の独立管理、全画面切替、既存の接続先・証明書信頼管理を維持。
- 新しい公式アプリアイコン（Adaptive Icon と従来形式）。
- 旧 NEXTVM Input Runtime を製品から除外した。旧 Runtime APK、ゲストデータ、プリセットは削除しない。

## 署名

- applicationId `dev.swingrdp.app`。
- WingRDP 系列の既存署名鍵を継続使用（`CN=WingRDP`、証明書 SHA-256 `7fbd1083ef5ad508424999a40fc9991db2a4a995943f552e7db7629e86a7cc1d`）。
- 公開 v0.3.0 APK と同一の署名者。versionCode 20 は既存インストール（12）より新しい。
- APK Signature Scheme v3。

## 未検証事項

- 認証済み RDP 接続先での実入力配送とセッション継続。
- WSA での動作。
- Input ペイン内メニューの端末操作。
- IME 表示中の操作、回転、Activity 再生成、Fold 端末。
- WebView renderer のクラッシュ復帰。
- Legacy TCP Input との実機同時使用。
- 署名付き W2IN 公式パッド v0.2.3 の端末取り込み、未署名版からの信頼主体変更、保存データ移行。
- ランチャー上のアイコンの目視確認。
- 既存インストールへの実更新（署名互換と versionCode は検証済み）。実機へのインストールは代表者が行う。

## データ

既存の接続先、証明書信頼、設定を保持する。旧 Input Runtime アプリとそのゲストデータは別アプリのまま残り、この APK は自動削除しない。
