# SWingRDP v0.2.1 Runtimeの導入と更新

## 利用者向け

1. Android 13以降のARM64端末に、署名済みの `SWingRDP.apk` をインストールする。内蔵InputはHostだけで利用できる。
2. **メニュー → Inputを切替・管理** を開く。未導入の場合は **Input Runtime を取得**、旧版の場合は **Input Runtime を更新** を選ぶ。
3. 取得と検証が終わったら **Android インストーラーを開く** を選び、Androidの確認画面でインストールする。提供元の許可を求められた場合は、Android設定でSWingRDPを許可し、カタログへ戻ってインストーラーを開く。
4. 元の画面で署名が確認されたRuntimeのバージョンを確認し、Input APKをカタログから適用する。APK原本の承認手順は従来と同じ。

Hostからのインストール起動はRDP接続中には行えない。取得を中断した場合は一時ファイルを片付ける。GitHubへの接続に失敗した場合はカタログで再試行できる。

## 配布と互換性

| 項目 | v0.2.1 |
| --- | --- |
| Host | `SWingRDP.apk`、`dev.swingrdp.app`、versionCode 9 |
| Runtime | `SWingRDP（InputRuntime）.apk`、`dev.swingrdp.input.runtime`、versionCode 4 |
| 照合用 | `SHA256SUMS` |
| GitHub | タグ `v0.2.1`、Release名 `SWingRDP v0.2.1` |
| versionName | 両方とも `0.2.1` |

- v0.2.0の製品Runtime（versionCode 3）はv0.2.1 Hostで引き続き使用できる。v0.2.1 Runtimeの描画・承認プロトコルはv0.2.0 Hostと共通。Hostが先に更新された場合もRuntimeが先に更新された場合も、既存のアプリIDとWingRDPの署名系譜で上書きできる。
- v0.2.1 Hostは、署名済みのRuntime 3・4を使用する。互換外の旧版には4を提供する。5以上へ先に更新された場合はHostの更新を案内し、ダウングレードは開始しない。署名違い、無効化、互換範囲内のデバッグ版は使用しない。Runtimeが使えない間も内蔵Inputを使える。
- Hostは `v0.2.1` の特定のRuntime APKを取得する。HTTPSの接続先、埋め込みSHA-256、APKのパッケージID、署名証明書、versionName／versionCode、Android要件を検証する。APKはHostの非公開領域へ保存し、インストーラーにだけ一時読取権限を渡す。再度確認した時点でObtainium等による更新が完了していれば、Hostはインストールを開始しない。
- APK収容の承認、一回限りのチケット、別UID、RDPの証明書検証とセッション管理はv0.2.0を引き継ぐ。Runtime内のゲスト間ではUIDと権限を共有する。認証付きの内部Input専用経路は未成立。従来TCPの受付は初期無効で、明示的に許可した場合のみIPv4ループバックで待ち受ける。

## Obtainium

[obtainium.json](obtainium.json) をObtainiumのインポート機能で読み込む。同じリポジトリに対して `dev.swingrdp.app` と `dev.swingrdp.input.runtime` の2件が登録される。各フィルターは対応するAPKだけを選び、v0.2.0の旧ファイル名も対象に含める。プレリリースを追跡する。手動追加にも同じJSON内の `apkFilterRegEx` を使える。

Obtainiumが先にインストールした場合は、Hostが導入済みバージョンを認識する。ObtainiumでRuntimeを更新する場合も、RDP接続を閉じてから行う。Obtainium側のインストールはHostの制御範囲外。 [Obtainium公式Wiki](https://wiki.obtainium.imranr.dev/deep_links/)

## ビルドと署名

1. [製品Runtimeのビルド手順](product-runtime-v0.2.0.md) を使い、v0.2.1用の `Prepare-ProductRuntime.ps1` でversionCode 4のRelease Runtimeを作る。
2. `Sign-ReleasePair.ps1 -UnsignedRuntime <未署名Runtime>` と署名パラメーターを指定し、先に `SWingRDP（InputRuntime）.apk` を署名する。
3. `Build-Apk.ps1 -SignedRuntime <手順2のAPK>` と既存のビルドパラメーターを使ってHostを作る。ビルド時にRuntimeの署名と内部バージョンを確認し、署名後のRuntimeのSHA-256をHostに格納する。
4. `Sign-ReleasePair.ps1 -UnsignedHost <Hostのaligned.apk> -SignedRuntime <手順2のAPK>` でHostに署名し、両APKと `SHA256SUMS` を出力する。手順2と異なるRuntimeを指定した場合は、Hostに格納した値との不一致で停止する。チェックサムはUTF-8。

## WSA検証結果

| 項目 | 結果 |
| --- | --- |
| 旧版との段階更新 | Hostのみv0.2.1へ上書きした状態で、署名済みv0.2.0 Runtimeを互換版として認識。カタログの更新操作からAndroid設定の提供元許可、標準インストーラーを経由してRuntime 0.2.1に上書き。Host UID 10096、Runtime UID 10099を確認。Runtime先行更新と旧Hostの組み合わせはプロトコルと判定コードを確認し、端末試験は未実施。 |
| Runtime未導入からの導入 | WSAのRuntime登録だけをデータ保持指定で解除。Hostが未導入を検出し、カタログで内蔵Inputが使用中であることを表示。検証済みの配布候補をローカル試験データとして渡し、製品版の標準インストーラーからインストール完了と同じRuntime UIDへの復帰を確認。 |
| 互換外・署名 | Runtime無効化を利用不可として実測し、試験後に復元。旧版、対応版、将来版、署名不一致の判定を試験。正式署名済み候補を受理し、同じAPKを1バイト修正するとSHA-256で拒否。 |
| ダウンロード | 未公開のv0.2.1へのHTTPS取得と再試行がHTTP 404になることを確認。失敗・取消後に未検証APKを残さないこと、ストリームの進行、途中取消、切り詰め、許可外のURL拒否を確認。GitHubが名前を正規化した場合に同じタグと埋め込みSHA-256のアセットだけを選ぶことも試験で確認。 |
| 既存機能 | 標準Input、VN・FX・旧WingRDP Input・試験用APKの別UID収容、承認チケットの拒否、入力所有権、Activity再生成、ループバックTLSと証明書、再接続の回帰試験に合格。 |
| Obtainium | 公式インポート形式と二つのパッケージIDを照合。旧名、新名、URLエンコード後、正規化例でAPKのフィルターが交差しないことを検証。Obtainiumアプリからの実更新は未検証。 |
| 公開後に確認が必要な項目 | GitHubの公開配信から標準インストーラーへの成功経路。配布名とGitHub API上の実アセット名、Hostの埋め込みSHA-256を公開時に照合する。 |
| 実RDP | 管理下のローカルループバックだけを使用。実RDPサーバーの認証済みセッションとAndroid実機動作は未検証。 |

GitHubへのPush、タグ作成、Release公開は実施していない。
