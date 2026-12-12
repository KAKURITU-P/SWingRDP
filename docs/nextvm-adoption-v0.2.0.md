# v0.2.0 NEXTVM採用監査

NEXTVMを製品のInput実行基盤とする方針で調査した。今回の検証Runtimeには配布を妨げる問題があり、製品用APKの組み立てと公開を保留した。正式採用の方針と、特定のビルドを一般配布できるかどうかは別に判定する。

## 現在の構成

- 検証RuntimeはNEXTVMのコミット `f581a6642596db396a6fe606addd735979403b6b` を起点としたフォーク。Phase 2〜4、前面化検証の差分を積み、その上に `Prepare-InputRuntime.ps1` と `Prepare-GenericRuntime.ps1` を適用している。[固定したNEXTVMソース](https://github.com/TanvirHossain2/NEXTVM/tree/f581a6642596db396a6fe606addd735979403b6b)
- NEXTVMが未改変APKの取込、クラス読み込み、スタブActivity、ゲストのResourcesとライフサイクルを担当する。SWingRDPの差分はカタログからの一時的な読取URI、SHA-256再照合、論理画面の寸法・DPI設定、`SurfaceControlViewHost` の描画面送受信を担当する。RuntimeはRDPエンジンを起動せず、Hostとの通信にRDP資格情報は含めない。
- Host `dev.swingrdp.app` とRuntime `dev.swingrdp.input.runtime` は別アプリ。WSAでHost UID 10096、Runtime UID 10099。RuntimeのUIDからHostの非公開ディレクトリに対する通過チェックは失敗した。元のAPK、ゲストのデータ、資格情報ファイルには書き込んでいない。WingRDPの署名系譜はAPKの更新と相互のBinder権限に使う。
- 監査対象のRuntimeはv0.1.3-preview、versionCode 2。SHA-256は `27a22a24d7bc5766e93fa36b44b62656223b893e38399fe1329033443a9a1c47`。開発環境のWingRDP署名済み検証APKであり、配布用Runtimeの署名済み成果物はない。

## 配布阻害要因

| 項目 | 確認結果 | 配布時に必要な対応 |
| --- | --- | --- |
| ビルドと入口 | APKのManifestに `debuggable=true`。WSAでRuntimeの `run-as` が通った。NEXTVMの `MainActivity` は実APKでエクスポートされ、ランチャーとして解決された。上流側のアプリ管理とAPK取込もパッケージに残り、Hostで承認した原本だけを扱う構成に閉じていない。 | 非デバッグの製品ビルドへ収容用コンポーネントを移し、上流の管理画面と不要な公開コンポーネントを製品から除外する。成果APKのマージ済みManifestを照合する。 |
| OS権限とゲスト間の境界 | ゲストを `:p0` などのRuntimeプロセス内で読み込む。スロットを分けてもOS上のUIDは同じ。Runtimeのデータと権限へのアクセスをゲスト単位のOS境界で制限できない。RuntimeのINTERNET権限は付与済み。他の通信先をOS権限でループバックだけに限定する仕組みは確認できなかった。 | RuntimeのOS権限と公開面を必要最小限にする。ゲスト間・ホスト資格情報・Runtime権限について管理下の試験用APKで確認する。同じUIDを使う限り、隔離の保証範囲を明示する。 |
| WingRDP鍵の共有 | WingRDPに `com.wingrdp.main.permission.PAD_INPUT` の署名保護サービスがある。監査したRuntimeはこの権限を要求していないため、アクセスできると判断したわけではない。署名が一致することだけを信用するコンポーネントや、Runtimeへ誤って追加した署名権限は影響範囲に含まれる。 | 両アプリのマージ済みManifestで署名権限を確認し、Hostとの通信は署名と個別UIDを照合する。ゲストが同じRuntime UIDで実行されることを前提に保護する。 |
| 不要な機能と非SDK API | 検出回避エンジンの既定初期化を検証用の差分で外した。一方、確認したRuntimeには上流の端末情報変更、GMS連携、各種サービスのプロキシが残る。起動時に広範なプロキシを初期化し、APK起動には非SDKのActivityThread APIを使用する。 | Inputに不要な機能を依存とパッケージから除外し、非SDK依存を個別に記録する。OS更新後も起動・描画を確認する。 [Androidの非SDK制約](https://developer.android.com/guide/app-compatibility/restrictions-non-sdk-interfaces) |
| ライセンス | 固定NEXTVMソースのルートLICENSEはApache 2.0。使用されるHiddenApiBypass 6.1も、公開POMのライセンス欄はApache 2.0。NEXTVMのネイティブ部はリポジトリのC++からビルドし、Androidの `log` と `dl` をリンクする。監査したAPKに汎用の `META-INF/NOTICE.md` はあったが、NEXTVMのライセンスと変更・著作権表示の配布用セット、全推移依存のライセンスとコードの出自の照合は完了していない。確認した範囲にApache 2.0と両立不能なライセンスは見つかっていない。 | 固定ソースと解決済み依存の一覧を残し、配布APKに各通知を同梱する。第三者コードの由来と配布条件を照合する。 [NEXTVMのLICENSE](https://github.com/TanvirHossain2/NEXTVM/blob/f581a6642596db396a6fe606addd735979403b6b/LICENSE) · [HiddenApiBypass 6.1のPOM](https://repo.maven.apache.org/maven2/org/lsposed/hiddenapibypass/hiddenapibypass/6.1/hiddenapibypass-6.1.pom) |

## 配布可能になった時点の導入と更新

1. 同じリリースにHostとRuntimeのAPK、両ファイルのSHA-256、出典・通知を収める。既存HostはversionCode 7、既存RuntimeはversionCode 2より大きい番号を使い、それぞれ既存アプリIDを維持する。既存Host用APKはversionCode 7のv0.2.0をビルド済み。
2. 両APKをWingRDP鍵と既存のSWingRDPからの署名系譜で署名する。ハッシュ、アプリID、バージョン、署名、非デバッグ設定を署名後のAPKから照合する。
3. 新規導入ではハッシュ照合後にAndroidのパッケージインストーラーで両APKを入れ、HostのInputカタログからローカルAPKを追加して適用する。アップデートはHostとRuntimeを上書きする。旧署名・現在の署名・新規導入の各パターンを確認し、更新による設定データの消失がないことを試験する。
4. 既存通信を使うInputにはHostでTCP互換受付の明示的な有効化が必要。認証付き内部専用経路は未成立。初期無効とIPv4ループバック限定を維持する。
5. ダイアログ、IME、複数ゲストの切替、端末ごとの互換性、実RDP中のInput切替と描画復帰をそれぞれ判定する。旧版の動作実績は新しい配布用ビルドの実績と区別する。

## v0.2.0 Hostの回帰試験

- 署名済みHostをWSAへ上書きし、アプリIDとversionCode 7、振動権限の付与を確認した。標準InputのAキーと左右クリック帯の試験は通過した。
- 既存の署名済み検証Runtimeで、VN、FX、旧WingRDP Input、別パッケージの試験用Inputを再度収容できた。Runtime側の描画UIDは4本とも10099だった。製品用Runtimeビルドでの検証には含めない。
- 統合回帰のループバックTLSを含む試験は完了結果を得られなかったため、今回の合格には含めない。開発用RDPサーバーへの接続は実施していない。
