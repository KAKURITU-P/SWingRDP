# Phase 1の再現基準

WSA Android 13（API 33）で取得した成功状態を固定した。NEXTVMの基準コミットは f581a6642596db396a6fe606addd735979403b6b。既存の検証記録と再現用パッチを参照する。

- [検証記録と再現コマンド](nextvm-poc-wsa.md)
- [Phase 1検証パッチ](../poc/nextvm-wsa.patch)
- 同一ウィンドウで567×651 px（27:31）のVN表示、設定の開閉とドラッグによるスクロール、TCPのhello・Enter・マウス移動を確認済み。
- 公式VN v1.0.1 SHA-256 `02a0a78f30f2b2ebed90913ec85fa8f5e31ef49d029d741d9ae3efd942fe7c2b`
- Phase 1パッチ SHA-256 `94a2acf927ff19b8eb462e0faa3ea8129ce3a5bdcd1082e0b0735628dacf7798`
- 検証APK SHA-256 `f5b1b455dd201a10cf96c2925e2b5f7cf8dbad2bee8c3f612614c3ac326615d0`

ローカルの `.git/baselines/phase1-vn-1.0.1/` に検証APK、公式VN、記録、パッチ、描画キャプチャ、入力ログとSHA256SUMSを保存。Phase 2は別の作業コピーと異なるAndroidアプリIDで検証する。実機入力、他のInput、RDP実接続の成功はこの基準点に含まれない。
