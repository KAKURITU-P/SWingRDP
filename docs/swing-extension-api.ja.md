# SWingRDP 拡張API

**これはSWingRDP固有の公開拡張APIであり、W2IN標準APIではありません。**
W2IN 1.0、SDK、manifest、JSON Schema、パッケージ形式、プロトコル、権限モデル、WOSPを変更しません。
非対応RuntimeでもInputは標準機能で動作しなければなりません。

- 契約版: `1.0`
- 状態: SWingRDP固有の公開拡張API
- 対象: SWingRDP 1.3.1 以降
- 英語版: [swing-extension-api.md](swing-extension-api.md)
- W2INの参考指針（非規範）: https://github.com/KAKURITU-P/W2In/blob/main/docs/36-runtime-extension-guidance.md

## 1. 宣言ファイル

配置は完全一致で `content/extensions/SWingAPI.json` です。これは通常のパッケージ資産で、W2INの検証後にSWingRDPが検証済みディレクトリから読み取ります。JavaScriptが渡したJSONを権限の根拠にしません。

```json
{
  "apiVersion": "1.0",
  "permissions": {
    "required": [],
    "optional": [
      {
        "id": "swingrdp.display.zoom",
        "reason": "トラックパッドからRDP映像を拡大・移動するため"
      }
    ]
  }
}
```

Schema: [schemas/SWingAPI.schema.json](schemas/SWingAPI.schema.json)

- 宣言ファイルはUTF-8で16 KiB以下
- 権限は合計16件以下
- `apiVersion` は `"1.0"` のみ
- `required` / `optional` は配列。省略は空と同じ。明示的な `null` は不可
- `id` は既知の独自権限、`reason` は任意の文字列で280文字以下
- 未知のフィールド、重複キー、required/optional間の重複、未知の権限は拡張を無効化

## 2. 権限と承認

独自実効権限は次の交差です。

```text
独自宣言 ∩ 利用者承認 ∩ Runtime能力
        ∩ 現在の標準W2INセッション/独自セッション
```

`swingrdp.display.zoom` はローカルDisplayのズーム・表示位置だけを変更する権限です。リモートのキーボード・マウス・クリップボード・ストレージ・ネットワーク権限ではありません。

`swingrdp.menu.open` はホストのInputメニューを開く権限です。メニュー表示時は既存の動作どおり保持入力を解放し、Inputセッションを一時停止しますが、RDPセッションは切断しません。既にメニューが開いている場合の連続呼び出しは追加の遷移を作りません。

`swingrdp.display.overlay` は、横画面でInputのWebViewをDisplay上に重ねることをHostへ提案する権限です。ポインター・文字入力・ズームの権限とは別です。Hostが利用可否を決定し、実行中Inputに対して利用者がInputメニューで有効化する必要があります。権限承認だけではオーバーレイは有効になりません。

承認は **Input管理 → Input詳細 → SWingRDP独自拡張の権限** で行います。必須／任意を分け、開発者の理由とRuntimeの説明を別々に表示します。自動承認はしません。

承認はパッケージID、信頼主体（署名鍵または未署名install ID）、パッケージSHA-256、宣言SHA-256、契約版、権限意味論、承認済み権限に結び付きます。更新、鍵変更、宣言変更、ロールバックでは再承認が必要です。アンインストール時は承認を削除します。

完全なパッケージ整合性検証とインストール済み検証記録が揃わない場合、独自権限は付与されません。独自セッション開始時には、保存済みmanifestハッシュ、パッケージハッシュ、整合性対象の全資産、パッケージ内ファイル集合も一度だけ再確認します。API呼び出しごとにパッケージ全体を再ハッシュしません。

## 3. SDKと機能検出

SDKはRuntimeから次の予約パスで配信されます。

```text
/__w2in/swing-api.js
```

`window.SWingAPI` を定義しますが、読み込みだけでは権限を付与しません。標準W2INセッションの準備完了を待ってから照会してください。

```html
<script src="/__w2in/sdk.js"></script>
<script src="/__w2in/swing-api.js"></script>
<script>
  W2IN.whenReady().then(async () => {
    if (!window.SWingAPI) return; // 非対応Runtime: 標準操作を維持
    const info = await SWingAPI.describe();
    if (!info.permissions.approved.includes('swingrdp.display.zoom')) return;
    await SWingAPI.display.zoomBy(1.1);
    const state = await SWingAPI.display.getState();
    console.log(state.scale, state.visibleRect);
    if (info.permissions.approved.includes('swingrdp.menu.open')) {
      await SWingAPI.menu.open();
    }
  }).catch(console.warn);
</script>
```

