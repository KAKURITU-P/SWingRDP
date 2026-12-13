# 埋め込みInputとゲストの別Window

## VN／FXの実装

代表の観測では、Android実機でVNのキー割り当てのリストはInput領域内に表示され、VNのプリセットダイアログとFXのプリセット編集ダイアログはNEXTVM側に表示された。このセッションの添付フォルダで写真は確認できなかったため、代表の観測、配布APKの調査、こちらの実機試験を分けている。

無改変のVN 1.0.1（`com.kakuritu.wingrdpad.vn`、版番号3、SHA-256 `02a0a78f30f2b2ebed90913ec85fa8f5e31ef49d029d741d9ae3efd942fe7c2b`）とFX 1.0.1（`com.kakuritu.wingrdpad.vol2`、版番号3、SHA-256 `2f8c8652dc7d19026102afa3d0b20b3e377762559cc3afe3a220a320c9a3b7a8`）を `aapt2` と `dexdump` で確認し、参照ソースと照合した。

| 操作 | 配布APKと参照ソースで確認したクラス |
| --- | --- |
| VNのキー割り当て | `SettingsScreen.buildSlotRow` の `android.widget.Spinner(Context, MODE_DROPDOWN)`。 `SettingsScreen` は `MainActivity` が自身をContextにして生成する |
| VNの設定画面内のプリセット欄 | `SettingsScreen.buildPresetCard` にも同じ方式のSpinnerがある |
| VNのプリセットボタンと「追加」 | `MainActivity.showPresetPicker` は `android.app.AlertDialog.Builder(this).setSingleChoiceItems(...).show()`。 `showCreatePresetDialog` は同じBuilderで `EditText` を表示する |
| FXのプリセット編集 | `GridPadView.showPresetEditDialog` は `android.app.AlertDialog.Builder(context).setView(scroll).show()`。 `MainActivity` は `GridPadView(this)` を生成する |

## フレームワークで分かれる箇所

| 観点 | メインViewにアンカーを持つDropdown | Activityに属するAlertDialog |
| --- | --- | --- |
| ContextとWindowManager | VNのSpinnerはSettingsScreenのActivity由来Context。標準SpinnerのDropdownPopupはListPopupWindowを使い、PopupWindowがアンカー座標とトークンをLayoutParamsへ設定する | VNはActivity、FXはActivity由来のView ContextをBuilderに渡す。Dialogは元のContextのWindowManagerを取得し、別のPhoneWindowを作る。テーマ用Contextがあることだけで所属は分かれず、配置時のトークンが効く |
| Window種別 | ListPopupWindowは通常 `TYPE_APPLICATION_SUB_PANEL`。独立したPopupWindow自体の既定は `TYPE_APPLICATION_PANEL` | 比較実機で `TYPE_APPLICATION`（2） |
| トークン | `showAsDropDown` はアンカーの `getApplicationWindowToken()` を使用する。親パネルがあるViewではその親のトークン、そうでなければ自身の `WindowToken` を返す | アンカーを指定しない標準Dialogでは、Activity側のWindowManagerと元のApplication／Activityトークンで追加される |
| ViewRootImplとSurface | トークンが埋め込みルートと一致すれば、WindowManagerGlobalはその `WindowlessWindowManager` セッションを選べる。Surfaceと入力チャネルは収容先の階層に作られる | 通常は新しいViewRootImplがRuntimeタスク側の `IWindowSession` を使用する。ActivityのコンテンツViewを移しても、この経路は残る |
| Display ID | 同一ディスプレイ上のInput領域。実機の独立試験では0 | 同じ独立試験で0。Display IDだけではSurfaceの親や合成順を判定できない |

