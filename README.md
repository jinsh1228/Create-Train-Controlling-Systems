<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/images/logo-white.png">
    <img src="docs/images/logo.png" alt="Create: Train Controlling Systems" width="420">
  </picture>
</p>

# Create: Train Controlling Systems

Createの列車に、電車らしい動力・運転・保安・案内・運行管理を加えるMODです。床下機器で走る列車、CEEの架線から受ける電力、VVVFの音、マスコンと運転HUD、ATSと速度制限標識、列車用LCDの車内案内と発車標、共通制御コンピュータで動かす運行管理を扱います。

Create: Train Controlling Systems（CTCS）は [Create: Frontier Science](https://github.com/Chemi-Create-Team/Create-Frontier-Science)（CFS）のアドオンです。鉄道の機能はCFS 0.24.0でCFSからこのMODへ移しました。

- [配布案内](dist/README.md)：最新JAR（0.1.116）のダウンロードと必要なMOD。クライアントとサーバーの両方に入れる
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
| 路線の監視・間隔調整・遠隔停止 | [運行管理コンピュータ](docs/railway-line-control.md) |
| 種別・区間別の本数・単線・待避・折返し・直通 | [物理路線・種別・区間別運行](docs/railway-service-operation.md) |
| Steam 'n' Railsのモノレールの運行管理と給電 | [モノレール](docs/railway-monorail.md) |
| 列車用LCD・駅の発車標・駅名標 | [駅名標](docs/train-lcd.md#駅名標) · [列車用LCD](docs/train-lcd.md) · [駅の発車標](docs/train-lcd/departure-boards.md) |

全文書の一覧は[文書案内](docs/README.md)にあります。

## 依存MOD

必須・任意のMODと版は[配布案内](dist/README.md#必須mod)にあります。CFS（1.0.42以降）・Create・CEE・Create Diesel Generators・Create Railways Navigatorが必須です。

## CFSの旧版から移るとき

CFS 0.23.x以前で作ったワールドは、CFS 0.24.0とCTCSを一緒に入れて開きます。CFS時代の鉄道ブロック・アイテム・音・電線・線路上の速度制限点・同梱画面のIDは、CTCSが新しいIDへ読み替えます。編成の組立データ・駅名の表記・列車用LCDの画面などのサーバー保存データは、CFS時代と同じ名前のまま引き継ぎます。

## ビルド

隣に `Create-Frontier-Science` と `Create-Plant`（RnR）を置いて、複合ビルドで作ります。

```bash
./gradlew build
./gradlew runGameTestServer
npm ci && npm run build:mod   # 同梱画面（web/）を src/main/resources へ書き出す
python3 tools/lang.py         # 言語ファイルを生成する
```

場所が違うときは `-PfrontierDir=<CFSのパス>`、`-PcreatePlantDir=<RnRのパス>` で指定します。
