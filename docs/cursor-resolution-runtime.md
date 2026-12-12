# カーソル・デスクトップ解像度・Input領域の再統合

利用者が v0.1.1-preview で実機からRDP接続に成功したと報告しました。今回のHostは接続・証明書コードの動作を維持し、公開済みタグとGitHubの添付APKを変更せずに検証します。

## カーソルと解像度

- FreeRDPの既存ポインターコールバックはRGBA、ホットスポット、位置、既定表示と非表示を受け取っていました。旧HostのJavaコールバックが空だったため、描画まで届いていませんでした。WingRDPのカーソル画素変換と既定矢印を移植し、接続中の状態をセッションに保持します。
- 描画Surfaceとカーソルを同じ縦横比の内接矩形に配置し、その矩形から交渉済みデスクトップ座標へタッチを逆変換します。サーバーによる解像度変更で描画先と入力座標の寸法を更新します。
- 接続先の編集で、WingRDP同等の自動・1920×1080・1600×900・1280×720・任意ピクセルに加え、16:9・16:10・4:3・21:9・任意の比率を表示します。比率を選ぶと有効なRDP接続サイズを計算し、FreeRDPに渡します。画面分割は別設定です。
- [WingRDP固定参照版](https://github.com/KAKURITU-P/WingRDP/tree/f2656aa0c01b873eceffe755f3270c03134f9019/main-client/src/main/java/com/wingrdp/main)

## Input領域

Phase 4のSurfacePackage方式をHostの利用者向け画面へ移し、Inputカタログの「Input領域に適用」で原本VN／FXを選択します。「Inputを切替」から内蔵Inputに復帰できます。Inputの切替はRDPコントローラーを再起動しません。

検証用Runtimeは別アプリ・別UIDです。同じ署名のHostとRuntime間でのみ描画面を交換します。原本APKは一時的な読取URIから受け取り、RuntimeでもSHA-256を確認します。RDP資格情報はHost内に留まります。ゲスト間は同じRuntime UIDを共有します。NEXTVMの正式採用は保留です。

未改変VN／FXが送るデータには従来の127.0.0.1:3390を使います。有効化は明示操作で、初期状態では無効です。認証付きの内部Input専用経路と、全てのダイアログ・IMEは未成立です。

### Runtimeビルド

1. Phase 1〜4と前面化検証で保存した NEXTVM ソース（.git/foreground/nextvm、上流 f581a6642596db396a6fe606addd735979403b6b）の作業コピーを用意します。参照元や固定した検証ディレクトリは編集しません。
2. そのコピーを release-tools/Prepare-InputRuntime.ps1 の RuntimeSource として指定し、固定済みGradleキャッシュとSDKを使って :app:assembleDebug を実行します。
3. Hostと同一の署名で検証Runtimeを署名します。Gradle既定のデバッグ署名のAPKとは接続できません。新しいホスト側付属Runtimeは検証用です。

結果は実機での接続成功報告と、ローカル試験を区別します。開発用RDPサーバーへの接続、Push、Release更新は実施していません。

## 測定結果

- WSA Android 13でHost UID 10096、Runtime UID 10099を確認しました。未改変VN→FX→VNで各 486×558（27:31）のSurfacePackageを受け取り、Runtimeの描画ログを確認しました。WSAの全画面キャプチャではRuntimeの起動窓がHostに重なる事例があり、合成とタッチの成功判定には使用していません。
- WSAの疑似カーソル通知でRGBA、ホットスポット、非表示・既定矢印、デスクトップ寸法変更を確認しました。デスクトップ寸法計算と表示の端からリモート座標への変換も試験しました。
- 既存JVM試験3件とCレンダラー試験1件が通過しました。WSAのTLS 1.2、証明書拒否と承認、入力排他、Activity再生成前後の接続交渉ソケット維持は回帰試験で確認しました。
- USB接続されたAndroid 16・ARM64（4 KiBページ）に署名済みHostとRuntimeをインストールし、実機のUIDはHost 10032、Runtime 10287と確認しました。実機での操作とRDP接続は利用者による試験です。