Android標準クラスの参照先。[Spinner](https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/android16-release/core/java/android/widget/Spinner.java#L1100) [ListPopupWindow](https://android.googlesource.com/platform/frameworks/base/+/master/core/java/android/widget/ListPopupWindow.java) [PopupWindow](https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/android16-release/core/java/android/widget/PopupWindow.java#L1308) [Viewのトークン](https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/android16-release/core/java/android/view/View.java#L21637) [Dialog](https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/android16-release/core/java/android/app/Dialog.java) [WindowManagerGlobal](https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/android16-release/core/java/android/view/WindowManagerGlobal.java#L417)

現行NEXTVMの `installWindowProxy` でラップされる対象は `IWindowManager`。 `WindowManagerProxyHandler` の `addView` 分岐に再配置の処理はなく、元の実装へ転送する。Androidの `WindowManagerGlobal.addView` がViewRootImplとセッションを選ぶ段階より後で、 `IWindowManager.openSession` や `IWindowSession.addToDisplay` の引数だけを切り替えても、生成済みのViewRootImplの所属は移せない。 [IWindowManager](https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/android16-release/core/java/android/view/IWindowManager.aidl#L117) [IWindowSession](https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/android16-release/core/java/android/view/IWindowSession.aidl#L47)

## Android 16実機での比較

A142、Android 16（API 36）、2026-12-13 JST。独立した試験Host UID 10466と試験ゲストUID 10465で、実際の `AlertDialog` と `SurfaceControlViewHost` を使用した。ゲストの元のActivityは別タスクに維持し、コンテンツViewのみをHostの1084×977 pxのInput領域に載せた。製品側のRDP Foreground Serviceが起動していたため、製品プロセスや入力設定に対して試験用Instrumentationを実行しなかった。

| 試験 | 実測 |
| --- | --- |
| 元のActivityに付加 | `show()` が正常終了。Window ID `7db9841`、Runtime側タスク16502、Display 0。Host前面で `NO_SURFACE`。診断用に**試験用ゲストタスクだけ**を前面に出すと、同じWindow IDが `HAS_DRAWN` になり、表示された。この試行で、前面化前から描画済みだったことまでは確認していない |
| 埋め込みトークン＋種別をPanelに変更 | 同じAndroidのダイアログがInput領域に表示された。ゲストUIDの `Panel` レイヤーがHostの `SurfaceControlViewHost` 配下に生成され、タッチはその入力チャネルへ配送された。画面上のConfirmをタップしても閉じなかった |
| 埋め込みトークンだけ変更 | `TYPE_APPLICATION`（2）を維持して表示できた。表示上のConfirmをraw (968, 2074)でタップすると、ゲストWindowのDispatchには届いたがボタンは発火しなかった。raw (882, 1988)ではConfirmのコールバックとダイアログ終了を確認した。座標が約86 pxずれており、もとの影用Surface Insets 84 pxと近い |
| トークンを変更し、DecorViewの初期化後に影を除去 | `Dialog.create()` 後にWindowのelevationとDecorViewのZを0にした試験では、ダイアログが右側で見切れず、**画面に見えているConfirm**のraw (884, 1988)でコールバックと終了が成立。再度開いて画面上のCancelのraw (693, 1988)を押すと、Confirmを発火せず終了した。ゲストUID 10465の入力チャネルのフレームは `[27,1609][1056,2112]`。初期化より前に `Window.setElevation(0f)` を呼ぶだけの対照試験ではずれが残った |

この差分により、描画先の修正と、影を含むSurfaceの位置・タッチ領域の整合を別々に確認できた。影を維持しながら座標を揃える方法、狭い領域でのサイズ調整、埋め込んだダイアログ内のIMEと入れ子Popup、モーダル中の背面タッチ抑止は製品経路で別途確認が必要。

製品版VN／FXの挙動は代表の報告と配布APKの実装から説明できる。製品上の各Windowのトークン、ViewRootImpl、Display ID、実際のWindowManagerインスタンスは、今回の独立試験から確定できない。DialogFragmentの状態保存例外や入れ子Popupの無効トークンは前回の別試験であり、今回の正常に生成されたDialogとは別に扱う。

## 製品修正の境界

既に埋め込みViewに付加されるSpinner／PopupWindowの経路を保ち、収容中のActivityに属する通常のDialogについて、対象ViewRootを選ぶ前に現在有効な埋め込みルートのトークンを選べるか検証する。最初の実装候補は、許可したゲストのActivityと現在のSurface bindingに限定して、Versionやウィンドウ種別の実測に基づき `LayoutParams` を切り替えるRuntime側の処理。Dialogを独自描画したり、他タスクのSurfaceを画面キャプチャして擬似操作したりする経路は採用しない。

開始時だけでなく、同じViewの更新・削除まで対象ルートと対にして扱う必要がある。親Surfaceの破棄、Input切替、WindowサイズやSurface Insets、フォーカス、IME、戻る、モーダル性は別の確認事項。Activityを背面へ移した際のDialogFragmentのライフサイクル問題はこの変更だけでは解消しない。

独立試験にはオーバーレイ権限、Accessibilityサービス、画面収録、rootを使用していない。製品の署名、承認チケット、既存APK、既存RDP経路に手を加えていない。

## 再現

`experiments/production-guest-windows/ownership-embedding` をJDK 17、SDK 35、Build Tools 34.0.0、Gradle 8.9でビルドする。`-PfixtureDebugKeystore` には同じ既存デバッグ鍵を両APKに指定する。試験APKだけを導入し、Hostの **Load Window fixture**、各Dialogボタンの順にタップする。 `Capture-Ownership.ps1` は試験アプリの前面を確認した上で、Window、コンポジター、入力配送を採取する。製品に認証済みRDPを作成する必要はない。
