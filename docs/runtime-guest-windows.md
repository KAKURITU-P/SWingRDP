# ゲストの別WindowをHostに収容するための検証

## 既存記録と実装

- Phase 3ではVNプリセット用Windowが `NO_SURFACE`。Phase 4では同種のWindowが `HAS_DRAWN` でもHostには合成されず、IME対象はHostに残った。同じWindowを診断用に前面へ出すと表示され、IME対象が移った。VNの一部のPopupWindowは収容状態で表示された。 [Phase 4追試](phase4-window-followup.md)
- 現行Runtimeの `RemoteGuestContent` がActivityのコンテンツViewを取得し、`RemoteGuestSurfaceService` の `SurfaceControlViewHost` に付け替える。別Windowのトークン、フォーカス、IME対象、戻る操作はこの経路で引き継がれない。公開の `SurfacePackage` は埋め込んだViewとそのタッチ配送に関係し、別タスクのWindow一式を転送しない。 [SurfaceControlViewHost](https://developer.android.com/reference/android/view/SurfaceControlViewHost) [SurfacePackage](https://developer.android.com/reference/android/view/SurfaceControlViewHost.SurfacePackage)
- `VirtualDisplay` と `ActivityOptions.setLaunchDisplayId` は、対応端末で別ディスプレイにWindowを配置する候補。公開APIで収容先Surfaceを描画できても、Hostのタッチ、IMEフォーカス、戻る操作を他UIDのWindowに一般化できるとは確認していない。画面取得の同意や権限を省略する構成は採らない。 [起動先ディスプレイ](https://developer.android.com/reference/android/app/ActivityOptions#setLaunchDisplayId(int)) [MediaProjection](https://developer.android.com/media/grow/media-projection)
- 優先して比較する候補は、HostのタスクにRuntime所有のActivityを署名指定付きで配置するcross-UID Activity Embedding。Runtime側でHost証明書を指定でき、ゲストAPKは改変不要。実際のRuntimeスロットに適用する前に、同じタスク内の起動、端末の対応状況、Window・IME・戻る操作を試験用Activityで確認する。単に画面を2分割できた結果は合格に含めない。 [Cross-app Activity Embedding](https://developer.android.com/develop/ui/views/layout/activity-embedding#cross-app) [Activity overlay API](https://developer.android.com/reference/androidx/window/embedding/ActivityEmbeddingOptions)

## 再現と合格条件

- 互換性検証用APKに、実際の `DialogFragment`／`AlertDialog`、入れ子のモーダル、編集欄、`PopupWindow`／`Spinner` を追加した。まず通常起動で試し、同じAPKをカタログで承認して収容した状態と比較する。
- `adb shell dumpsys window windows` と `adb shell dumpsys input_method` の対象Window、Surfaceの有無、背面・前面の合成順、入力・IMEフォーカスを個別に観測する。検証中にRuntimeタスクを前面に出した結果は別欄に記録する。
- Host内でウィンドウが見え、モーダル中の背面タッチが遮断され、物理タッチとIMEで操作でき、Androidの戻る操作で最上位から閉じて元のフォーカスへ戻ることを確認する。別UID、RDPの同じTCP接続、VNのプリセットおよび別APKの同じWindow動作を併せて確認する。

Workspace内の汎用ウィンドウ表示は未実装。未改変VN・FXの実機回帰、汎用APKでの複数Window、IMEと戻る操作の統合は環境と署名が揃ってから実測する。既存のRuntime前面化の証跡は診断結果として保存する。
