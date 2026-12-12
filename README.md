# SWingRDP

SWingRDPは、WingRDPのInput資産を活用するAndroid向けRDPクライアントです。LG WINGの物理構造に依存せず、FreeRDPで接続し、既存TCP Input Protocolでキー・マウス操作を受け取ります。[公開Input Protocol](https://github.com/KAKURITU-P/WingRDP/blob/f2656aa0c01b873eceffe755f3270c03134f9019/docs/INPUT_PROTOCOL.md)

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

JDK 17、Android SDK 35、Build Tools 34.0.0、Android NDK 29.0.14206865、CMake 3.22.1、Ninja、Kotlinコンパイラー2.0.21（言語・API 1.9）と標準ライブラリ1.9.23を使用しました。Kotlinの解決済み依存ファイルを含むGradleキャッシュの modules-2/files-2.1 を用意してください。WingRDPの固定コミット `f2656aa0c01b873eceffe755f3270c03134f9019` に含まれるARM64用のFreeRDP 3.34.2、WinPR、対応するFreeRDPインストールプレフィックスが必要です。[再利用元](https://github.com/KAKURITU-P/WingRDP/tree/f2656aa0c01b873eceffe755f3270c03134f9019)

```powershell
# $ndk、$ninja、$freerdpPrefix、$sdk、$keystore、$passwordFile はローカルのパス
cmake -S app/src/main/cpp -B build/native -G Ninja `
  "-DCMAKE_MAKE_PROGRAM=$ninja" `
  "-DCMAKE_TOOLCHAIN_FILE=$ndk/build/cmake/android.toolchain.cmake" `
  -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-28 -DCMAKE_BUILD_TYPE=Release `
  "-DFREERDP_INSTALL_ROOT=$freerdpPrefix"
cmake --build build/native
.\release-tools\Build-Apk.ps1 -AndroidSdk $sdk -NativeLibrary build/native/libwingrdp.so `
  -FreeRdpLibraries "$freerdpPrefix/lib" -SigningKeystore $keystore `
  -SigningPasswordFile $passwordFile -KotlinCache $kotlinCache -WorkDirectory build/apk
```

同じアプリIDを既存端末へ更新するには同じ署名鍵が必要です。配布APKに署名鍵・パスワードを含めません。SWingRDP独自コードは[Apache License 2.0](LICENSE)です。再利用したコードと同梱ライブラリの条件は [third-party](third-party) を参照してください。

[Phase 1](docs/phase1-baseline.md) · [Phase 2](docs/phase2-uid-and-input.md) · [Phase 3](docs/phase3-integration.md) · [Phase 4](docs/phase4-runtime-refinement.md) · [Runtime前面化](docs/foreground-validation.md)
