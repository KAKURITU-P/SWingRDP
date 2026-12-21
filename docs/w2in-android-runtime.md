# W2IN Android Runtime 統合

SWingRDP Host APK の内部で `.w2in` パッケージを実行する Android 側の実装記録。旧 NEXTVM Input Runtime APK、別途インストールする Runtime アプリ、W2IN Box APK には依存しない。Runtime Core と WebView 実行環境は Host APK 自身が持つ。

## 構成

| ファイル | 役割 |
| --- | --- |
| `app/src/main/kotlin/dev/swingrdp/w2in/W2inPackageStore.kt` | `.w2in` の検証・展開・選択・削除、版の分類、権限承認の保存 |
| `app/src/main/kotlin/dev/swingrdp/w2in/W2inPackageStorage.kt` | パッケージ専用の Key-Value 保存。名前空間は ID と署名鍵（未署名はインストール ID） |
| `app/src/main/kotlin/dev/swingrdp/w2in/W2inWebRuntime.kt` | 制限済み WebView、origin 配信、CSP、ナビゲーション制限、bridge |
| `app/src/main/kotlin/dev/swingrdp/w2in/W2inHostServices.kt` | 文書入出力、触覚、クリップボード、共有の Host API |
| `app/src/main/kotlin/dev/swingrdp/w2in/W2inInputView.kt` | Input ペイン内の実行 UI、取り込み・一覧・承認、セッション寿命 |
| `app/src/main/kotlin/dev/swingrdp/integration/W2inActivity.kt` | RDP セッション外で導入・承認・実行を確認する管理画面 |

W2IN Core は `settings.gradle.kts` の `includeBuild("third-party/w2in")` で固定ソースを参照する。SDK は `third-party/w2in/sdk/w2in-sdk.js` を APK の assets に含める。

## WebView 境界

- パッケージ HTML は `https://<package-origin>` からのみ配信する。origin はパッケージ ID と署名鍵指紋（未署名はインストール ID）から導出する。
- `shouldInterceptRequest` はパッケージディレクトリの外、予約パス（`.w2in/`、`META-INF/`、`__w2in/`）、外部ホストを配信しない。
- ネットワーク読み込みを禁止し、CSP は `connect-src 'none'`、`frame-src 'none'`、`worker-src 'none'`、`object-src 'none'` などで外部通信・フレーム・Worker を閉じる。
- 外部 URL への遷移を拒否する。マルチウィンドウ、JS ダイアログ、ファイル選択、WebView 権限要求、位置情報を拒否する。
- `addJavascriptInterface` は呼び出し元フレームを識別できない。メインフレームの URL がパッケージ origin であることをネイティブ側で確認し、外部フレームを読み込ませないことで補う。別 UID Runtime と同じ保証ではない。
- パッケージに公開するのは権限管理された W2IN API だけ。RDP 資格情報、Host のファイル、任意のソケット・Binder・ネイティブ API は公開しない。

## Input 選択メニュー

- Input ペイン全体が選択中の Input の表示領域で、Android Back でペイン内メニューを開く。もう一度 Back で元の Input に戻る。IME 表示中は IME を閉じることを優先する。
- メニューは内蔵 Trackpad と W2IN Input を同列に並べ、アイコン・名前・版・選択状態を表示する。「Input を追加」は `.w2in` のファイル選択へ、「Input 管理」はパッケージ管理ダイアログへ進む。
- メニュー表示中は Trackpad の Source と W2IN の Transport を解放して入力配送を止める。同じパッケージへ戻るときは WebView を再生成せず `reconnect()` で Transport だけを再取得する。RDP セッションの切断・再接続は行わない。
- パッケージを切り替える場合だけ旧セッションを停止し、新しい WebView を作る。

## 入力と寿命

- `W2inInputView` は `W2inSession` を `InternalInputTransport` に接続する。Transport は `HostRuntime.openW2inInput` から取得する。
- 明示的に W2IN を開いた場合は `Ownership.TAKE_OVER` を使い、旧所有者の保持入力を解放してから交代する。Legacy TCP は `tryAcquire` のため、W2IN 所有中は接続しても入力所有者になれない。
- `onPause` は W2IN セッションの foreground を落とし、保持入力を解放する。`onDestroy` と Input 切替では Transport を停止する。RDP セッションは終了しない。
- WebView の renderer が停止した場合はセッションを止め、再実行を促す。
- viewport は Input 領域の実寸（CSS px、devicePixelRatio、densityDpi、向き、displayId、IME の重なり）から作る。RDP の解像度とは独立。

## パッケージ管理

