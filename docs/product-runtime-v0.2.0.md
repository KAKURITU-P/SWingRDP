# SWingRDP v0.2.0 製品Runtime

NEXTVMの `f581a6642596db396a6fe606addd735979403b6b` を製品Runtimeの基盤に採用する。NEXTVMは未改変APKの読み込みとActivityの実行を担当し、SWingRDPはInput原本の承認、論理表示領域、HostとRuntimeの通信を担当する。[採用監査の記録](nextvm-adoption-v0.2.0.md)

## 配布構成と使い方

- Host `dev.swingrdp.app` はAndroid 13以降のARM64向け。Runtime `dev.swingrdp.input.runtime` は別UIDのAndroid 13以降向けで、Hostから使用する。両方のversionNameは0.2.0。HostはversionCode 8、Runtimeは3。
- 提供する2本のAPKを `SHA256SUMS` で照合してからAndroidのインストーラーで導入する。更新も両方を上書きし、同じアプリIDと旧SWingRDPからWingRDPへの署名系譜で端末データを維持する。アンインストールすると対象アプリのデータも削除される。
- Runtimeは独立のランチャーアイコンを持たない。Hostで **Inputを切替・管理 → ローカルAPKを追加 → Input領域に適用 → この原本を承認** を選ぶ。従来TCPを使う場合は利用者が明示的に許可する。表示だけの確認も可能。
- 旧検証Runtimeは新Hostに接続できない。製品Runtimeへ更新するまで内蔵Inputを選択できる。通常操作にroot、Shizuku、ADBは不要。

## ビルドと署名

1. NEXTVMを別の作業ディレクトリに取得し、上記コミットをdetached checkoutする。 `git apply` で `release-tools/NEXTVM-runtime-base.patch` を適用し、SWingRDPの `release-tools/Prepare-ProductRuntime.ps1 -RuntimeSource <作業ディレクトリ>` を実行する。参照リポジトリと検証基準を保存する。
2. JDK 17、Android SDK 35、Gradle 8.9の環境でRuntime作業ディレクトリから `gradlew.bat :app:assembleRelease`。HostはREADME記載の方法でビルドし、APKのアライン済み中間出力を使う。
3. `Sign-ReleasePair.ps1` にアライン済みHost、未署名Runtime、既存の署名系譜、両鍵、出力ディレクトリを渡す。ストアパスワードは呼び出しプロセスの `SWINGRDP_PREVIOUS_STOREPASS` と `SWINGRDP_CURRENT_STOREPASS`。鍵の個別パスワードがある場合は `SWINGRDP_PREVIOUS_KEYPASS` と `SWINGRDP_CURRENT_KEYPASS`。署名鍵とパスワードは配布しない。
4. 署名済みAPKのID、バージョン、WingRDPの証明書、非デバッグ設定を確認する。 `SHA256SUMS` で2本とも照合する。二つの署名済みAPKとチェックサムを1セットとする。

## 承認と権限境界

- Hostだけが承認済みSHA-256に一回限りの読取チケットを発行し、Androidの一時URI権限でRuntimeへ渡す。ProviderはRuntimeのUID、URI、30秒の有効期間、承認の有無を確認し、読取時にチケットを消費する。登録削除時は承認も取り消す。Runtimeは受信時と起動前に原本をSHA-256で照合する。
- 製品ReleaseからNEXTVM管理Activity、独立ランチャー、GMSの受信サービスと広範な権限を取り除いた。初期化時に追加するシステムサービスプロキシはWindow、IME、Displayを対象に限定した。NEXTVMのクラスローダー、ActivityThread連携、Binder連携を使用するため、Androidの非SDKインターフェースへの依存は残る。互換性はOSと端末ごとに確認する。 [Androidの非SDK制約](https://developer.android.com/guide/app-compatibility/restrictions-non-sdk-interfaces)
- HostとRuntimeの実UIDを分離し、RDP資格情報をRuntimeへ渡さない。ゲストは同じRuntime UIDのため、別スロットでも相互のデータやRuntimeの権限をOSで隔離できない。カタログ承認はHostが原本を受け渡す条件であり、承認済みAPKが自身のプロセス内で動的コードを読み込むことを制限できない。信頼できる配布元のAPKだけを承認する。
- RuntimeのINTERNET権限は従来TCPに必要。ゲストの通信先をOSレベルで127.0.0.1に制限する機能と、内部Input専用の認証経路は未成立。Hostは従来TCPの受付を初期無効にし、明示的に許可された場合もIPv4ループバックに限定する。受付中の接続元は認証しない。

## 通知

固定NEXTVMのLICENSE、SWingRDPのLICENSE、著作権と改修点、解決した直接・推移依存の96件をRuntimeの `assets/licenses` に同梱する。96件にはAAR／JARを持つ73件とメタデータ23件が含まれる。配布POMのApache 2.0表示を確認し、依存の配布ファイルに入っていたAndroidX CoreとJakarta InjectのLICENSE・NOTICEを同梱した。第三者ソースの個々の行まで出自を追跡する監査は未完了。 [配布する第三者通知](../third-party/nextvm)

## 検証結果

| 項目 | 結果 |
| --- | --- |
| ビルドと署名 | `:app:assembleRelease` とRelease lintが完了。固定した上流とパッチから同じ設定・承認エントリ・ライセンス資産を再現できることも確認。WingRDPの証明書と署名系譜で両APKを署名した。Host 17,917,353バイト、Runtime 13,622,442バイト。 |
| WSA Android 13の更新 | 既存Hostと検証Runtimeからアンインストールなしで上書き成功。Host UID 10096、Runtime UID 10099を引き継いだ。Runtimeの `run-as` は非デバッグとして拒否され、独立ランチャーは解決不能、shell UIDの直接起動は署名権限で拒否された。 |
| 承認とAPK収容 | 未承認、異なるUID、古いチケット、再利用、取消済み承認を試験で拒否。正規のHostからの受け渡しで、未改変VN、FX、旧WingRDP Input、別パッケージの試験APKをRuntime UID 10099で描画した。 |
| 内蔵Input・入力経路 | WSAでAキー、パッドの96dp／240dp境界、左右ボタンを確認。従来TCPの明示許可、入力排他、所有権の移行と無効化を確認。既存JVM試験3件とC試験2件が通過。 |
| 接続 | WSAのループバックTLS 1.2で未信頼証明書と異なる指紋の拒否、利用者承認による再試行と指紋一致、1200×900の接続要求を確認。認証未成立の再試行では指紋を保存しなかった。認証前のソケットはInput切替とActivity再生成を通じて維持され、再接続・切断も確認した。 |
| 未検証 | この製品ペアのAndroid 16実機上書きと操作、認証済み実RDPでの描画と継続、ゲスト間のOSレベルの隔離、端末別のIMEとダイアログ。USB実機はSWingRDPの接続画面が前面だったため更新していない。 |

WSAでTLS擬似サーバーの短い読み取りが止まったため、レコード長でバッファリングし、試験用リスナーの終了とFreeRDPの待機時間を考慮するよう試験を修正して再実行した。証明書やRDPの製品コードはこの修正の対象外。開発用RDPサーバーには接続していない。公開するAPKとSHA-256はリリースページから取得できる。［[v0.2.0 プレリリース](https://github.com/KAKURITU-P/SWingRDP/releases/tag/v0.2.0)］
