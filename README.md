# SWingRDP

SWingRDPは、WingRDPのInput資産を活用するAndroid向けRDPクライアントです。LG WINGの物理構造に依存せず、FreeRDPで接続し、単一APK内のW2IN Inputでキー・マウス操作を受け取ります。UIはWingRDP本家のデザイン・操作体系を移植しています。[公開Input Protocol](https://github.com/KAKURITU-P/WingRDP/blob/f2656aa0c01b873eceffe755f3270c03134f9019/docs/INPUT_PROTOCOL.md)

## v1.0.0 正式版

W2INを標準Inputとする単一APK構成です。Android 13以降のARM64端末で動作します。

最新版: [v1.0.0](https://github.com/KAKURITU-P/SWingRDP/releases/tag/v1.0.0)

- **単一APK**: HostとW2IN Runtimeを同じAPKに統合しました。旧Input Runtime APKは廃止され、配布物に含まれません。
- **製品UI**: WingRDP本家の配色・余白・箱型フォーム・アンカー付きドロップダウンを移植し、接続画面・詳細設定・Input管理を同じデザインで統一しました。 [UI移植の記録](docs/wingrdp-ui-port.md)
- **W2IN Input**: `.w2in` パッケージを導入し、接続前と接続中の両方から選択できます。追加・権限承認・更新・ロールバック・削除は **Input管理** から行います。
- **Inputメニュー**: 接続中はAndroid BackでInputメニューを開きます。Input一覧が主役で、表示切替は下部、再接続・切断・接続画面・設定は **その他** にまとめています。
- **Legacy TCP**: 既定は無効です。利用者が有効化したときだけIPv4ループバック `127.0.0.1:3390` で待ち受け、接続元は認証されません。
- **論理二画面**: DisplayとInputを端末内で分割表示し、ヒンジがある端末では境界を避けて配置します。分割比率と配置は詳細設定で変更できます。

### 導入と更新

1. `SWingRDP.apk` をARM64のAndroid 13以降端末へインストールします。
2. 接続画面でプリセット、ホスト、ユーザー名、パスワード、リモート解像度、Inputを設定して接続します。
3. W2IN Inputは **Input管理** から `.w2in` を追加し、権限を承認してから選択します。
4. 既存版からの更新: 署名系統は同一です。v0.3以前の旧Input Runtime APKは不要になりました。旧Runtimeのゲストデータは自動削除しませんが、v1.0.0では使用しません。
5. 接続プリセットと保存設定はアプリデータとして引き継がれます。W2INパッケージの信頼主体が変わった場合は、取り込み時に保存データ移行の確認が表示されます。

表示言語、テーマ、Input配置、分割比率、接続品質（画質）、Legacy TCP、W2IN Input管理、アプリ情報・ライセンスは **詳細設定** にまとまっています。

- W2IN: [KAKURITU-P/W2In](https://github.com/KAKURITU-P/W2In)
- 公式W2INパッド: [KAKURITU-P/W2In-Pads](https://github.com/KAKURITU-P/W2In-Pads)
- 既知の制約: [既知の制限](docs/known-limitations.md)

以下の旧バージョン各節は、当時の実装・配布の記録です。現行仕様ではありません。

## v0.3.1 方針転換前の開発記録

- 接続画面でプリセット、リモート解像度とInputを選びます。原本の追加・承認は **詳細設定 → Input APK管理**、Runtimeの導入・更新は **詳細設定 → Runtime管理** から行います。
- 接続中の **⋮ → Inputを切り替え** はInput領域に表示されます。開閉や使用中のInputの再選択では切替処理を実行しません。全画面表示と分割表示も接続中のメニューから切り替えます。
- 背面移行時のRDP接続保持と入力抑止を実装しています。認証済み実RDPでの継続を確認する手順と残件を記録しています。 [RDPライフサイクル](docs/rdp-background-lifecycle.md) [ゲストの別Window](docs/runtime-guest-windows.md)
- Hostと別UIDのInput Runtimeを同じGradleルートからビルドします。配布時の名前は `SWingRDP.apk`、`SWingRDP.InputRuntime.apk`、`SHA256SUMS` です。 [統合ビルドと署名](docs/runtime-source-build.md)

## v0.3.0 Pre-release

- **接続先**で登録・接続します。**Input**から内蔵Inputまたは登録済みの外部Inputを選び、**Input管理**からAPKの追加・版の差し替えを行います。**Runtime管理**で別UIDのRuntimeを導入・更新します。
- 同一パッケージ・同一署名の上位版は、確認画面で新版のSHA-256を承認して試行します。旧版と保存済みデータを保持し、試行中の起動失敗は旧版へ戻します。新版は新しいデータ領域で開始します。
- **設定 → Display** で自動・上下・左右を選べます。初期比率はInput対RDP表示が27:31です。Jetpack WindowManagerがヒンジの分離・遮蔽を報告する場合は、その境界を避けて配置します。接続先ごとのRDPデスクトップ解像度は接続先の編集画面で設定します。

Android 13以降のARM64向けです。Host APKから使い始め、外部Inputを利用するときにRuntimeを導入できます。Fold実機の開閉、Obtainiumによる実更新、認証済み実RDPでの描画・Input切替は未検証です。

[v0.3.0配布ページ](https://github.com/KAKURITU-P/SWingRDP/releases/tag/v0.3.0) · [Release Notes](docs/release-v0.3.0.md) · [Obtainiumインポート設定](docs/obtainium.json) · [v0.3.0統合検証](docs/v0.3.0-integration.md) · [既知の制限](docs/known-limitations.md)

## v0.2.1 変更内容

初回はAndroid 13以降のARM64端末へ `SWingRDP.apk` を入れると、内蔵Inputを利用できます。外部Inputを画面内で使う場合は、**メニュー → Inputを切替・管理** から互換Runtimeを取得し、Androidのインストーラーで導入します。HostとRuntimeはObtainiumでも個別に追跡できます。 [導入・更新と構成](docs/release-v0.2.1.md) · [Obtainiumインポート設定](docs/obtainium.json)

## v0.2.0 プレリリース

Android 13以降のARM64端末向けです。NEXTVMを基盤に、Hostと別UIDのInput Runtimeを用意します。［[Host・Runtime APKとSHA-256](https://github.com/KAKURITU-P/SWingRDP/releases/tag/v0.2.0)］導入・更新、署名、動作範囲は［[製品Runtimeの手順と検証](docs/product-runtime-v0.2.0.md)］に記載しています。

- WingRDP標準Inputのキーボード、タッチパッド、設定を移植。左右クリック帯がパッドの高さに追従します。振動はパネルとAndroid両方の設定を有効にしてください。
- 接続先ごとのRDP解像度・アスペクト比、カーソル描画、接続中の省スペース表示を追加。RDPの解像度と入力パネルの分割比率は独立しています。
- 既存TCP Inputを使う場合は互換受付を明示的にオンにします。受付は初期無効でIPv4ループバックに限定します。有効中の接続元は認証しません。
- Input領域へのAPK収容には、同じ配布セットの署名済みRuntimeが必要です。カタログから原本を追加して承認します。［[実行条件と検証結果](docs/input-runtime-generalization.md)］

この版の認証済みRDPセッション維持と描画復帰は未検証です。Android 16での内蔵Input検証と既知の制限は各報告に記載しています。［[標準Inputの検証](docs/standard-input.md)］ ［[既知の制限](docs/known-limitations.md)］

## v0.1.4-preview（ローカル検証）

内蔵InputをWingRDPの標準キーボード・タッチパッドへ更新しました。パネルの歯車からキーボード配列、配色、入力設定を開けます。振動はパネルの「振動」とAndroidのタッチ操作時の振動を両方オンにすると動作します。クリック帯はタッチパッドの高さに追従します。[移植と検証結果](docs/standard-input.md)

## v0.1.3-preview（ローカル検証）

接続中はRDP領域右上の **⋮** から **Inputを切替・管理** と全画面表示を開きます。カタログでは原本を追加し、配布元を確認してから **Input領域に適用** を選びます。Hostと同じ署名の対応Runtimeが必要です。［[実行条件・検証結果](docs/input-runtime-generalization.md)］

## v0.1.2-preview（ローカル検証）

- **接続先 → 編集 → RDPデスクトップの解像度・アスペクト比** で、自動、固定ピクセル、固定比率を選択します。接続先に保存され、次の接続でFreeRDPに渡されます。
- 接続画面の **Inputを切替** から内蔵Input、または追加済みのVN／FXを選びます。VN／FXを同じウィンドウのInput領域に表示するには、Hostと同じ署名の検証Runtimeを別途インストールします。
- VN／FXの従来TCPを使用するには、カタログの確認画面または設定で明示的に有効にします。認証付きのゲスト専用経路は検証中です。

[検証結果とRuntimeのビルド](docs/cursor-resolution-runtime.md)

## 利用者向けプレビュー v0.1.1-preview

1. **接続先を追加** でホスト名・ポート・ユーザー名を登録します。ドメイン、解像度、パスワードの端末内保存は任意です。保存を選ばない場合は接続時に入力します。
2. 一覧で **接続** を選ぶと、リモート画面と内蔵入力パネルが表示されます。縦は上下、横は左右で、初期値は入力27・表示31です。**メニュー → 設定** で調整できます。
3. 接続中のメニューから、入力パネルの表示切替、接続先一覧、再接続、切断、Inputカタログを開けます。
4. 既存Inputを使う場合は公式VN／FXの原本を通常インストールし、カタログへ取り込みます。**設定 → 外部Inputを許可** を有効にすると、既存Inputは従来どおり 127.0.0.1:3390 に接続できます。初期状態では無効です。
5. 未信頼の証明書では確認画面にホスト・ポートとSHA-256を表示します。管理者と照合した上で承認し、接続に成功すると、この接続先の信頼例外を保存します。同じ証明書での再接続時は再確認を省きます。

[プレビューAPKとSHA-256](https://github.com/KAKURITU-P/SWingRDP/releases/tag/v0.1.0) · [再利用・検証報告](docs/ui-preview.md) · [TLS調査](docs/tls-00020008.md) · [既知の制限](docs/known-limitations.md)

## v0.1.0 Pre-releaseの記録

ARM64・Android 13以降向けの署名済み検証APKです。認証済みRDPセッションの維持、実サーバーからの描画復帰、Android実機での動作は**未検証**です。[検証結果](docs/release-v0.1.0.md)・[既知の制限](docs/known-limitations.md)

1. APKと同梱のSHA-256を照合し、ARM64端末にインストールします。
2. **Connect** から管理下のRDPサーバー名、ポート、ユーザー名、パスワード、必要に応じてドメインを入力します。証明書の名前と信頼関係が成立する設定を使用してください。
3. 従来Inputを使う間だけ **Local TCP (no authentication)** をオンにします。対応Inputの接続先は `127.0.0.1:3390` です。
4. **Inputs** から公式VN v1.0.1またはFX v1.0.1の原本APKを取り込みます。起動するには、対応する原本APKをAndroid側にも通常インストールします。カタログが両者のSHA-256を照合してから開きます。Hostへ戻るにはAndroidのタスク切替を使います。
5. **Reconnect** は保持中の接続情報で明示的に張り直します。**Disconnect** は接続を閉じ、プロセス内の再接続用パスワードを破棄します。終了時はTCP互換受付もオフにします。

## ビルド

JDK 17、Android SDK 35、Build Tools 34.0.0、Android NDK 29.0.14206865、CMake 3.22.1、Ninja、Gradle 8.9、Android Gradle Plugin 8.7.3、Kotlin 2.0.21を使用します。Gradle 8.9の配布物と依存の解決に使うGradleキャッシュの modules-2/files-2.1 を `-KotlinCache` に渡してください。Hostは環境に応じたFold情報の取得にJetpack WindowManager 1.3.0を使用します。WingRDPの固定コミット `f2656aa0c01b873eceffe755f3270c03134f9019` に含まれるARM64用のFreeRDP 3.34.2、WinPR、対応するFreeRDPインストールプレフィックスとOpenSSL 1.1.1wのヘッダーが必要です。[再利用元](https://github.com/KAKURITU-P/WingRDP/tree/f2656aa0c01b873eceffe755f3270c03134f9019)

```powershell
# $ndk、$ninja、$freerdpPrefix、$sdk、$signedRuntime、$keystore、$passwordFile はローカルのパス
cmake -S app/src/main/cpp -B build/native -G Ninja `
  "-DCMAKE_MAKE_PROGRAM=$ninja" `
  "-DCMAKE_TOOLCHAIN_FILE=$ndk/build/cmake/android.toolchain.cmake" `
  -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-28 -DCMAKE_BUILD_TYPE=Release `
  "-DFREERDP_INSTALL_ROOT=$freerdpPrefix" "-DOPENSSL_INCLUDE_DIR=$opensslInclude"
cmake --build build/native
.\release-tools\Build-Apk.ps1 -AndroidSdk $sdk -NativeLibrary build/native/libwingrdp.so `
  -FreeRdpLibraries "$freerdpPrefix/lib" -SignedRuntime $signedRuntime -SigningKeystore $keystore `
  -SigningPasswordFile $passwordFile -KotlinCache $kotlinCache -WorkDirectory build/apk
```

既存端末への上書き更新には同じ署名、またはAndroidが認識する署名系譜が必要です。v0.2.0はWingRDP鍵とSWingRDP旧鍵からの署名系譜を使用します。配布APKに署名鍵・パスワードを含めません。SWingRDP独自コードは[Apache License 2.0](LICENSE)です。再利用したコードと同梱ライブラリの条件は [third-party](third-party) を参照してください。

[Phase 1](docs/phase1-baseline.md) · [Phase 2](docs/phase2-uid-and-input.md) · [Phase 3](docs/phase3-integration.md) · [Phase 4](docs/phase4-runtime-refinement.md) · [Runtime前面化](docs/foreground-validation.md)
