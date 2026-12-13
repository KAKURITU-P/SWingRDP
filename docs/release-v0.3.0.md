# SWingRDP v0.3.0

Android 13以降のarm64-v8a端末向けのPre-releaseです。Host APKだけでRDPと内蔵Inputを使えます。外部Inputを画面内に収容する場合は、**Input → Runtime管理** から対応するInput Runtimeを導入してください。

## 主な変更

- 接続先・Input・設定へ直接移動できるようにしました。Input選択、APK管理、Runtime管理を分け、接続中はメニューからInputを切り替えられます。
- Activity再生成後に、同じ外部Inputの描画面とTCP接続を維持します。明示的なInput切替では旧入力を解放します。
- 同一パッケージ・同一署名の上位版を、新しいSHA-256を承認してから試行できます。新版の初回描画を確認して確定し、起動・描画に失敗した場合は旧版を復元します。**旧版の設定・プリセットは新版へ引き継がれません。** 旧APKと旧データは保持され、新版は初期状態で開始します。
- Display設定で「自動・上下・左右」を選べます。物理ヒンジの分離・遮蔽が報告された場合は、ヒンジを避ける配置を優先します。RDP側の解像度とローカルの分割比率はそれぞれ設定できます。

## 配布ファイル

| ファイル | 用途 |
| --- | --- |
| `SWingRDP.apk` | RDPクライアントと内蔵Input。versionCode 10。 |
| `SWingRDP（InputRuntime）.apk` | 外部Inputの収容用。versionCode 9。 |
| `SHA256SUMS` | 両APKのSHA-256。 |

両APKのversionNameは0.3.0です。既存のパッケージIDとWingRDP系列の署名系譜を使用しています。GitHubがRuntimeのファイル名を正規化しても、Hostは対応タグとAPKのハッシュ・署名・バージョンを照合します。ObtainiumではHostとRuntimeを別々に登録し、Pre-releaseを含めて追跡できます。 [Obtainiumインポート設定](https://github.com/KAKURITU-P/SWingRDP/blob/v0.3.0/docs/obtainium.json)

## 検証と既知の制限

- WSAで、実際にクラッシュする試験用新版からの旧版・プリセットの復元、正常版での初回描画と確定、VN／FX／旧Inputの収容、Activity再生成、模擬ヒンジ、TCP入力とローカルTLSの回帰を確認しました。Android 16実機では先行のv0.3.0検証ペアを上書き導入し、Display設定と別UIDのRuntime認識をADBで確認しました。
- **Fold実機固有の開閉・半開き、Obtainiumによる実更新、認証済み実RDPセッションを維持したInput切替・描画復帰は未検証です。**
- HostとRuntimeは別UIDで、RDP認証情報はHostに保持します。Runtime内のゲストは同じUIDと権限を共有し、ゲスト間のOSレベルの隔離はありません。
- 従来TCP入力は初期無効で、有効時は端末内の `127.0.0.1:3390` で待ち受けます。接続元認証がなく、同じ端末の別アプリも接続できます。収容Input専用の認証済み通信経路は未成立です。 [既知の制限と検証範囲](https://github.com/KAKURITU-P/SWingRDP/blob/v0.3.0/docs/known-limitations.md)
