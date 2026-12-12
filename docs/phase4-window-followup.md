# Phase 4追試　VNの別Windowとフォーカス

2026-12-12（JST）。WSA Android 13 / API 33。公式VN v1.0.1と保存済みのPhase 2 Host・Runtimeを使用。Host UID 10052、Runtime UID 10048。公式APK、過去の検証APK、参照リポジトリは変更していない。Dialog・IME・PopupWindowにはSWingRDP全体に重なる表示を許容する。製品用の成功条件は表示、操作、終了、RDPセッション維持、別UIDの権限境界維持。

## 切り分け

| 観測対象 | WSA実測 |
| --- | --- |
| 「新規」ボタンへのタッチ | 収容Viewまで到達し、Runtime UIDで通常の `APPLICATION` ダイアログを作成。収容の入口での入力配送は成立。 |
| ダイアログの描画 | Phase 3では `NO_SURFACE`。今回の再現では `mHasSurface=true`、`HAS_DRAWN`。画面キャプチャではHostの前面にダイアログは表示されず、枠の幅は864 pxで540 pxのInput領域を超えていた。 |
| Windowの位置と合成順序 | ダイアログは元のRuntimeタスクにあり、フレームは `[408,369][1272,559]`、親は `[200,104][1480,824]`。ホスト領域は `[80,37][1360,757]`、収容領域は `[450,137][990,757]`。Hostが前面の試行ではダイアログへのフォーカスがなく、キーボード入力先もHostに残った。 |
| 同じダイアログを前面化 | 診断用ADBで元のRuntimeタスクを前面にすると同じWindow ID `5d18435` が表示され、IME対象が同Windowへ移った。ダイアログを再生成せず、27:31の外にも表示。 |
| 操作と終了 | EditTextをタップし、ADBのテスト文字列 `SWing4Test` の反映を画像で確認。WSAのInputMethod WindowにもSurfaceが付き、描画可能になった。画面上の仮想キーボードを直接タップした入力は未検証。キャンセルをタップし、ダイアログWindow数が1→0になった。プリセットの保存は実施していない。 |
| VNのPopupWindow | 収容したまま「プリセット」の既存項目「既定」が表示された。上方向にポップアップし、「既定」の行をタップすると設定画面へ戻った。AlertDialogとは挙動が異なる。 |
| Hostの維持 | 操作試行中の検証Host PIDは16759で維持。RuntimeのUIDも同じ。実RDP接続・描画維持、Android実機でのフォーカス挙動は未検証。 |

Phase 3の `NO_SURFACE` と今回の `HAS_DRAWN` は異なる試行の観測。ダイアログが見えない原因をSurface未生成だけに限定しない。今回の同一Window比較では、元のRuntimeタスクの合成順と入力フォーカスが主要因だった。 [Phase 3](phase3-integration.md)・[Phase 4](phase4-runtime-refinement.md)

## 実装候補

画面全体を使う一時的なRuntime前面モードを優先候補とする。Hostで利用者が明示的にInput設定を開き、署名保護された導線からRuntime自身の既存タスクを前面に出す。タスク内のダイアログ・PopupWindow・IMEはAndroid標準のWindowとフォーカスを使う。完了後はHostに戻し、同じInput表示を続ける。製品での前面化はRuntime自身の公開API（例 `ActivityManager.AppTask.moveToFront()`）と、AndroidのバックグラウンドActivity開始制約に従って検証する。今回の `adb shell am task focus` は診断手段。製品操作への組み込み、タスク前面化を伴う自動検出・切替は未実装。[Android AppTask](https://developer.android.com/reference/android/app/ActivityManager.AppTask#moveToFront())・[Activity開始制約](https://developer.android.com/guide/components/activities/background-starts)

現行FreeRDP検証Hostは `surfaceDestroyed()` から `rdp.stop()` を呼ぶ。前面化でHostの描画面が失われる環境では、この経路が切断要因になる。実装段階ではRDPセッションの寿命と描画先の寿命を分け、前面復帰時に描画先を再接続し、実サーバー側のセッションIDと接続記録で維持を判定する。Host自身に資格情報を保持し、Runtimeへ渡さない。別UIDを維持してもゲストと同一Runtime UIDの問題や未認証TCPは残る。

Phase 4でFXの後にVNを起動した別試行では、VNはRuntimeの `:p1` に割り当てられ、固定 `:p0` の描画サービスは `guest or surface unavailable` を返した。この試行は画面収容に到達していないため、Dialogの検証から分ける。Input切替の実装では、現在のスロットに付属する描画サービスを選ぶ必要がある。

## 証跡

`.git/phase4/window-followup/` に画面、WindowManager・InputDispatcherの採取結果、ADB再現スクリプトを保存。保存済みPhase 2 Host・RuntimeとVN原本を前提とし、Androidの戻る・タップ・テスト文字入力は試験手段に限定する。NEXTVMの採用判断は保留。
