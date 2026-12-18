# 半角／全角キーとIME切替の調査記録

## 症状

標準Inputの「半/全」キー（Set-1スキャンコード `0x29`）で、日本語IMEの
入力モードが周期的または継続的に切り替わらない場合がある。

実機報告:

- X270 / Windows 10: `あああ‘あああaaaあああ‘あああaaa` のように周期的に失敗。
- 焼き鯖 / Windows Insider Dev: `aaa`aaa`aaa` のように単独キーでは切り替わらず、
  バッククォートが入力される。Alt＋半角／全角では切り替わる。

## 確認済みの事実

- 標準Inputは `0x29` をDOWN/UPで送っている。extendedフラグは付けていない。
- ネイティブ `wingrdp.c` はそのDOWN/UPをFreeRDPのキーボードイベントへ渡している。
- SWingRDPはRDPの `KeyboardLayout` を設定していなかった。FreeRDPの既定は
  `KeyboardLayout=0`、`KeyboardType=4`（101/102キー）、`KeyboardSubType=0`、
  `KeyboardFunctionKey=12`。
- `KeyboardLayout=0` の場合、接続先Windowsのセッション既定配列が使われる。
- 焼き鯖ではAlt＋半角／全角で切り替わるため、キーイベント自体は到達している。
- 標準InputのJIS配列には「半/全」キーがあり、US配列では同じ `0x29` が
  バッククォート／チルダキーとして定義されている。

## 推測（未確定）

- 接続先の既定配列がUS 101/102として扱われ、`0x29` がIME切替ではなく
  バッククォートとして解釈されている可能性が高い。
- X270と焼き鯖の差は、接続先Windowsの言語設定、既定配列、IMEの版、
  Windowsの更新状態の組み合わせによる可能性がある。Windows更新だけを
  原因と断定しない。
- JIS/USの明示指定で改善するかは、実機で確認する必要がある。

## 修正方針

1. 標準InputのJIS／US設定（未指定時は端末言語）から、RDP Client Infoの
   `KeyboardLayout` と `KeyboardType` を決定する。
   - JIS: layout `0x00000411`、type 7
   - US: layout `0x00000409`、type 4
   - subtype 0、function keys 12
2. 半角／全角キーの自動リピートを抑止する。IME切替キーの連続DOWNを避ける。
3. 診断ログを限定して追加する。
   - 接続時の要求layout/type
   - `0x29` キーだけのDOWN/UPとextendedフラグ
   - 一般のキー入力や入力内容は記録しない。
4. Altの強制付与や固定sleepは行わない。

## 試験

- `RdpKeyboardProfileTest`: JIS/US明示、端末言語への追従、type/subtype/function key。
- `KeyLayoutTest`: JISの半/全キーがno-repeat、USのバッククォートが維持されること。
- 既存のHost JVM、W2IN Core、Lint、Debug／Releaseビルド。

## 未検証

- X270、焼き鯖、その他のWindowsでの実機IME切替。
- JIS/US指定の変更がWindows 10とInsider Devの両方で期待どおりか。
- 未確定文字あり、Enter確定後、Shift/Ctrl/Alt併用、長押し、連打。
- 接続・切断・再接続、Input切替後の入力。
- US配列のバッククォート入力の実機確認。

## Beta.5 実機結果（2026-12-18）

- X270（Windows 10 通常版）: 改善なし。
- 焼き鯖（Windows Insider Dev）: 改善なし。半/全単独ではバッククォートが入力され、IMEは切り替わらない。
- 両環境とも Alt＋半/全では切り替えられる。
- 接続時のWindowsスクリーンキーボードはJIS配列と報告されている。
- KeyboardLayout／KeyboardTypeの指定と半/全キーのリピート抑止だけでは解消しなかった。

この結果から、クライアント側の `KeyboardLayout` 指定だけを原因と断定できません。
これ以上、効果未確認の対症療法を無条件に追加しません。まずWindows側が実際に受信した
イベントを比較します。

## 最終結果（代表の追加調査）

- 接続先の日本語キーボードレイアウトDLLは `KBDJPN.DLL` だった。
- `KBD106.DLL` へ変更したところ、X270と焼き鯖の両方でIME切替が改善した。
- クライアント側の同等修正を行っていないWingRDPでも改善した。

Windows側の配列解釈が今回の症状に強く関係していると判断します。ただし、
SWingRDP Beta.5の修正だけでIME問題が解消したとは扱いません。手順・注意・復元方法は
[Windows側のキーボード配列](windows-keyboard-ime.md) に記載しています。

## 次の診断手順

1. RDPセッション内のWindowsで `release-tools/Diagnose-RdpKey.ps1` を実行する。
2. 日本語IMEを「あ」にし、A×3 → 半/全 → A×3 → 半/全 を繰り返す。
3. 同じ操作を Alt＋半/全 でも行う。
4. 物理キーボードがある場合は、その半/全キーでも比較する。
5. SWingRDPのlogcatで、要求layout/typeと `0x29` のDOWN/UP、extended、modifierを取得する。
6. 以下を比較する。
   - `GetKeyboardLayout(0)` の値
   - 受信した仮想キーコード
   - スキャンコード
   - extended／UPフラグ
   - Shift／Ctrl／Alt／Win／KANA／Caps状態

### 判定の分岐

- 半/全単独が `vk=0xC0 (OEM_3) scan=0x29`、Alt＋半/全が `vk=0x15 (KANA)` など異なる
  → Windowsの配列／修飾キー解釈が原因。クライアントのスキャンコードだけでは
    VK_KANAを選択できない可能性が高く、サーバー側配列の扱いを調査する。
- 両方が同じVK／スキャンコードなのにIMEだけ違う
  → IMEの状態・版・設定が原因。Windows更新差を切り分ける。
- `GetKeyboardLayout(0)` が `0x0409`（US）なのにスクリーンキーボードがJIS
  → 物理キーボード配列とIME表示が不一致。サーバーの入力言語設定とRDP Client Infoの
    反映を調査する。
- `GetKeyboardLayout(0)` が `0x0411`（JIS）
  → 配列はJIS。VK／スキャンコードのマッピングとIME側の処理を調査する。

診断結果が出るまで、追加のキー置換やWindows設定変更は行わない。

## WingRDPへの還元可能性

WingRDPの標準Inputも同じ `0x29` 定義とキーボード処理を共有している。
`KeyboardLayout`／`KeyboardType` の指定と半/全キーのリピート抑止は、
WingRDP側でも同様に検討できる。ただし本作業ではWingRDPを変更していない。
