# Phase 0　未改変Input APKの収容方式

調査日 2026-12-11

## 判定

標準Activity Embeddingは、確認したVN・FX公式APKでは採用できない。ソースで確認した方式のうち、**完全なAndroidゲストの画面をホストのViewに描画するQEMU方式**を次の収容実験の第一候補とする。QubeVMでフレーム描画とポインター入力の実装を確認した。SWingRDPへの組み込み、AndroidゲストでのVN動作、実行コストは未検証であり、採用は未決定。

## 確認済みの対象

- [WingRDP main](https://github.com/KAKURITU-P/WingRDP/tree/f2656aa0c01b873eceffe755f3270c03134f9019) のInput ProtocolはIPv4ループバック上の改行区切りJSON。現行純正Inputは署名保護Binder、[v1.2.10のPadClient](https://github.com/KAKURITU-P/WingRDP/blob/v1.2.10/input-pad/src/main/java/com/wingrdp/pad/PadClient.kt) はTCP。現行の同梱FreeRDPライブラリは `arm64-v8a`。
- [VNのマニフェスト](https://github.com/KAKURITU-P/WingRDPad-VN/blob/968e1d93f86d9c2d5ed87f0c5b4ce89f8610caf6/src/main/AndroidManifest.xml)・[FXのマニフェスト](https://github.com/KAKURITU-P/WingRDPad-FX/blob/4bc5e1a3995fdd71cb464af57825a8e0a2b3323b/app/src/main/AndroidManifest.xml) と、双方の公式V1.0.1 APKのマニフェストを確認。ランチャーActivityはexported。アプリ間Embedding許可の宣言はなく、APKのminSdkは28、targetSdkは34。両者は `127.0.0.1:3390` に接続する。
- [WingRDPass](https://github.com/KAKURITU-P/WingRDPass/tree/7e79bed34426ce254ebd4dbed8fa74ee90374594) はRFCOMMとTCPの中継。APK実行・描画の機構は持たない。

| 公式APK | パッケージ | SHA-256 |
| --- | --- | --- |
| [VN V1.0.1](https://github.com/KAKURITU-P/WingRDPad-VN/releases/tag/V1.0.1) | `com.kakuritu.wingrdpad.vn` | `02a0a78f30f2b2ebed90913ec85fa8f5e31ef49d029d741d9ae3eFD942fe7c2b` |
| [FX V1.0.1](https://github.com/KAKURITU-P/WingRDPad-FX/releases/tag/V1.0.1) | `com.kakuritu.wingrdpad.vol2` | `2f8c8652dc7d19026102afa3d0b20b3e377762559cc3afe3a220a320c9a3b7a8` |

取得したファイルは `.git/validation-assets/` に保管。Android SDK Build Tools 34.0.0のapksignerで両方のv2署名を検証した。両者の署名証明書SHA-256は `7fbd1083ef5ad508424999a40fc9991db2a4a995943f552e7db7629e86a7cc1d`。

## 方式比較

| 方式 | 確認できた点 | SWingRDPでの評価 |
| --- | --- | --- |
| 標準Activity Embedding・Virtual Display | アプリ間Embeddingには対象側の許可宣言が必要。通常アプリが所有する仮想ディスプレイへの別UID Activity起動にも制限がある。 | 確認したVN・FXでは標準Embeddingは使えない。Surfaceを作るだけでは起動と操作の権限は得られない。[Android Developers](https://developer.android.com/develop/ui/views/layout/activity-embedding)・[AOSPの起動ポリシー](https://source.android.com/docs/core/display/multi_display/activity-launch) |
| DexClassLoader | クラスのロードは可能。APKのActivity、Lifecycle、Resources、設定保存の再現には別の機構が必要。通常の動的ロードはホストの権限で動く。 | 単体採用は見送る。[Androidのセキュリティ資料](https://developer.android.com/privacy-and-security/security-tips#DynamicCode) |
| VirtualApp・VirtualXposed・VirtuAndroid | 未インストールAPKの仮想実行を扱う系統。VirtualAppの商用版の互換情報と公開コードは区別が必要。派生版はGPL-3.0表記に加え上流の商用制限を記載。 | 起動の報告はある。ホストViewへの収容用APIとOSレベルのUID隔離は資料から確認できず、ライセンス適合も要確認。[VirtualApp](https://github.com/asLody/VirtualApp)・[VirtualXposed](https://github.com/android-hacker/VirtualXposed)・[VirtuAndroid](https://github.com/virtuandroid/VirtuAndroid) |
| BlackBox・DroidPlugin | BlackBox本家の現行HEADには実装が残っていない。歴史的なBlackBoxコードにはAPK起動APIがある。DroidPluginは未改変APK起動を目的とした旧フレームワーク。 | 現行Androidでの継続互換、描画・操作収容、隔離の実証が必要。現時点で取り込み先は選定しない。[BlackBox本家](https://github.com/FBlackBox/BlackBox)・[BlackBox派生ソース](https://github.com/ISEKHON/BlackBox/blob/master/BCore/src/main/java/top/niunaijun/blackbox/BlackBoxCore.java)・[DroidPlugin](https://github.com/DroidPluginTeam/DroidPlugin) |
| Androidコンテナ（VineOS） | GPL-3.0。公開資料ではホスト上の名前空間型コンテナを使い、非Root経路、描画・タッチ、ゲストROMの整備を開発項目としている。 | 現時点で非Rootの配布可能なランタイムとしては未確認。[VineOS](https://github.com/Hexadecinull/VineOS)・[非Rootの調査記録](https://github.com/Hexadecinull/VineOS/blob/main/docs/NOROOT_RESEARCH.md) |
| Androidゲスト＋QEMU（QubeVM、Vectras、Limbo） | QubeVMはGPL-3.0、ソフトウェアエミュレーションのTCGとARM64・x86_64ホストを明記。ソースのQubeQGESurfaceはゲストフレームをViewに描画し、タッチを仮想ポインターへ転送する。現行コードでは専用Activityと結合。Vectras GitHub Community版はGPL-2.0、VNC Canvas実装を確認。LimboはGPL-2.0、SDL Surfaceの参考実装。 | 環境への通常APKインストールをゲスト内に限定できる設計候補。既存Viewをそのまま流用できるSDKは確認できず。ゲストの起動時間・メモリ・遅延、描画と入力、別UID化したVMプロセス、ゲストイメージ配布条件を検証する。配布用コードの直接流用はライセンスの確認後に判断する。[QubeQGESurface](https://github.com/rhn-1k/QubeVM/blob/6c53b7209679dfac363e70c2cf90e3e1d47af5e6/qube-android-lib/src/main/java/com/max2idea/android/qube/main/QubeQGESurface.java)・[Vectras Community](https://github.com/xoureldeen/Vectras-VM-Android/tree/7800ee20c630b147d1da2d86b95ba9f42edcf2e2)・[Limbo](https://github.com/limboemu/limbo) |
| AVF / Microdroid | AVFは端末の実装に依存する。MicrodroidにActivityが必要とするAndroid Java APIとUIは含まれない。 | Microdroid単体では対象APKを表示できない。[AOSP Microdroid](https://source.android.com/docs/core/virtualization/microdroid) |

## 次の収容実験

1. API 28以上の検証用Androidゲストをソフトウェアエミュレーションで起動する。ホストのRoot、Shizuku、KVMへのアクセスを前提にしない。最初はQubeVMでゲスト起動とVNの起動を確認する。ここまでの結果は収容の前提確認とする。
2. ダミーDisplayの下に27:31の描画面を置いた最小ホストを使う。ゲストのフレームバッファをその描画面に収め、ホスト側のタッチ座標をゲストの表示座標に変換して仮想ポインターへ渡す。VM側の描画Viewの分離と、ローカルVNCによるフレーム・ポインター接続を比較する。既存のQubeVM画面を別Activityで開いただけの状態は合格に含めない。
3. 識別用の上段を表示し続けながら、下段で公式VNを操作する。ボタン、長押し、ドラッグ、設定画面、戻る操作、再起動後の設定保持を確認し、上下の境界を含むスクリーンショット、操作ログ、APKハッシュ、ゲストとホストのAPI・ABIを記録する。VNで成立してからFXを試す。
4. TCP/JSONは収容確認後に接続する。ゲストの `127.0.0.1:3390` はゲスト自身を指すため、ゲスト内のループバック中継からホストの既存互換サーバーへの経路が別途必要。中継はAPKから独立させ、一般ネットワークへの待受を避ける。PoCは信頼済みAPKと検証用データで実施し、製品化時はVM側のOS UIDや公開するIPC、共有領域を検証する。[QEMUのユーザーモードネットワーク](https://www.qemu.org/docs/master/system/devices/net.html)

## 検証環境の状態

- WindowsでTemurin JDK 17.0.21.1、Gradle 8.7、Android SDK 34、Build Tools 34.0.0、ADB 36.0.0を確認。SDKは `H:/AIcoder/LGWingRDP/android-sdk`。
- WSA 2407.40000.4.0 x64のインストールと設定アプリを確認。ADBには利用可能な `device` が現れず、WSAに接続できる状態は未確認。一時的に `emulator-5554 offline` が出たため、このシリアルはWSAと特定できていない。WSA内のAndroid API・ABIの取得、APKインストール、収容・操作の実測は未実施。
- 調査用ソースは `.git/reference-sources/` に取得。SWingRDPは未コミットで、GitHubへのPushは未実施。

## 追加調査

[軽量なAPK実行基盤の追加調査](apk-runtime-candidates.md)に、6候補の実装と依存・派生元ライセンスの比較を追記した。QEMU方式は比較対象として扱う。
