# 軽量なAPK実行基盤の追加調査

調査日 2026-12-11。6候補の取得時点の実装、ビルド定義、マニフェスト、ライセンスを確認した。Androidホストでの実行、VN/FXとの疎通、CPU・RAM・ストレージは未測定。

## 結論

全条件を満たす採用候補は現時点で確認できていない。**NEXTVMは再署名不要のAPK読込経路とApache 2.0表示を持つため、追加調査の優先候補**。ただし、現行実装は別タスクに起動し、ゲストは実行基盤と同一UID。起動経路からアプリ偽装・検出回避を除いた構成の成立、下段への表示と操作、RDP資格情報からの隔離の確認が先決となる。正式採用は実証後に判断する。QEMU方式は比較基準として保持する。

## 優先3候補

| 項目 | renjana | NEXTVM | PrismSpace |
| --- | --- | --- | --- |
| 配布APKをそのまま読む経路 | APKパスの解析、ゲストクラスの読込、Activity生成あり。標準のアプリ一覧はインストール済みAPKの `sourceDir` を使用。未インストールAPKのファイル選択から起動までの一連の経路は確認できず | ファイル選択からAPKを取り込み、コピー、解析、Activity起動まで実装あり | `File` / `Uri` インポート、仮想パッケージ登録、Activity起動あり |
| 専用SDK・再ビルド | 上記のクラス読込経路には要求なし | 同左 | 同左 |
| 指定領域に収容 | 通常起動は `NEW_TASK` のStubActivity。ゲストにStubActivityのWindowを共有する。旧WrapperActivityはFrameLayoutを作るが、通常起動では使われず、任意Viewへの収容は未確認 | スタブActivityを別タスクで起動。VirtualWindowManagerの実装は既存Window管理が中心。ホストの子Viewへの収容経路は未確認 | プロキシActivityとタスク管理。仮想Displayのプロキシは既存システムAPI呼び出しを転送する。指定領域への描画・操作接続は未確認 |
| タッチ・ドラッグ・設定 | StubActivityにタッチ、戻る、構成変更の委譲あり。ゲスト別設定保存の実装あり。下段でのドラッグ、ダイアログ、設定保持は未検証 | 通常のActivity生成、Resources、仮想Contextあり。下段のタッチ、ドラッグ、設定は未検証 | 通常のActivityとLifecycleの委譲あり。下段のタッチ、ドラッグ、設定は未検証 |
| 非Root・非Shizuku | 調査した通常経路ではどちらも要求せず。Pineと内部APIに依存 | 調査した通常経路ではどちらも要求せず。内部APIとネイティブ実装に依存 | 調査した通常経路ではどちらも要求せず。内部APIとネイティブ実装に依存 |
| `127.0.0.1:3390` | INTERNET宣言あり。共通ループバックで到達可能と見込む。VN/FX疎通は未検証 | 同左。ネットワーク方針と実際のソケット動作は別に検証 | INTERNET宣言あり。同左。実際のソケット到達性は未検証 |
| OSレベルの資格情報隔離 | `:container`、`:p0` 等はホストUID。保存パスの分離は確認 | `:x`、`:p0` 等はホストUID。仮想プロセス・設定の分離は確認 | `:p0` 等はホストUID。仮想UIDをカーネルのUID分離として扱えない |
| Android / ABI | ビルド設定 min 29、target/compile 34。Pine core AARはarm64-v8aとarmeabi-v7aのみ | min 26、target/compile 35。ネイティブモジュールにABIフィルタなし。x86_64のロードと動作は未検証 | min 23、target 28、compile 35。PcoreのABIはarm64-v8aとarmeabi-v7aのみ。16 KB対応のビルド・診断手順あり |
| 成熟度の根拠 | 0.2.0を示す取得コミット。APK解析と起動判定のユニットテスト、Gradle CIあり | APK取込からスタブ・リソース・Lifecycleまで実装がある。取得版にGradle CIあり。収容の実証は見つからず | 端末上でコアとネイティブ初期化を診断するテストあり。VN/FXの領域収容や独立したセキュリティ境界を検証するテストではない |
| ライセンス判定 | 本体Apache 2.0。Pine core 0.3.0とxposed 0.2.0は両方とも配布POMにAnti 996 License 1.0。Apache 2.0と同等の条件だけで一式を採用できない | 本体Apache 2.0。確認したCMakeはリポジトリ内ソースをビルドし、Androidの `log` と `dl` をリンク。抽出する範囲の出典と依存関係は要精査 | 本体・直接派生元のNewBlackboxはApache 2.0表示。以降の上流と同梱物までのライセンス確認は未完了 |

