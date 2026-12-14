# W2IN 内部 Input Transport

W2IN Runtime Core の型付き入力を、TCP・JSON を介さず SWingRDP Host の `InputDispatcher` へ渡す実装の記録。対象は `app/src/main/kotlin/dev/swingrdp/w2in/InternalInputTransport.kt` と `app/src/main/java/dev/swingrdp/integration/InputDispatcher.java`。

## 構成

```text
.w2in Web コンテンツ
  → W2inSession（権限・押下台帳・レート制限）
  → InternalInputTransport（W2IN InputTransport 実装）
  → InputDispatcher.Source（単一所有者）
  → InputDispatcher.Sink（RdpController.NativeSink）
  → FreeRDP

内蔵 Trackpad ────────────────┘
Legacy TCP（127.0.0.1:3390）──┘
```

W2IN の入力は TCP にも JSON にも再変換しない。`DisplayConfig` は Transport の Listener 経由で Core が扱い、ホスト側のプロファイルや RDP 資格情報は Transport に渡さない。

## イベント対応

| W2IN `InputEvent` | Host の呼び出し | 備考 |
| --- | --- | --- |
| `Key(scancode, down, extended)` | `Source.key(scancode, down, extended, 0)` | Set-1 と extended。修飾キーは W2IN が明示的な down/up として送るため `mask` は 0 |
| `Text(codePoint)` | `Source.unicode(codePoint)` | BMP のみ。surrogate は Core と Dispatcher の両方が拒否 |
| `PointerMove(dx, dy)` | `Source.move(dx, dy)` | 倍率変換しない |
| `PointerButtonEvent(button, down)` | `Source.button(1 or 2, down)` | `left` → 1、`right` → 2 |
| `PointerClick(button)` | `Source.tap(1 or 2)` | 既に押下中のボタンは拒否 |
| `Wheel(dx, dy)` | `Source.wheel(dx, dy)` | RDP Sink が ±2400 に制限 |
| `DisplayTouch(enabled)` | Host が提供する制御関数 | 未提供なら明示的に拒否（成功扱いしない） |
| `Disconnect` | Transport のみ停止 | RDP セッションは終了しない |

## 受理結果の意味

`InputTransport.send()` の真偽は次の段階を区別する。

| 段階 | 結果 |
| --- | --- |
| W2IN Runtime による要求の受理 | `W2inSession` が権限・台帳・レートを検証 |
| Host `InputDispatcher` による受理 | `Source` の各メソッドが `boolean` を返す |
| 入力配送の拒否 | 所有権なし・非対話・押下中でない解放などは `false` |
| 最終 RDP 接続先での実行 | 観測できない。`true` は Sink 呼び出しまでで、リモート実行を保証しない |

`send()` が `false` を返すと `W2inSession` は押下台帳を巻き戻し、`NOT_CONNECTED` として扱う。無効な所有権で入力を成功扱いにしないための連携を JVM 試験で確認している。

## 所有権とライフサイクル

- `InputDispatcher` は同時に一つの `Source` だけを所有者とする。内蔵 Trackpad、Legacy TCP、W2IN は同じ規則を使う。
- `Ownership.WAIT` は他の所有者がいれば奪わない。Legacy TCP と同じ。`Ownership.TAKE_OVER` は Host UI が W2IN を明示的に選んだ場合だけ使い、旧所有者の保持入力を解放してから交代する。
- W2IN が所有中は Legacy TCP の `tryAcquire()` が失敗するため、外部クライアントが無条件に所有権を奪うことはない。
- `InputDispatcher.Source.ownsInput()` は所有者かどうか、`isActive()` は所有者かつ対話中かつ RDP Sink があるかを表す。バックグラウンド化や RDP 切断で一時的に非対話になっても所有権は放棄せず、Transport の状態は `CONNECTED` のまま該当イベントだけを `false` で拒否する。所有権を失った場合だけ `DISCONNECTED` を通知する。
- 所有権を失った場合や Transport を停止した場合は、保持キー・ボタンを旧 Sink へ解放してから状態を `DISCONNECTED` にする。W2IN 側の台帳は Transport 状態通知で破棄され、旧世代の押下を再送しない。
- RDP の `setSink()` は保持入力を旧 Sink へ解放するが、Input の所有者は変更しない。Input 切替だけで RDP セッションを切断・再認証しない方針に対応する。
- Transport の `ownershipGeneration` は停止・再開始ごとに進む。非同期の Host API 結果は開始時の世代と照合し、古い結果を新しいセッションへ持ち込まない。

## ポインター倍率

W2IN Core と Legacy TCP Adapter は相対移動量を変換しない。`InternalInputTransport` も変換しない。SWingRDP の倍率適用は `RdpController.NativeSink.move()` の一箇所だけとし、W2IN・Legacy TCP・内蔵 Trackpad が同じ経路を通る。内蔵 Trackpad の `sensitivity` は入力デバイス側の利用者設定であり、W2IN 側の補正係数を変更して合わせることはしない。

## ビルドと試験

W2IN Core は `settings.gradle.kts` の `includeBuild("third-party/w2in")` で固定ソースを参照する。Host の JVM 試験は `app/src/test-jvm/` に置き、Android の依存しない範囲で実行する。

```bash
# 独立 Core（JDK 17・Gradle 8.7）
gradle -p third-party/w2in :runtime-core:assemble :runtime-core:test

# 製品ビルド経由（Gradle 8.9・Android SDK が必要）
./gradlew :w2in:runtime-core:test :host:testDebugUnitTest

# Host APK
./gradlew :host:assembleDebug
```

2026-12-15 の実行結果（W2IN `2b0fed6`）:

| 対象 | 結果 |
| --- | --- |
| W2IN Core（独立 Gradle 8.7） | 70 テスト成功 |
| W2IN Core（製品 composite build） | 70 テスト成功 |
| `InternalInputTransportTest` | 15 テスト成功 |
| `W2inPackageStoreTest` | 9 テスト成功 |
| `:host:assembleDebug` | 成功 |

数値は固定コミット `de9ecd2` のスナップショットに対する記録。上流更新時は再実行する。

## 未検証・残件

- WSA・物理 Android 端末での WebView → W2IN Runtime → Transport の実行。
- 認証済み RDP 接続先でのキー・ポインター・保持入力の実配送。JVM の偽 Sink は最終実行を証明しない。
- `DisplayTouch` の Host 側制御（Input ペインの設定との接続）。
- 管理画面表示、Input 切替、IME、Back、回転・Activity 再生成、Fold とのライフサイクル連携。
- RDP 再接続と W2IN 世代の同時更新時の順序保証。