`SWingAPI.isAvailable` はBridgeオブジェクトの存在だけで、認可状態ではありません。`describe()` の `permissions.approved` を確認してください。

## 4. メソッド

| メソッド | 権限 | 引数 | 結果 |
| --- | --- | --- | --- |
| `describe` | なし（有効なW2INセッション必須） | なし | Runtime、契約版、メソッド、宣言／承認済み権限、倍率範囲 |
| `display.zoomBy` | `swingrdp.display.zoom` | `factor`: 0.5〜2.0 | `{ "status": "accepted" }` |
| `display.panBy` | 同上 | `dxRatio`, `dyRatio`: -1.0〜1.0 | `{ "status": "accepted" }` |
| `display.reset` | 同上 | なし | `{ "status": "accepted" }` |
| `display.getState` | 同上 | なし | 最後に適用した論理状態 |
| `menu.open` | `swingrdp.menu.open` | なし | HostのInputメニューを開く。`{ "status": "accepted" }` |
| `display.overlay.getState` | `swingrdp.display.overlay` | なし | Hostの決定、revision、各矩形 |
| `display.overlay.requestLayout` | 同上 | `mode`: `auto`／`overlay`／`split`、任意の`preferredInsetsCss`、任意の`devicePixelRatio` | Hostが決定。`{ "status": "accepted" }` |
| `display.overlay.release` | 同上 | なし | 実行中Inputのオーバーレイを無効化 |

座標系:

- `zoomBy(factor)` は現在倍率に乗算し、最終倍率を1〜5倍に制限
- `panBy` は可視Displayの幅・高さに対する相対量。正の`dx`は映像を右、正の`dy`は下へ移動
- ズーム中心は可視領域内のリモートカーソル、利用できない場合は可視Display中央
- `getState()`:

```json
{
  "scale": 2.0,
  "minScale": 1.0,
  "maxScale": 5.0,
  "atDefault": false,
  "visibleRect": { "left": 0.1, "top": 0.2, "width": 0.7, "height": 0.6 }
}
```

`visibleRect` はクリップ後に見えているRDP映像を0〜1に正規化した値です。画像そのもの、接続先名、資格情報、他Inputの状態は返しません。

### Displayオーバーレイ

オーバーレイはオプトインで、初期実装は横画面のみです。API契約自体は画面方向に依存しません。非対応方向、分離ヒンジ、小さいウィンドウ、権限不足では `hostAvailable=false` または `active=false` と理由を返します。

`display.overlay.getState` の主な値:

- `revision`: Hostレイアウトの版
- `mode`: `split`／`overlay`／`fallback`
- `active`: Hostが現在適用中か
- `userEnabled`: 利用者が実行中Inputに許可したか
- `hostAvailable`: 現在の画面条件で利用可能か
- `reason`: 不可の理由
- `displayBoundsPx`: Hostが割り当てたDisplay領域
- `videoBoundsPx`: ズーム・パン後の実際のRDP映像矩形
- `inputBoundsPx`: Input WebViewの領域
- `density`、`orientation`、`hinge`

画像ピクセルや接続先情報は返しません。

`requestLayout` は提案であり、最終決定はHostが行います。`preferredInsetsCss` はCSSピクセルで、`devicePixelRatio` によりHostピクセルへ変換されます。Hostは最小Display領域・Control余白を適用してクランプします。SDKの `overlay.toCss(rect)` でHost矩形をCSSへ変換できます。

`SWingAPI.on('layout', callback)` は `{ type: 'layout', state: ... }` を受け取ります。確定したレイアウトに変更がない場合はrevisionを進めず、layout通知も発行しません。通知はヒントで、最終的な状態は `getState` で確認してください。`requestLayout`／`release` の成功は受理を示し、物理フレームの描画完了を意味しません。

## 5. 要求と応答

要求:

```json
{ "v": "1.0", "method": "display.zoomBy", "requestId": "42", "params": { "factor": 1.1 } }
```

成功:

```json
{ "ok": true, "requestId": "42", "result": { "status": "accepted" } }
```

失敗:

```json
{ "ok": false, "requestId": "42", "error": { "code": "PERMISSION_DENIED", "permission": "swingrdp.display.zoom" } }
```

メッセージはUTF-8で16 KiB以下、`requestId` は1〜64文字です。未知のフィールド・メソッド・版、引数の過不足・型不一致、非有限数、範囲外は拒否します。

### エラーコード

