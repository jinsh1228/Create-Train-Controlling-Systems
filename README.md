<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/images/logo-white.png">
    <img src="docs/images/logo.png" alt="Create: Real Trains" width="420">
  </picture>
</p>

# Create: Real Trains

Createの列車に、電車らしい動力・運転・保安・案内・運行管理を加えるMODです。床下機器で走る列車、CEEの架線から受ける電力、VVVFの音、マスコンと運転HUD、ATSと速度制限標識、列車用LCDの車内案内と発車標、共通制御コンピュータで動かす運行管理を扱います。

動力の機器は後から載せられます。何も載せていない列車はCreate標準の動きのまま運転でき、電気か軽油を供給した列車だけが、[専用の運転HUD・車内の案内表示・車内放送](docs/train-traction.md#動力がある列車とない列車)を使えます。

必須の前提はCreateとCreate: Electro Energetics（CEE）だけです。材料は、CRTが追加するシリコン鉱石とCreateの工程で作れます。

- [配布案内](dist/README.md)：最新JAR（0.2.3）のダウンロードと必要なMOD。クライアントとサーバーの両方に入れる
- [文書案内](docs/README.md)：機能別の操作・製法・設定値
- [変更履歴](CHANGELOG.md)
- [開発規約](AGENTS.md) · [デザイン指針](DESIGN.md)

## 対応環境

| 項目 | 版 |
| --- | --- |
| Minecraft | 1.21.1 |
| NeoForge | 21.1.249以降 |
| Create | 6.0.10以降 |

依存MODの版はすべて「その版以降」で、上限はありません。

## 機能の概要

| 機能 | 文書 |
| --- | --- |
| 床下のディーゼル・VVVF・電動機・燃料タンク | [列車の動力](docs/train-traction.md) |
| 加減速・高性能架線・VVVFの音色の選択 | [列車性能と架線](docs/railway-performance.md) |
| 編成の重量・組立時の性能保存・共通給電 | [重量と共通給電](docs/train-mass-and-grid.md) |
| CEEの給電・電圧降下・沿線変電所 | [給電ガイド](docs/railway-power-guide.md) |
| 床下蓄電池・列車モニター・回生ブレーキ | [蓄電池と計器](docs/train-battery-and-monitor.md) |
| マスコン・運転HUD・ドア・TASC・ZUIKI | [運転操作](docs/mascon.md) |
| ATS・速度制限標識 | [速度制限標識とATS](docs/train-protection.md) |
| 空気ブレーキ・コンプレッサー・ブレーキ緩解音 | [床下コンプレッサー](docs/train-air-brake.md) |
| VVVF・走行音・線路脇で聞く走行音 | [音響仕様](docs/train-vvvf-synthesis.md) |
| 接近・発車メロディ、放送、車内放送、列車検知器 | [放送と検知器](docs/train-announcements.md) |
| シリコン鉱石・電子部品の作り方 | [シリコンと電子部品](docs/materials.md) |
| サーバーラック・マイクロコンピュータ・情報接続ツール | [共通制御コンピュータ](docs/control-computer.md) |
| 据置の液晶・画像と動画の再生 | [液晶ディスプレイボード](docs/lcd-display-board.md) |
| 路線の監視・間隔調整・遠隔停止 | [運行管理コンピュータ](docs/railway-line-control.md) |
| 種別・区間別の本数・単線・待避・折返し・直通 | [物理路線・種別・区間別運行](docs/railway-service-operation.md) |
| Steam 'n' Railsのモノレールの運行管理と給電 | [モノレール](docs/railway-monorail.md) |
| 列車用LCD・駅の発車標・駅名標 | [駅名標](docs/train-lcd.md#駅名標) · [列車用LCD](docs/train-lcd.md) · [駅の発車標](docs/train-lcd/departure-boards.md) |

全文書の一覧は[文書案内](docs/README.md)にあります。

## 依存MOD

| MOD | 必要か | 無いときに使えない機能 |
| --- | --- | --- |
| Create、Create: Electro Energetics（CEE） | 必須 | — |
| Create Railways Navigatorと前提のDragonLib | 任意 | 運行管理（在線モニタ・運行操作盤）。列車用LCDと放送はCreateの時刻表から情報を取る |
| Create: Media Systems（CMS） | 任意 | 鉄道用・ホーム用スピーカーのレシピ、液晶での画像・動画の再生 |
| Create Diesel Generators（CDG） | 任意 | 軽油と専用のエンジン音。床下ディーゼルのレシピは蒸気機関を使うものに替わる |

版とそのほかの任意連携は[配布案内](dist/README.md#必須mod)にあります。

## 以前の版から移るとき

### MOD名とIDの変更（0.2.3）

0.2.2までの名前はCreate: Train Controlling Systems（CTCS）、IDは `create_train_controlling_systems` でした。旧版のJARを `mods` から取り除き、新しいJARを入れてワールドを開くと、ブロック・アイテム・列車・時刻表・画面を新しいIDへ読み替えます。サーバーとクライアントは同時に入れ替えてください。

- 設定ファイルとワールドの保存データは、以前の名前のファイルを引き続き使います。列車用LCDのプリセットとマスコンのキー割り当ては、新しい名前へ写します。放送用音源フォルダは、以前のフォルダーがあればそのまま使います。
- リソースパックやデータパックで `create_train_controlling_systems` のアセット・タグ・レシピを置き換えている場合は、フォルダーとタグの名前を `create_real_trains` へ変えてください。
- 旧IDを必須MODに指定しているアドオンは、アドオン側の対応が必要です。
- CTCSの進捗とレシピ帳の記録は引き継がず、取り直しになります。

### CFSとRnRを外すとき

0.2.1以前で前提だったCreate: Frontier Science（CFS）とCreate: Refinery 'n' Reactors（RnR）は不要になりました。

- CRTだけのためにCFSを入れていたワールドは、CFSとRnRを外して開きます。CFSのサーバーラック・液晶・部品は、[CRTの同じ機器](docs/control-computer.md#以前の版からの移行)として読み込みます。CFSのほかの設備はワールドから消えるので、先にバックアップを取ってください。
- CFSを使い続けるワールドでは、両方を入れられます。このとき、CFSの機器はCFSのものとして残ります。
- CFS 0.23.x以前の鉄道ブロックや編成のデータも、これまでどおり読み替えて引き継ぎます。

## ビルド

このリポジトリだけでビルドできます。

```bash
./gradlew build
./gradlew runGameTestServer
npm ci && npm run build:mod   # 同梱画面（web/）を src/main/resources へ書き出す
python3 tools/lang.py         # 言語ファイルを生成する
```
