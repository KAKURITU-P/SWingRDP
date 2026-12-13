# RDPのバックグラウンド継続

v0.3.0ではHostプロセス内の `HostRuntime` がRDP接続を所有する。Activity停止時は内蔵Inputの押下を解放し、Surface破棄時にJNIへ空の描画先を渡す。FreeRDPの通信ループは描画先を参照せず、明示停止、通信エラー、プロセス終了などで終わる。Activity・Surfaceの停止処理から直接切断する経路は見つからなかった。

Android 16のA142に入っているv0.3.0の `ApplicationExitInfo` にHostの `LOW_MEMORY` 終了が1件あった。報告された切断と同じ時刻かは未照合。

- 利用者が開始した接続を非公開の `connectedDevice` Foreground Serviceで保持する。継続中の通知から接続画面へ戻るか、切断できる。接続終了後はサービスと通知を終了し、プロセス終了後の自動再認証は行わない。
- Activityの前面移行でSurfaceを再接続し、背面移行で描画先を外す。背面中はInputの押下・キューを解放し、端末内TCP接続やInputの選択を維持したまま配送を停止する。
- `SWingRdpLifecycle` はActivity・サービス・RDPの節目とプロセス内の接続番号を記録する。接続先、認証情報、証明書指紋は記録しない。
- Android 14以降の `connectedDevice` の宣言要件を満たすため `CHANGE_NETWORK_STATE` を宣言する。アプリからネットワーク状態を変更する処理は加えていない。通知許可を拒否した場合の表示範囲はOSの仕様に従う。 [AndroidのForeground Service型](https://developer.android.com/develop/background-work/services/fgs/service-types#connected-device)

## 独立試験用ThinkPadでの判定

1. `rdptest` で認証し、デスクトップ表示、キーとマウスの操作を確認する。パスワードは端末へ直接入力する。開発PCは接続先に使わない。
2. 別アプリへの切替を複数回行い、短時間・数分の背面滞在を試す。端末で `adb logcat -s SWingRdpLifecycle:I` を取り、PIDと接続番号が同じことを確認する。サーバーの `Get-NetTCPConnection -LocalPort 3389 -State Established` で同一のTCP四つ組と生成時刻を照合する。WindowsのログオンセッションIDは別に記録する。
3. 再認証なしの描画・入力復帰、背面中の入力停止と押下解放を確認する。回転・Activity再生成・Surface再生成・Input切替・ゲストダイアログを別ケースとして記録する。
4. 通知からの切断で接続・サービス・通知が終わることを確認する。実ネットワーク断とOSによるHost終了を個別に扱い、新しい接続の成功を元の接続維持に含めない。
