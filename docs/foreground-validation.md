# Runtime前面化・Surface分離の再開試験

2026-12-12（JST）、WSA Android 13（API 33）。検証Hostは `dev.swingrdp.foreground.host`（UID 10090）、Runtimeは `dev.swingrdp.foreground.runtime`（UID 10089）。既存Input APK、Phase 1〜4固定APK、参照リポジトリを保持。NEXTVMの正式採用は保留。

| 項目 | 判定 | 実測 |
| --- | --- | --- |
| VNのプリセット作成・保存 | 成功 | カタログから未改変VN v1.0.1を通常のActivity起動で前面化。別Windowの新規作成ダイアログへ試験文字列を入力し、OKで「プリセット 2ForegroundResume」を保存。保存直後の設定画面で選択中の名称を確認。 |
| VNの再選択 | 成功 | 検証開始時にRuntimeを停止・再起動し、保存名を再確認。「既定」を選択してから再度一覧を開き、保存済み名を再選択した。VN→FX→VNの後にも同じ選択が残った。 |
| Hostへの復帰・切替 | 成功 | アプリ内「SWingRDPへ戻る」でRuntime UIDからHost Activityを起動。VN→Host→FX→Host→VNの一連の操作でHost PID 20854を維持し、復帰ごとのSurface再生成を記録。通常起動・復帰にはADBのタスク前面化命令、root、Shizukuを使わない。操作の自動化と計測にADBを使用した。 |
| ソフトウェアIMEへの直接タップ | 部分成功 | WSA標準Microsoft IMEは `Requested w=1920 h=0`、`touchable region=SkRegion()`。VNのEditTextはフォーカスを得たが、標準IMEにタップできるキーはなかった。検証専用IMEで画面上のKキーをタップし、 `key tap commit=true` と、未改変VNの入力先「プリセット 3K」を確認。IMEの対照試験では初期フォーカスをADBで整えた。標準IMEに復元し、試験IMEを削除した。スマートフォンの物理タッチは未検証。 |
| Surface再生成と接続試行 | 成功 | 固定ループバックのDUMP権限付き試験で接続を開始。 `surface detached active=true` と `surface attached active=true` を記録。受け手のTCPソケットには交渉データ38 bytesが届き、復元後も切断・第2接続は観測しなかった。TCP試験に用いた一時転送を削除した。 |
| 認証済み実RDP・リモート描画 | 未検証 | 試験用TCP受け手はRDP応答や認証を行わない。Windowsのローカル3389に既設リスナーがなく、Ubuntuにも既設のRDPサーバーを確認できなかった。実RDPセッションの継続・表示・入力配送、実機のIMEは次の検証項目。 |
| 以前のダイアログに描画面が付かない条件 | 記録済み・再現未確認 | Phase 3の別UID View収容、Host前面、元Runtimeの `APPLICATION` Dialogで `mViewVisibility=0x8`、`mHasSurface=false`、`NO_SURFACE`。フレームは元Activityの `[200,104][1480,824]` を親とし、幅864 px。後の追試では同様の背面配置でも `HAS_DRAWN` になったため、背面にあるだけでSurface未生成とは限らない。今回のRuntime前面モードの保存操作ではダイアログが描画された。 `NO_SURFACE` の決定的な発生条件は未確認。[Phase 3](phase3-integration.md)・[別Window追試](phase4-window-followup.md) |

## 実装の境界

HostのRDPコントローラが接続を保持し、Surface変更はFreeRDPの描画先を差し替える。JNIはSurface参照の交換を描画と同期し、復帰後の再描画を要求する。AndroidがHostプロセスを終了させた場合や、認証済みRDPでの再描画は別途検証する。[SurfaceHolder.Callback](https://developer.android.com/reference/android/view/SurfaceHolder.Callback#surfaceDestroyed(android.view.SurfaceHolder))

Inputカタログの試験では、Hostの私有ディレクトリへハッシュ照合済みの原本を初期配置した。Hostの通常UIから、署名保護のRuntime Activityへ読取専用の一時URIを渡す。Runtimeが配布原本のSHA-256を再照合して起動する。通常のカタログ画面・Runtime前面化・Host復帰と、DUMPで保護した検証操作はそれぞれ別経路。署名、別UID、ループバックだけでは内部Input専用TCPの認証を提供できないため、その通信境界は今回の実装と分けた。

試験IMEは標準のAndroid入力接続に1文字を送る専用実装。全画面編集で表示されたキーをタップした。未改変VNの試験データの外で文字を入力するための機能は含めていない。[InputMethodService](https://developer.android.com/reference/android/inputmethodservice/InputMethodService)

## 成果物

APKと証跡はチャットの成果物と `.git/foreground/`。 `foreground-host.apk` と `foreground-runtime.apk` は同じ試験署名でペアにする。 `foreground-host-diagnostic.apk` は同じHostアプリIDの追加診断版で、固定ループバックと描画先の破棄・復元を試すDUMP保護の操作を含む。通常試験のAPKを先に使う。IME検証用コードは `poc/foreground-integration/ime-probe/`。コードの再現はPhase 3、Phase 4、前面化の順にnative差分を適用し、 `Build-Foreground.ps1` でHostを組み立てる。RuntimeはPhase 4パッチ適用済みのNEXTVMへ `foreground-runtime.patch` を適用する。

実RDPの確認時は、管理下の試験サーバーと、証明書の名前・信頼関係が成立する接続設定を用意する。前面化前後のサーバー側セッション識別子、同一接続、復帰時の描画、入力イベントを照合する。従来TCPの受付は必要な試験時に利用者が明示的に有効化する。
