# 文書用スクリーンショットの撮り方

GitHubの文書に載せるスクリーンショットは、実際のゲーム（開発用クライアント、1280×720）で撮ります。撮影手順は `docs/shots/*.json` に残し、表示や描画が変わったときに同じ手順で撮り直します。

```bash
./gradlew runClient -PdocShots=docs/shots/train-lcd.json
```

設定ファイルの書き方はCFSの[文書用スクリーンショットの撮り方](https://github.com/Chemi-Create-Team/Create-Frontier-Science/blob/main/docs/screenshots.md)と同じです（CFSの撮影処理を使います）。保存済みワールドで撮るときは `"world"` にワールド名を書き、別のゲームフォルダーのワールドなら `-PdocShotsDir=run-koya-client` のように指定します。

専用の撮影フラグもあります。

- `-PlcdCheck`：列車用LCDの画面・設計画面・案内設定（`screenshots/train-lcd-*.png`）。`-PlcdCheckScreen=<画面ID>` で列車の画面を選びます。
- `-PdispatchBoardCheck`：運行管理の在線モニタ・運行操作盤とPonder（`screenshots/dispatch-*.png`）。
- `-PhudCheck`：マスコンのHUD（`screenshots/mascon-hud-*.png`）。
- `-PstationNamesCheck`：駅名の設定。
- `-PdispatchTestWorldShot`：運行管理の試験ワールド（`-PdispatchTestWorld` で作ったワールド）。
- `-PkoyaShots=<shots.json>`：高野線の試験ワールド（`-PkoyaWorld`）。

LED発車標の字形はクライアントでMinecraftのリソースを読み込むため、実ゲームで撮影します。見本のダイヤには開発プレビューと共通のデータを使います。通常のゲームでは撮影用のデータを読みません。

```sh
node docs/shots/led-boards.mjs > /tmp/led.json
./gradlew runClient -PdocShots=/tmp/led.json
python3 tools/doc_shots.py /tmp/led.json
```

南海風大型発車標は、先頭の列車が発車間近の状態を実ゲームで連続撮影します。描画時刻により点滅の位相は変わります。`run/screenshots/nankai-concourse-*.png` から先頭行の点灯・消灯を各1枚選び、`docs/train-lcd/images/` にそれぞれ `nankai-concourse.png`、`nankai-concourse-off.png` として保存します。

```sh
node docs/shots/nankai-concourse.mjs > /tmp/nankai.json
./gradlew runClient -PdocShots=/tmp/nankai.json
```

液晶式の発車標の見本はWebプレビューでも作れます。

## 文書への反映（`tools/doc_shots.py`）

撮影設定の各場面に `"output": "docs/images/x.png"` を書くと、`python3 tools/doc_shots.py docs/shots/<file>.json` が `run/screenshots/<name>.png` をその場所へ写します。`"crop": [x, y, 幅, 高さ]` で切り抜き、`"width"` で縮小し、拡張子が `.jpg` なら品質90で保存します。撮影と反映の設定を同じファイルに残すので、同じ手順で撮り直せます。

### WESTビジョン風の直通運転

米原で路線色が切り替わる見本の列車データを使い、左右の壁面の表示を実ゲームで撮影します。

```sh
node docs/shots/west-through.mjs > /tmp/west-through.json
./gradlew runClient -PdocShots=/tmp/west-through.json
python3 tools/doc_shots.py /tmp/west-through.json
```
