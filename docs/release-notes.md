# Release Notesの作成とUTF-8検証

Release NotesはUTF-8のMarkdownファイルとして作成し、公開前に検証してから
GitHubへ登録します。本文の文字化けを避けるため、日本語をシェルのインライン
文字列へ直接埋め込まないでください。

## 1. Markdownファイルを作成

例: `build/release-notes/<tag>.md`

- UTF-8（BOMなし）
- Markdownの見出し・箇条書き・コードフェンス
- 日本語と英語を併記する場合は、それぞれの節を分ける
- 改行はLF

## 2. 公開前に検証

```powershell
.\release-tools\Verify-ReleaseNotes.ps1 -Path build\release-notes\vX.Y.Z.md
```

複数ファイルはカンマ区切り、またはPowerShellの配列で渡せます。

```powershell
.\release-tools\Verify-ReleaseNotes.ps1 -Path a.md,b.md
```

スクリプトは次を検査します。

- 厳密なUTF-8として読めること
- BOMがないこと（`-AllowBom` で許可可能）
- Unicode置換文字 `U+FFFD` がないこと
- PowerShellオブジェクトのシリアライズ文字列（`{"value" =>`、`PSPath` など）が
  混入していないこと
- 既知の文字化けパターンがないこと
- `???` のような疑問符の連続がないこと（`-MaxQuestionRun 0` で無効化、
  数値で長さを変更可能）
- Markdownのコードフェンスが閉じていること
- 見出しがあること（`-SkipHeadingCheck` で省略可能）
- `-ExtraPattern` で指定したプロジェクト固有の禁止パターンがないこと

`-Json` を付けると、CI向けのJSON配列を出力します。

このスクリプトはSWingRDP固有のクラスやパスに依存しません。WingRDPなどの
他プロジェクトへコピーして同じ手順を採用できます。他リポジトリを直接変更する
必要はありません。

失敗した場合は公開しないでください。

## 3. GitHubへ登録

GitHub CLIを使う場合は、原則として `--notes-file` を使います。

```powershell
gh release create vX.Y.Z .\build\release-notes\vX.Y.Z.md `
  --title "SWingRDP vX.Y.Z" --prerelease
```

既存Releaseの本文だけを直す場合:

```powershell
gh release edit vX.Y.Z --notes-file .\build\release-notes\vX.Y.Z.md
```

GitHub REST APIを使う場合は、ファイルをUTF-8として読み、JSONをUTF-8の
リクエストボディで送ります。

```powershell
$utf8 = New-Object System.Text.UTF8Encoding($false)
$text = [IO.File]::ReadAllText((Resolve-Path $path), $utf8)
$payload = @{ body = $text } | ConvertTo-Json -Depth 4
$bytes = $utf8.GetBytes($payload)
Invoke-RestMethod -Method Patch -Uri $releaseApiUrl `
  -Headers $headers -ContentType 'application/json; charset=utf-8' -Body $bytes
```

`gh api` やシェルのヒアドキュメントへ日本語を直接埋め込む方法は、端末や
シェルの文字コードに依存するため避けてください。

## 4. 公開後に再取得して照合

GitHub APIからRelease本文を取得し、公開したMarkdownファイルと比較します。

- 本文がファイルと完全一致すること
- `U+FFFD`、`{"value" =>`、`???` の連続がないこと
- 日本語見出しが残っていること
- タグ、Release名、Draft／Pre-release属性、公開日時が変わっていないこと
- 添付APKの名前・サイズ・SHA-256 digestが変わっていないこと

既存Releaseの本文だけを修正する場合、タグ、APK、署名、ハッシュ、公開日時、
Pre-release属性は変更してはいけません。

## 5. 既存Releaseの監査

全Releaseの本文をUTF-8ファイルへ保存し、次を確認します。

```powershell
$releases = Invoke-RestMethod -Uri $releaseListApi -Headers $headers
foreach ($r in $releases) {
  [IO.File]::WriteAllText("build\release-audit\$($r.tag_name).md", $r.body,
    (New-Object System.Text.UTF8Encoding($false)))
  .\release-tools\Verify-ReleaseNotes.ps1 -Path "build\release-audit\$($r.tag_name).md"
}
```

## 6. 2026-12-15 の監査記録

対象は KAKURITU-P/SWingRDP の全Releaseです。4件を修正しました。

| Release | 原因 | 復元の根拠 |
| --- | --- | --- |
| `v1.0.0-beta.1` | PowerShellオブジェクトの文字列表現が本文に保存され、日本語も文字化け | タグ `v1.0.0-beta.1` の `docs/release-v1.0.0-beta.1.md`（現在のファイルと完全一致） |
| `v1.1.0` | 日本語部分が `?` に置換 | 同じReleaseの正常な英語版と当時の作業記録 |
| `v1.1.1` | 日本語部分が `?` に置換 | 同上 |
| `v1.1.2` | 日本語部分が `?` に置換 | 同上 |

修正はRelease本文のみです。各Releaseのタグ、Release名、Pre-release属性、
公開日時、添付APKのdigestが不変であることをAPIで確認しました。
