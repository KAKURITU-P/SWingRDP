# Windows側のキーボード配列と半角／全角キー

## 症状

SWingRDPの標準Inputから半角／全角キーを押しても、日本語IMEが切り替わらず
バッククォートなどが入力される場合があります。Alt＋半角／全角では切り替わる
環境があります。

## 実機で確認された対処

代表の実機確認では、接続先Windowsの日本語キーボードレイアウトDLLを
`KBDJPN.DLL` から `KBD106.DLL` へ変更したところ、X270（Windows 10 通常版）と
焼き鯖（Windows Insider Dev）の両方で改善しました。
クライアント側の同等修正を行っていないWingRDPでも改善したため、
Windows側の配列解釈が強く関係していると判断しています。

- 対象キー: `HKLM\SYSTEM\CurrentControlSet\Control\Keyboard Layouts\00000411`
- 値の名前: `Layout File`
- 変更前: `KBDJPN.DLL`
- 変更後: `KBD106.DLL`

参考:
[Windows 365 キーボードリダイレクトの記事](https://jpwinsup.github.io/blog/2025/05/19/Windows365/W365KeyboardRedirection/)

**これはSWingRDPが自動実行する修正ではありません。** アプリはレジストリを変更せず、
Altを強制付与することもしません。Windows設定の変更は利用者または管理者が行います。

## 注意

- 管理者権限が必要です。
- この設定は、そのWindows環境の日本語キーボードレイアウト（`00000411`）を
  利用するすべてのセッションに影響します。特定のRDPクライアントだけには適用されません。
- 業務用・管理端末では、所有者や管理者の許可なく変更しないでください。
- `KBD106.DLL` はWindowsの標準的な日本語106/109キーボード配列、
  `KBDJPN.DLL` は別の日本語配列実装です。環境によっては物理キーボードや
  他のクライアントの挙動も変わります。
- Windowsの更新やポリシーによって設定が戻る可能性があります。
- 変更後はサインアウトとサインイン（またはRDP再接続）が必要です。
- 問題がある場合は必ず元の値へ戻してください。

## 手順

### 1. バックアップ

管理者のコマンドプロンプトで:

```bat
reg export "HKLM\SYSTEM\CurrentControlSet\Control\Keyboard Layouts\00000411" "%USERPROFILE%\Desktop\00000411.reg" /y
```

ファイルが存在することを確認し、必要なら別の場所へコピーしてください。

### 2. 変更

1. `regedit` を管理者として起動します。
2. `HKEY_LOCAL_MACHINE\SYSTEM\CurrentControlSet\Control\Keyboard Layouts\00000411`
   を開きます。
3. `Layout File` を確認し、`KBDJPN.DLL` なら `KBD106.DLL` へ変更します。
4. サインアウトしてサインインし直すか、RDPを切断して再接続します。

### 3. 確認

- 日本語IMEを「あ」にする。
- Aキー3回 → 半角／全角 → Aキー3回 → 半角／全角 を繰り返す。
- `あああaaaあああaaa` のように切り替わるか確認する。
- 必要なら `release-tools/Diagnose-RdpKey.ps1` でVK・スキャンコード・修飾キーを比較する。

### 4. 復元

バックアップした `.reg` をダブルクリックするか:

```bat
reg import "%USERPROFILE%\Desktop\00000411.reg"
```

再度サインアウト／サインインしてください。

## アプリ側との関係

SWingRDP v1.3.0には以下が含まれますが、これだけではIME問題は解消していません。

- 標準InputのJIS／US設定をRDPの `KeyboardLayout`／`KeyboardType` へ反映
- 半角／全角キーの自動リピート抑止
- `0x29` キーに限定した診断ログ

Windows側の配列設定と組み合わせて利用してください。