| コード | 意味 |
| --- | --- |
| `NOT_ACTIVE` | 標準W2INセッションが有効でない |
| `PERMISSION_NOT_DECLARED` | `SWingAPI.json` に権限がない |
| `PERMISSION_DENIED` | 宣言はあるが未承認・剥奪済み |
| `NOT_SUPPORTED` | 未知のメソッド、非対応版、拡張セッションなし |
| `INVALID_ARGUMENT` | 不正なメッセージ・引数 |
| `STALE_SESSION` | 古いInput／WebView世代のBridge |
| `RATE_LIMITED` | 呼び出し数または保留数の上限 |
| `origin_rejected` | パッケージorigin以外からのBridge呼び出し |
| `BRIDGE_ERROR` | Bridge／Runtime内部エラー |

## 6. 受付・適用・画面反映

- **受付（accepted）**: 認可され、UIスレッドへ投入された
- **適用（applied）**: `DisplayZoomController` の論理状態が更新され、`getState` で確認できる
- **画面反映（presented）**: Surface／コンポジタが実際に描画した状態。Beta.3では保証せず、要求ごとの完了通知もない

`getState` は状態照会であり、個別要求の確実な完了通知ではありません。一時停止、メニュー、権限変更、Input切替、RDP表示対象変更をまたいだ保留要求は破棄されます。

### JSON Schemaで表せない制約

Schemaは形だけを検証します。以下はRuntime実装が強制し、この資料に記載します。

- 宣言ファイル16 KiB
- required/optional合計16権限
- JSONキーの重複
- 両配列間の権限ID重複
- 権限の意味、Runtime能力、現在の承認状態
- 承認前のパッケージ整合性・検証記録

## 7. 高頻度操作

レート制限は毎秒30回（バースト60）です。ジェスチャー入力をそのまま送らず、意図した倍率を累積し、上限内で送ってください。`RATE_LIMITED` の場合は累積値を保持して次回に送ります。

```js
let pending = 1;
let timer = null;
function queueZoom(factor) {
  pending *= factor;
  if (timer) return;
  timer = setTimeout(async () => {
    timer = null;
    const send = pending;
    pending = 1;
    try {
      await SWingAPI.display.zoomBy(send);
    } catch (error) {
      pending *= send;
      if (error.code !== 'RATE_LIMITED') pending = 1;
    }
  }, 34);
}
```

## 8. セキュリティと互換性

- 開発者の説明、publisher、署名状態は安全性を保証しません。入手元を確認してください。
- 独自APIはローカル表示のみを変更し、RDP入力の送信、画面内容の取得、ファイルアクセス、外部通信を行いません。
- 他Runtime向け宣言は無視されます。
- W2IN標準権限の追加・変更はありません。標準操作には従来のW2IN権限が必要です。
- 契約 `1.0` はSWingRDP固有の公開契約です。1.x系では後方互換な追加のみを行います。破壊的変更には新しい契約版、移行資料、非推奨期間が必要です。宣言パス、権限の意味、API名、引数、座標系、戻り値の形を黙って変更しません。
- W2INのRuntime Extension Design Guidanceは非規範の参考文書で、このAPIをW2IN標準APIやW2IN認証済みAPIにするものではありません。
- 分割GODAN 0.1.9はこの契約を利用する第三者Inputです。利用実績であり、適合認定やセキュリティ保証ではありません。
- 宣言の配置、承認UI、API名・引数、検出方法、エラー、ズーム／パンの使いやすさは第三者レビューの対象です。

### 契約版と非推奨化

- 拡張契約の版は、W2IN規格・パッケージ形式・プロトコル・製品版と独立しています。
- 契約 `1.0` の範囲では、任意メソッド、任意フィールド、エラー詳細の追加を許容します。既存の名前、必須引数、座標の意味、成功時の形は互換に保ちます。
- 破壊的変更は新しい契約版で行い、旧契約は非推奨期間中も文書化し、移行方法とRelease Notesで告知します。
- Runtime機能の削除も同じ非推奨手続きを必要とします。
- Inputは機能検出を行い、利用できない場合は標準W2IN機能へフォールバックしてください。1.xの全Runtimeが全ての任意追加機能を持つと仮定してはいけません。

## 9. Attribution

`PackagePresentation`、`PackagePresentationStrings`、`PermissionText` は、KAKURITU-P/W2In v1.1.1（`463cf5f789f6fcef5eb07afc791a5caad275e915`）から移植しました。W2INのApache-2.0ライセンスとNOTICEを維持しています。