### 実装と判断の根拠

- **renjana**（`14302a5`）の `AppManager` はインストール済みAPKと任意APKパスのメタデータを扱う。`InstanceLauncher` は `FLAG_ACTIVITY_NEW_TASK` 付きのStubActivityを起動し、通常経路では旧WrapperActivityを使わない。`StubActivity` はゲストActivityに自身のWindowを与え、タッチや構成変更を委譲する。これはゲストのViewを既存の任意領域へ取り付ける仕組みとは別の動作。標準初期化はPineに依存する。偽装・検出回避機能は採用対象外。PineのAARを展開してARMのJNIだけが含まれることを確認した。[AppManager](https://github.com/josskixg/renjana/blob/14302a57cd66114c6979acf7ca56c97f845a6841/app/src/main/java/com/fesu/renjana/core/AppManager.kt#L16)・[InstanceLauncher](https://github.com/josskixg/renjana/blob/14302a57cd66114c6979acf7ca56c97f845a6841/app/src/main/java/com/fesu/renjana/core/InstanceLauncher.kt#L192)・[StubActivity](https://github.com/josskixg/renjana/blob/14302a57cd66114c6979acf7ca56c97f845a6841/app/src/main/java/com/fesu/renjana/core/StubActivity.kt#L561)・[依存定義](https://github.com/josskixg/renjana/blob/14302a57cd66114c6979acf7ca56c97f845a6841/app/build.gradle#L105)・[Pine core POM](https://repo.maven.apache.org/maven2/top/canyie/pine/core/0.3.0/core-0.3.0.pom)・[Pine xposed POM](https://repo.maven.apache.org/maven2/top/canyie/pine/xposed/0.2.0/xposed-0.2.0.pom)
- **NEXTVM**（`f581a66`）の `AppManagerViewModel` はURIを読み込み、`VirtualEngine` がAPKをファイルコピーしてゲストを登録する。起動先はAndroidに登録したスタブで、`ActivityThreadHook` がゲストクラスとコンテキストを接続する。`VirtualWindowManager` はダイアログ等の種別・表示状態・既存WindowManagerへのView追加を扱う。実ファイルの利用箇所を追うと、ランタイムのウィンドウ管理は初期化を確認できる一方、指定領域への描画を行う呼び出しは確認できなかった。既定の `VirtualEngine.initialize` は検出回避モジュールも初期化する。候補のまま進めるには、必要なロード・描画・Lifecycle処理だけで独立動作することを先に確かめる。[VirtualEngine](https://github.com/TanvirHossain2/NEXTVM/blob/f581a6642596db396a6fe606addd735979403b6b/core/virtualization/src/main/java/com/nextvm/core/virtualization/engine/VirtualEngine.kt#L327)・[ActivityThreadHook](https://github.com/TanvirHossain2/NEXTVM/blob/f581a6642596db396a6fe606addd735979403b6b/core/virtualization/src/main/java/com/nextvm/core/virtualization/engine/ActivityThreadHook.kt#L341)・[VirtualWindowManager](https://github.com/TanvirHossain2/NEXTVM/blob/f581a6642596db396a6fe606addd735979403b6b/core/virtualization/src/main/java/com/nextvm/core/virtualization/ui/VirtualWindowManager.kt#L179)・[CMake](https://github.com/TanvirHossain2/NEXTVM/blob/f581a6642596db396a6fe606addd735979403b6b/core/hook/src/main/cpp/CMakeLists.txt)
- **PrismSpace**（`990a414`）の `PrismSpaceCore` はファイル・URIを受け取り、`ActivityStack` がProxyActivityを選択する。仮想Displayのラッパーを読んだ範囲では描画先をSWingRDPの領域へ収容する処理は確認できず、通常の表示経路は独立したタスク・ウィンドウ。派生元NewBlackbox（`89b5983`）と比較し、ActivityStackのクラス構造と実装の継承、および同梱Dobby静的アーカイブの両ARM ABIのSHA-256一致を確認した。Dobby上流はApache 2.0、xDL上流はMIT。確認した一致はNewBlackboxとの一致であり、各アーカイブの公式ビルド版を特定する証拠ではない。上流BlackBox・VirtualApp由来範囲、同梱AAR・JARの出典と通知を追跡できるまで再配布候補にしない。偽装・検出回避機能は採用対象外。[PrismSpaceCore](https://github.com/mhmdwaelanwr/PrismSpace/blob/990a414f4e0eea68ef50230cb09c3b02ec6d700b/Pcore/src/main/java/com/prismspace/container/PrismSpaceCore.java#L918)・[ActivityStack](https://github.com/mhmdwaelanwr/PrismSpace/blob/990a414f4e0eea68ef50230cb09c3b02ec6d700b/Pcore/src/main/java/com/prismspace/container/core/system/am/ActivityStack.java#L280)・[端末検証手順](https://github.com/mhmdwaelanwr/PrismSpace/blob/990a414f4e0eea68ef50230cb09c3b02ec6d700b/docs/DEVICE_VALIDATION.md)・[NewBlackbox](https://github.com/ALEX5402/NewBlackbox/tree/89b59836c66f173756a4ae258cf379a957649820)・[Dobbyライセンス](https://github.com/jmpews/Dobby/blob/master/LICENSE)・[xDLライセンス](https://github.com/hexhacking/xDL/blob/master/LICENSE)

Androidのカーネルがアプリの権限分離に使うのは実UID。各エンジンをSWingRDPと同一アプリに組み込む構成では、プロセス名、仮想UID、設定保存先を変えてもRDP資格情報からの隔離は成立しない。別アプリUIDに実行基盤を置く場合も、資格情報の非共有とIPCの公開範囲、別UID側の画面を指定領域へ届けて操作できるかを別に確かめる。IPv4ループバックでの待受はこの隔離の代わりにならない。[AOSPのアプリサンドボックス](https://source.android.com/docs/security/app-sandbox)

## 参考3候補

| 候補 | APKの読込・起動とビルド依存 | 指定領域と隔離 | 対応範囲・成熟度・ライセンス |
| --- | --- | --- | --- |
| Shadow（`b2a7a74`） | ビルド時に `Activity` を `ShadowActivity` に変換し、専用PluginManifestを生成してローダーが読む。通常の配布APKにはこの前処理がない | 専用プラグインのActivityをホストのコンテナActivityで動かす方式。今回の未改変APKと指定領域の組み合わせは未確認。サンプルの `:plugin` は別UIDではない | ローダーと機能テストのある参考実装。現行HEADにタスク関連更新あり。非Root・非Shizukuの設計。BSD-3-Clauseのライセンス・通知を保持すればApache 2.0主体の構成と併用可能。[ビルド時の変換](https://github.com/Tencent/Shadow/blob/b2a7a7487d8dddd26e2e22e990965ea3805080cf/projects/sdk/core/transform/src/main/kotlin/com/tencent/shadow/core/transform/specific/ActivityTransform.kt#L24)・[ローダー](https://github.com/Tencent/Shadow/blob/b2a7a7487d8dddd26e2e22e990965ea3805080cf/projects/sdk/core/loader/src/main/kotlin/com/tencent/shadow/core/loader/blocs/LoadPluginBloc.kt#L60)・[ライセンス](https://github.com/Tencent/Shadow/blob/b2a7a7487d8dddd26e2e22e990965ea3805080cf/LICENSE.txt) |
| VirtualAPK（`b1a778a`） | ランタイムに `loadPlugin(File)`、APK解析とActivity生成がある。一律に専用SDK必須とは断定できない。ただしサンプルは専用Gradleプラグインを使い、既定のリソース結合はホスト・ゲストのリソースID衝突を検証する必要がある | 起動はAndroidのスタブActivity経由。下段のタッチ・ドラッグ・設定、資格情報からのUID隔離は未確認 | Apache 2.0。min 15、target 25、compile 27。取得HEADの最終更新は2018年、GitHubはアーカイブ済み。現行Androidでの互換性は未確認。[LoadedPlugin](https://github.com/didi/VirtualAPK/blob/b1a778a06688f89f574ec8608f0764eadb9009b7/CoreLibrary/src/main/java/com/didi/virtualapk/internal/LoadedPlugin.java#L84)・[Activity生成](https://github.com/didi/VirtualAPK/blob/b1a778a06688f89f574ec8608f0764eadb9009b7/CoreLibrary/src/main/java/com/didi/virtualapk/internal/VAInstrumentation.java#L101)・[プラグインビルド](https://github.com/didi/VirtualAPK/blob/b1a778a06688f89f574ec8608f0764eadb9009b7/PluginDemo/app/build.gradle#L60) |
| RePlugin（`36db020`） | APKのメタデータ読込には既定値があり、登録と起動は別。通常の `LOAD_APP` はRePlugin用Entryを要求し、解決できなければ失敗する。サンプルのプラグインはプラグイン用ライブラリを組み込む | 別のコンテナActivityへルーティングする設計。今回のAPK収容・操作・別UID隔離の根拠なし | Apache 2.0。host lib min 9、target/compile 34。取得HEADにtarget 34対応あり。非Root・非Shizukuのプラグイン設計。[起動のEntry判定](https://github.com/Qihoo360/RePlugin/blob/36db020bf1908236c00306540c2021a648d04a06/replugin-host-library/replugin-host-lib/src/main/java/com/qihoo360/loader2/Plugin.java#L830)・[サンプル依存](https://github.com/Qihoo360/RePlugin/blob/36db020bf1908236c00306540c2021a648d04a06/replugin-sample/plugin/plugin-demo1/app/build.gradle#L67) |

3候補とも通常のプラグイン経路でRoot・Shizukuを要求する構成は見当たらない。ゲストがホスト権限で実行される経路では、ホストのINTERNET権限によって同じループバックに到達できる可能性がある。未改変VN/FXを起動して `127.0.0.1:3390` に接続した実績は確認できていない。min/target/compileはビルド設定であり、Android各版での動作結果ではない。[非SDKインターフェースの制約](https://developer.android.com/guide/app-compatibility/restrictions-non-sdk-interfaces)・[Apache Software Foundationのライセンス分類](https://apache.org/legal/resolved.html)

## CPU・RAM・ストレージ比較

- 6候補はAndroidゲストOSを起動しない方式。実行コストの主因は、ホスト・ゲスト用プロセス、APKのコピー、DEX最適化、リソース・JNIライブラリ、描画処理。各候補のCPU使用率、PSS、ディスク増分は実測していない。renjana・NEXTVM・PrismSpace間の軽さの順位は付けられない。
- QEMUはゲストOS、ディスクイメージ、仮想CPU、フレーム転送を追加する。構造上のコストは増えるが、実際の差は端末・ゲスト・表示設定次第。ゲスト内で標準AndroidのAPK実行を利用し、既存のゲスト描画と仮想ポインター実装を比較できる。ゲストのループバックは独立するため、将来のTCP検証には中継が必要。QubeVMはGPL-3.0、LimboとVectrasの調査対象はGPL-2.0表示。Apache 2.0を維持する製品コードへの直接取り込みは前提にしない。[QubeVM](https://github.com/rhn-1k/QubeVM/tree/6c53b7209679dfac363e70c2cf90e3e1d47af5e6)・[ApacheとGPL](https://www.apache.org/licenses/GPL-compatibility.html)
- 同一端末、同一公式VN APK、同一表示サイズ・DPI、同じ操作手順で比較する。冷間起動から最初の操作可能フレームまで、アイドルと連続ドラッグ時のCPU、全関連プロセスの合計PSSとピーク、導入後ストレージ増分、入力から表示までの遅延を測る。未導入の状態との差を記録し、QEMUはゲストイメージと書き込み差分も計上する。

## 次の実証条件

1. NEXTVMについて、偽装・検出回避を含まない通常のAPK読込、Activity生成、Resources、Lifecycleで公式VNを動かせるかを最初に確認する。条件を満たした構成だけを収容の実証に進める。
2. ダミーDisplayを上に出したまま、下段27:31で表示されることと、そこでタップ、長押し、ドラッグ、設定のダイアログと戻る操作、回転後の再表示、再起動後の設定保持を確認する。通常の分割画面や別タスクでの表示は合格条件に含めない。VNの設定は実際にダイアログとSharedPreferencesを使う。[VN MainActivity](https://github.com/KAKURITU-P/WingRDPad-VN/blob/968e1d93f86d9c2d5ed87f0c5b4ce89f8610caf6/src/main/java/com/kakuritu/wingrdpad/vn/MainActivity.kt#L842)
3. Androidが報告する実UIDと、検証用のダミー資格情報へのアクセス拒否で境界を確認する。その後に `127.0.0.1:3390` の疎通を確認する。実証後にFXへ広げる。
4. WSAでテストを再開できればWSA上で基準動作を確認する。今回の再確認でもWSA設定プロセスは存在したが、ADBの端末一覧は空だった。ARM専用のrenjanaとPrismSpaceをx64版WSAで試す場合は、WSA側のAPI・対応ABIとARM変換の有無を先に特定する。端末検証の結果にはAPI・ABI・ページサイズを添える。

参照ソースはローカルの `.git/reference-sources/` へ取得。調査では候補コードの採用・変更、候補APKの実行、公式VN/FXの変更を行っていない。

## WSAでの実測

[NEXTVM最小PoCの検証記録](nextvm-poc-wsa.md)に、公式VNの起動、指定領域への描画、入力、TCP、UIDと資源使用量の結果を記録した。
