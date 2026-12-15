<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/images/logo-white.png">
    <img src="docs/images/logo.png" alt="Create: Train Controlling Systems" width="420">
  </picture>
</p>

# Create: Train Controlling Systems

Createの列車に、電車らしい動力・運転・保安・案内・運行管理を加えるMODです。床下機器で走る列車、CEEの架線から受ける電力、VVVFの音、マスコンと運転HUD、ATSと速度制限標識、列車用LCDの車内案内と発車標、共通制御コンピュータで動かす運行管理を扱います。

Create: Train Controlling Systems（CTCS）は [Create: Frontier Science](https://github.com/Chemi-Create-Team/Create-Frontier-Science)（CFS）のアドオンです。鉄道の機能はCFS 0.24.0でCFSからこのMODへ移しました。

- [配布JAR（GitHub Releases）](https://github.com/jinsh1228/Create-Train-Controlling-Systems/releases)：最新版は0.1.42。クライアントとサーバーの両方に入れる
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
| 列車用LCD・駅の発車標 | [列車用LCD](docs/train-lcd.md) · [駅の発車標](docs/train-lcd/departure-boards.md) |

全文書の一覧は[文書案内](docs/README.md)にあります。

## 依存MOD

### 必須

無いとCTCSは起動しません。

| MOD | 版 | 用途 |
| --- | --- | --- |
| Create | 6.0.10以降 | 列車・線路・駅 |
| Create: Frontier Science（CFS） | 1.0.20以降 | 共通制御コンピュータ、液晶ディスプレイボード、画面基盤、パワー半導体・液晶モジュールなどの材料 |
| Create: Refinery 'n' Reactors（RnR） | 0.46.1以降（CFSの前提） | 材料と流体 |
| Create: Electro Energetics（CEE） | 1.21.1-1.1.4以降 | 架線・パンタグラフ・電動機・蓄電池・変圧器 |
| Create Diesel Generators | 1.21.1-1.3.15以降 | 床下ディーゼルエンジンの燃料と音 |
| Create Railways Navigator | 1.21.1-beta-0.10.0-C6以降 | 列車用LCDと運行管理が使う路線・種別・行先・発車案内 |
| DragonLib | Navigatorの依存（検証版 1.21.1-beta-3.0.28） | Navigatorの前提 |

### 任意

無くてもCTCSは起動し、それぞれの連携だけが無効になります。

| MOD | 版 | 使用機能 |
| --- | --- | --- |
| Create: Media Systems（CMS） | 1.7.0以降 | 入れなくても放送は使えます（音声の配信・つなぎ再生・音声合成はCTCSに内蔵）。入れても並べて動きます |
| Create: Steam 'n' Rails | 0.2.1以降 | 給電用モノレール線路と、その進捗 |
| Sable | 検証版 2.0.6 | 船体の質量を編成の重量に含める |
| FramedBlocks・Copycats+ | 任意の版 | 貼付素材の重量と、床下機器の天板 |
| Create Train Physics | 任意の版 | 入れると列車の動きはそちらが受け持ち、CTCSの牽引は止まる（床下機器は使える） |

CTCSを前提とするアドオンに [Create Real Train](https://github.com/hayabusa255/CreateRealTrain)（0.4.5以降。CTCS 0.1.40以降、CMS 1.7.0以降、CFS 1.0.19以降が必要）があります。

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
