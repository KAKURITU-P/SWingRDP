# 汎用Inputカタログと論理画面の改善

## 適用条件

前版はカタログ登録時にAndroidのAPKメタデータと署名を読んでいましたが、実行時は Hostの InstalledInput、APK受け渡しProvider、Runtimeの起動Activityと描画サービスがそれぞれVN／FXを固定していました。旧WingRDP Input v1.2.10のAPKは com.wingrdp.pad で、公開TCPの3390番ポートを使用します。固定リストに含まれないことが、前版で適用ボタンが表示されなかった原因です。［[旧版Inputの通信実装](https://github.com/KAKURITU-P/WingRDP/blob/v1.2.10/input-pad/src/main/java/com/wingrdp/pad/PadClient.kt)］

新しいカタログは署名メタデータのある単体APKを64 MiBまで登録します。Androidバージョン、Activityの有無、Host／Runtime自身の登録、対応Runtimeの有無を確認して不可理由を表示します。ボタンは一覧に残ります。利用者が原本SHA-256ごとに承認した後、RuntimeがAPK本体とパッケージを再照合し、NEXTVMが見つけた起動Activityを使います。候補表示はプロトコル実装の保証ではありません。

- 通常インストール不要の経路は、Runtimeが読める単体APKと起動Activityを前提とします。分割APKのセット、サービス専用、特権連携、固有の端末要件は実行保証の対象外です。
- 同じパッケージの複数の原本をカタログに保持できます。Runtimeは先に導入した同一原本を使い、異なる版を自動更新しません。設定を保護したまま版を交換する機能は残件です。登録削除はカタログ原本と承認の削除で、Runtimeにある設定・データを保持します。
- HostとRuntimeの別UIDと署名保護、原本への個別読取URI、送信元UIDの確認を維持します。同一Runtime内のゲストはUIDと権限を共有します。ホストのRDP資格情報は渡しません。NEXTVMの正式採用は保留です。
- 未改変TCP Inputは利用者が明示的に有効化したIPv4ループバックを使います。認証付き内部経路は未成立です。

## 論理画面とUI

従来の27:31はRDP領域とInput領域の分割に加え、Input領域の内側にも適用されていました。その結果、縦画面のInput領域で左右に余白が発生します。Runtime側のゲストResourcesは端末の寸法を取得しており、表示面との寸法不一致がありました。割当領域をそのままSurface寸法に渡し、Activityの事前リソース設定とSurface接続時にピクセル、dp、方向、密度を渡します。Inputアプリが自身で再測定します。公開Android APIの独立したDisplay IDを発行する方式は今回採用していません。Display／WindowMetricsを直接問い合わせるAPKや初期レイアウトを固定するAPKは別途確認が必要です。

接続中はアプリタイトル、Input名、ボタン行を折りたたみ、RDP領域右上の小型メニューからInput切替と全画面表示を利用できます。分割比率とRDPセッション解像度は独立しています。内蔵InputにはWingRDP由来の TouchPadView を移植し、長押しドラッグ、二本指操作、スクロール帯、感度、ナチュラルスクロールをHostのRDP Dispatcherに接続しました。［[WingRDPのタッチパッド実装](https://github.com/KAKURITU-P/WingRDP/blob/f2656aa0c01b873eceffe755f3270c03134f9019/input-pad/src/main/java/com/wingrdp/pad/TouchPadView.kt)］

## ビルドと確認

Hostは release-tools/Build-Apk.ps1 を使用し、Runtimeは前版の作業コピーへ release-tools/Prepare-GenericRuntime.ps1 を適用してビルドします。配布検証は同じ署名のペアを使用します。旧公式Input原本 SHA-256 は 573b7257ac4ca9372fff60fd01084608ede9cd36f7019fb5d6bf121cebdacefe、別パッケージの試験APKは app/src/test-guest に収録しました。

既存JVM試験3件とCレンダラー試験が通過しました。対象は入力の排他、押下解放、旧イベント破棄、UTF-8・過大フレーム、Surfaceの差し替えと再描画です。開発用RDPサーバーへの接続、公開タグ変更、Push／Release更新は実施していません。

### 実測結果

| 対象 | 結果 |
| --- | --- |
| WSA Android 13 | VN、FX、旧WingRDP Input v1.2.10、試験用 dev.swingrdp.compatfixture の4本をRuntime UID 10099で描画。通常インストールを使わず、カタログ原本から起動。最終Hostで500×690 pxに拡張し、試験用APK自身も500×690 px／160 dpiを報告 |
| 旧公式Input v1.2.10 | 初期ランチャーの描画まで確認。ソース上はここからPadActivityへ遷移する。操作パッドへの遷移・入力送信には別試験が必要 |
| Android 16実機・改善前 | VN／FXの縦画面を撮影。幅1084 pxに対し描画幅は675 px。VNではラベルの見切れを再現 |
| Android 16実機・中間版 | VN／FX、旧WingRDP Inputランチャー、試験用APKを別UID 10287で描画。試験用APKは 864×992 px／420 dpi。VNの左右余白は改善前の各約204 pxから各約110 pxになったが、バックログの文字切れが残った。TLS 1.2、証明書承認、1200×900のRDP要求、認証前ソケット維持も確認 |
| Android 16実機・最終版 | 最終Runtime更新時にPlay Protectの再確認。最終版の縦横比較、文字切れ解消、トラックパッド操作、タッチ座標は未確認 |
| 認証済みRDP | 今回のビルドについては実サーバーの描画、入力、切替前後のセッション維持を未検証 |

WSAの4本の実行は検証コードからカタログの適用処理を呼び出した結果です。利用者によるメニュー操作、配布元の承認、登録削除を含む一連の操作の快適性はこの試験の判定に含みません。

最終HostのWSA TLS試験は結果を取得できなかったため合格には含めません。Android 16のTLS合格は中間版の端末内試験です。接続・証明書処理は前版のネイティブライブラリを使用しています。WSAのキャプチャは起動窓が重なったため、実機の改善後画像の代用には使いません。
