# HostとInput Runtimeの統合ビルド

> v1.0.0 以降の製品は Host 単一 APK で、W2IN Runtime は Host 内にある。この文書は旧 NEXTVM Input Runtime 時代の記録。旧ソースは `input-runtime/` と保全ブランチにあり、製品ビルドには含まれない。現行手順は [HANDOFF](HANDOFF.md) を参照。

ルートのGradle 8.9でHostを `:host`、NEXTVM由来のRuntimeを `input-runtime` のコンポジットビルドとして扱う。配布単位はHostとRuntimeの2 APKで、アプリIDとUID境界は別のまま。`input-runtime/SOURCE-PROVENANCE.md` に取り込み元、変更、除外したモジュールと非SDK依存を記録した。

1. JDK 17、SDK 35、Build Tools 34.0.0を用意し、ルートで `./gradlew assembleInputRuntime` を実行する。RuntimeのRelease出力は `input-runtime/app/build/outputs/apk/release/` にできる。
2. `release-tools/Sign-ReleasePair.ps1` のRuntimeモードで既存の署名系譜を使って署名する。署名鍵とパスワードはリポジトリ外で管理する。
3. `release-tools/Build-Apk.ps1` に署名済みRuntimeと既存FreeRDP資産を渡す。同スクリプトが署名、アプリID、版を検証し、RuntimeのSHA-256をHostに組み込んでルートの `:host:assembleRelease` を実行する。手順の詳細はREADMEを参照。
4. 同じスクリプトのPairモードで、整列済みのHostと署名済みRuntimeを照合・署名し、`SWingRDP.apk`、`SWingRDP.InputRuntime.apk`、`SHA256SUMS` を揃える。

旧パッチと既存の証跡はv0.3.0以前の再現用に保全している。製品Runtimeは `input-runtime/` で直接変更できる。通常のReleaseビルドはこれらのパッチを適用しない。実機への上書きには既存署名系譜が必要で、開発用のコンパイル確認には旧版のビルド資産を使う場合がある。旧版ハッシュを含む未署名Hostは配布候補に含めない。