- 取り込み時に `PackageReader` が ZIP 制限、manifest、整合性、署名を検証する。
- 同一パッケージ ID の更新はインストール ID を引き継ぎ、署名鍵が同じなら保存名前空間を維持する。署名鍵の変更、未署名との移行では別名前空間になり、権限は再承認になる。
- 版比較・更新分類・権限差分・信頼関係・保存データ継承の判定は上流 Core の `PackageUpdate`／`PackageVersion` を使う。
- ダウングレードは確認を出し、保存データを維持したまま戻せる。削除は「Input のみ」と「データも削除」を分ける。
- 取り込みは staging に展開して `PackageUpdate.assess` の判定（新規・更新・再導入・ダウングレード・信頼主体変更、権限差分、保存データ継承）を表示し、承認後に commit する。取消は staging を破棄し、現行版を変更しない。
- 一覧は信頼主体ごとに現行版を1つ表示する。管理メニューから版のロールバック、権限の個別承認・取消、保存データの削除を行う。保持版の削除は現行参照を自動で昇格させない。
- 信頼主体が変わる更新では、旧版の W2IN 専用保存データを明示承認時だけ新名前空間へコピーできる。WebView の localStorage 等は移行しない。
- パッケージアイコンは manifest と Store が扱えるが、一覧・詳細での表示は未実装。

## 検証結果

環境: 物理端末 Samsung Galaxy A142（Android 16、API 36）、`dev.swingrdp.probe` という検証用 applicationId。既存のリリース済み SWingRDP には触れていない。WSA は今回未使用。

| 項目 | 結果 |
| --- | --- |
| JVM Transport 試験 | 14 件成功 |
| 版比較試験 | 4 件成功 |
| Host ビルド | `:host:assembleDebug` 成功 |
| 独自 Probe パッケージ | 取り込み・承認・実行、origin 配信、viewport 412×805 CSS @2.625、保存の書き込みと読み出しを確認 |
| 公式 VN Pad v0.2.2 | 取り込み・承認・起動、画面表示、入力が RDP 未接続として明示的に拒否されることを確認 |
| 公式 FX Pad v0.2.2 | 取り込み・承認・起動、hello 受理を確認 |
| 公式 VN/FX v0.2.3 | JVM で署名検証成功（`dev.w2in.pads`、Ed25519）。未署名 0.2.2 からの更新は `TRUST_CHANGE`／`SIGNATURE_ADDED` で、保存領域・承認・install ID を継承しない |
| 更新（旧Store実装） | VN 0.2.2 → 0.2.1 のダウングレード警告と確認、再アップグレードを確認。同一 origin と保存データ（キー設定・プリセット）が維持された |
| 更新（beta.9 Store） | JVM 9テストで staging／commit、重複拒否、更新・ダウングレード分類、権限差分、復旧、アンインストール、ロールバックを確認。実機では既存の導入済みパッケージと承認が新Storeから実行できることを確認。更新UIの端末操作は未検証 |
| origin 分離 | VN の localStorage は FX の origin から読めない |
| 外部通信 | パッケージ内の `fetch('https://example.com')` が拒否される |
| 外部遷移 | `location.href` の変更が拒否され、URL がパッケージ origin のまま |

## 未検証・残件

- 認証済み RDP 接続先での VN／FX の実入力（キー、ポインター、スクロール、保持入力の解放）。RDP サーバーが必要なため、独立試験ホストか人間による受入試験で行う。
- WSA での結果。今回は物理端末のみ。
- Input ペイン内メニューの端末操作（ビルドは成功、端末では未操作）。
- WebView renderer のクラッシュ復帰、IME の表示中の操作、回転・Activity 再生成、Fold。
- 署名付き v0.2.3 の端末取り込みと、未署名版からの信頼主体変更・保存データ移行の端末操作。
- パッケージ管理ダイアログ（版・権限・データ）の端末操作。実装はJVM試験とビルドまで。
- 署名付き公式パッケージの信頼主体変更フロー（VN/FX v0.2.3 の署名付き配布を待つ）。
- 複数インストールがある未署名パッケージの整理UI。
- Legacy TCP との実機同時使用。所有権の排他は JVM で確認済み。

## Landscape Input overlay

For a transparent W2IN layout, open the Input menu and enable **Overlay Input on Display in landscape**, then return to the same Input. This is a local choice for the running package only. Rotation restores the choice only for the same package SHA-256. Back reopens the native menu even if the page is opaque. Other packages, Trackpad, portrait, fullscreen and separating hinges keep their existing layouts.

The WebView spans the workspace. Its central transparent area receives pointer events in CSS coordinates. Keep the rectangle from 11% to 82% horizontally and 11% to 89% vertically clear for the fitted Display. Small windows reserve at least 60 dp on the left, 97 dp on the right and 34 dp above and below for controls. The Host does not expose video pixels to JavaScript or forward touches to a second input owner. Pointer, wheel, keyboard and zoom commands retain their existing permissions. Use only trusted Inputs: the page can cover the video and receives touches over it.

Verify rotation, Input switching, menu recovery, click-hold plus movement, cancellation and zoom on an independent RDP test host. Unit tests cover layout policy only.

When the overlay is active, zoom keeps its cursor focus. Panning or following the cursor to the bottom at magnification leaves 8 dp above the lower key row. The fitted view is unchanged. The saved Input starts after the connected Surface is ready so that display extensions can initialize.
