# SWingRDP 開発引き継ぎ

## 保存時点

2026-12-14 JST。製品はA案のHostとInput Runtimeの2パッケージ・別UID構成。主系統は `main` の `601dcac`。Window実機調査の基準は `fix/runtime-guest-windows` の `691c96a`。C案は `experimental/isolated-runtime` の `6a1a211` で休止。今回の製品変更には、最初の署名済み候補に含まれる実装と、その後に書いた未ビルドの座標修正がある。

## 実装と確認結果

- `GuestWindowRouting.kt` と `RemoteGuestSurfaceService.kt` で、収容中のActivityが使う実物のWindowManagerに埋め込みルートの既定トークンを設定する。明示トークンを持つアンカー付きPopupWindowの経路は既存のまま。切替・解除時にトークンと監視を外し、追跡中のWindowを片付ける。Android 16実機では署名済み候補で無改変VN 1.0.1のプリセット選択と新規作成ダイアログがInput領域に見えた。
- `BundledRuntime`、`RuntimeRelease`、`RuntimeInstallPanel` は、外部Inputの導入時にだけ、Host内の署名済みRuntimeを展開する。SHA-256、配布証明書、アプリID、対応版を確認し、一時的なURI権限でAndroid標準インストーラーへ渡す。単体Runtimeも生成する。既存の承認・チケット、証明書検証、資格情報の分離を引き継いだ。
- Android 16 / API 36、A142でHostを版番号11→12へ上書き。標準インストーラーのRuntime更新確認が表示され、キャンセルで旧版10を保持。再試行はPlay Protectが未公開APKのGoogleへの送信を求めたため中止。ADBでRuntimeを10→11に上書きした。Host UID 10032、Runtime UID 10287。実機の `runtime-install` スモークで同梱検証、改変拒否、キャッシュ削除、再準備が成功。標準インストーラーでの新規導入・更新完了と、保存済み設定全体の照合は未検証。
- 指定原本の1024角画像から、Host用Adaptive Iconと5密度の従来アイコンを作成し、Android 16のアプリ情報で採取した。他のランチャーマスクは未検証。接続画面・設定・配色・タッチパッドは既にWingRDPの資産を再利用しており、昼夜の配色を参照ソースと照合した。今回のUI変更はRuntime導入への導線。

## 再現中の問題

| 項目 | 再現と判定 |
| --- | --- |
| VNの確認・文字入力 | 製品候補で「設定 → プリセット → 新規」。表示は成立。入力欄のタップでIMEは表示されず、画面上のOKを押しても追加を確認できなかった。表示とタッチ範囲のずれが疑われる。未ビルドの追修正では `LayoutParams.setSurfaceInsets(view, true, false)` で旧Insets保持を外し、DecorViewの `mWindow` から影を調整する。実機で再測定する。 |
| 元のRuntime側に出るDialog | 当初はActivityのViewだけをSCVHへ移していたため、別 `PhoneWindow` は元ActivityのWindowSessionに属した。独立したAndroid 16試験で同一Windowを前面化すると描画され、トークン変更だけで埋め込み側に表示できた。独立試験ではDecorViewの初期化後に影を除くと確認・キャンセルも成功した。製品候補のタップ精度とは区別する。 |
| DialogFragment | 旧製品候補と汎用Fixtureで `DialogFragment.show` が `onSaveInstanceState` 後の `IllegalStateException`。Window作成前の失敗。現行トークン変更で解消した証拠はない。 |
| 入れ子Popup | 旧候補の汎用Fixtureでは最初のPopupWindowは表示、内部のSpinnerを開くと `BadTokenException`。親が通常の登録済みViewRootと判定され、windowless sessionの選択が変わることがAOSPと整合する。今回の製品候補での再試験は未実施。 |
| 代替経路 | 署名指定付きActivity EmbeddingはA142とAndroidX WindowManager 1.3.0で `UNAVAILABLE`。同一タスクの全画面比較ではダイアログ・IME・ドロップダウンは動作した。別タスクの強制前面化は診断のみ。 |

WSAの旧試行では通常のPopupWindowは操作できた事例があり、Dialogには `NO_SURFACE` と `HAS_DRAWN` の両方があった。`HAS_DRAWN` でも背面タスクに残る例がある。今回の統合後はWSA、LG WING / Android 13、Foldで未試験。 `WindowManagerGlobal.addWindowViewsListener` 等の非SDK依存は実機の対応状況を確認する。

## ビルドと再開順

1. JDK 17、Gradle 8.9、Android SDK Platform 35 / Build Tools 34.0.0。RuntimeのReleaseを既存WingRDP署名系譜で先に署名し、Hostに展開なしで格納してHostを署名する。[手順](docs/runtime-source-build.md)
2. 最初の署名済み候補は v0.3.1 のHost 12、Runtime 11。Host SHA-256 `447f794bccde9cc34148dc2cc332b8292c0b0be95ec0012e0ccd1335d7266e29`、Runtime `ad8c7694f603185bfb363e63b64d97fa39eb664ecc96c02edc1d9857dd929be0`。同梱バイトは単品と一致。ローカルの `outputs/SWingRDP-architecture-a-candidate/` に候補、SHA256SUMS、スクリーンショットとログを保管。未ビルド修正は含まれない。再ビルド・再署名は承認自動審査がワークスペースのクレジット不足で実行前に停止した。
3. 座標の追修正をビルドし、Android 16のFixtureと未改変VN／FXで保存・キャンセル・再開、IME、モーダル、戻る、入れ子、サイズ変更・Input切替・Window解放を順に判定。FXのプリセット編集完走は未検証。今回の試験でPlay Protectの全体設定は変更していない。Hostの提供元許可を試験後に元へ戻した。
4. 認証済みRDPでHome・別アプリ・数分の背面滞在・回転・Surface再生成・Input切替・明示切断を確認する。独立試験用ThinkPadを使い、認証は端末で入力。PIDだけではなく接続番号とサーバー側TCPを照合。Foreground Serviceと描画寿命の分離は過去実装を維持し、今回の候補の認証済み継続は未試験。[RDPライフサイクル](docs/rdp-background-lifecycle.md)
5. 実機互換・署名・更新・承認・TLSの回帰を完了後に安定版を判定。Runtime内のゲストはUIDと権限を共有する。従来TCPは初期無効で、有効化したループバック接続には認証がない。

過去の詳細は [Android 16のWindow再現](docs/runtime-guest-windows-physical.md)、[Window所属と座標の試験](docs/runtime-guest-window-ownership.md)、[C案](docs/research/C-plan.md)。
