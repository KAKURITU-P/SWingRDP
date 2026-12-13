# 製品RuntimeのゲストWindow実機再現

## 基準と試験方法

製品基準は `601dcac` の署名済み v0.3.1 候補。Android 16（API 36、A142）に v0.3.0 から `adb install -r` で上書きした。Hostは版番号11、Runtimeは10。UIDは上書き前後でそれぞれ10032、10287。パッケージデータの消去は行っていない。既存の個別プリセットや信頼情報の内容照合は未実施。

既存の `app/src/test-guest/FixtureActivity.java` を独立したパッケージの試験APKにビルドし、カタログに取り込んだ。署名付きのテストInstrumentationが試験APKだけを承認し、製品の `InputSelection.launch`、Runtimeのチケット受領、通常の収容処理を使って起動した。Workspaceの表示に限ってInstrumentationで制御し、RDPやTCP互換受付は開始していない。ADBの座標タップを使った。スクリーンショット、対象Runtime PIDの `logcat`、`dumpsys window windows`、`dumpsys input` と `dumpsys SurfaceFlinger --list` で観測した。

## Android 16実機での結果

| 操作 | 観測結果 |
| --- | --- |
| ゲストをInput領域へ収容 | 1084×1063 px、420 dpi。別UIDから最初のフレームが到着し、ボタンへのタッチを処理した |
| 「Open dialog and IME」 | 22:09:50.567 JSTにRuntime UID 10287のプロセスで `IllegalStateException: Can not perform this action after onSaveInstanceState`。最初に確認できた失敗は `DialogFragment.show → FragmentManagerImpl.checkStateLoss`。この経路ではWindow追加まで到達していない |
| 「Open popup and dropdown」 | 22:10:40 JSTに、Input領域内に標準 `PopupWindow` が表示された。SurfaceFlingerのLeashとInputDispatcherの `Embedded` チャネルを観測した。Inputの実タッチ領域は画面座標 `[0,1709][1084,1949]` |
| PopupWindow内のSpinnerを開く | 22:11:08.012 JSTに、`Spinner.DropdownPopup.show → PopupWindow.invokePopup → WindowManagerGlobal.addView → ViewRootImpl.setView` で `WindowManager.BadTokenException`。Runtimeが停止し、Androidが停止ダイアログを表示した |

## ソース上の説明

`RemoteGuestContent.takeIfRequested` はActivityのコンテンツViewを元のWindowから外して、通常利用時はRuntimeタスクを背面へ移す。`RemoteGuestSurfaceService` はそのViewをHost側SurfaceViewと連結する `SurfaceControlViewHost` に取り付ける。元のActivityとDialogの正規ライフサイクルはこのSurfaceに移らない。DialogFragmentの実機例では背面Activityの状態保存が先に問題になった。

AOSPの`WindowManagerGlobal.addView` には、最初の副Windowの親トークンが `SurfaceControlViewHost` のwindowless rootと一致する場合、そのWindowセッションを引き継ぐ分岐がある。既に登録済みのPopupWindowを親に持つ副Windowは通常の親Viewとして見つかり、その分岐を通らない。今回のSpinner失敗と整合する。対象OEMの完全なFramework実装を読み出した結果ではない。Android 13のAOSPにも同じ分岐があるが、LG WINGの実測は別に必要。 [Android 16のWindowManagerGlobal](https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/android16-release/core/java/android/view/WindowManagerGlobal.java#L417) [Android 13のWindowManagerGlobal](https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/android13-release/core/java/android/view/WindowManagerGlobal.java#L328)

WSAの旧記録には、描画面がないWindow、描画済みでも背面に留まるWindow、表示可能なPopupWindowが個別に記録されている。今回の実機で確認したFragmentの状態保存例外と入れ子Popupのトークン例外は、それぞれさらに早い失敗点。すべてのVN／FXプリセット操作が同じ原因で失敗すると判断する根拠はまだない。

## 修正方針

実験候補は、HostとRuntimeを別UIDに保ったまま、Activity EmbeddingでRuntime所有のActivityを同一タスクのInput側に配置する方式。まず既存の一般試験Activityを利用し、正規の状態管理・Window・フォーカスが残るかを実機で確認する。互換性の条件は端末のWindow Extensions対応、Runtime側のHost署名指定、承認済みゲストのActivityをそのタスク内に連続して起動できること。あわせて、RDP領域へのはみ出し、既存のヒンジ配置、Activityの切替とセッション寿命を検証する。 [AndroidのクロスアプリActivity Embedding](https://developer.android.com/develop/ui/views/layout/activity-embedding#cross-app)

Surfaceだけを個別に増やす案では、元のActivityが停止してFragmentを操作できない問題が残る。Activityの状態保存を無効化する変更、内部の状態フラグの書き換え、またはRuntimeタスクの強制前面化を製品の通常導線に組み込む判断はしていない。

受け入れに必要なVN／FXの作成・編集・保存・キャンセル・再選択、LG WING／Android 13、IME、戻る、サイズ変更、Input切替、新しいWindow経路での認証済みRDP接続、署名・チケット等のセキュリティ回帰はいずれも未完了。
