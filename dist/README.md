# Create: Train Controlling Systems 0.1.117

**[最新の配布JAR（0.1.117）をダウンロード](create-train-controlling-systems-0.1.117.jar)** · [SHA-256](SHA256SUMS) · [変更履歴](../CHANGELOG.md) · [文書案内](../docs/README.md)

SHA-256 `33f5c17798cb8058e2b6dd46e4ec5c81ea904de8fde1ec785e022a06f4fb1cd6`

クライアントとサーバーの両方に同じ版を入れ、旧CTCS JARをmodsから取り除いてください。CTCSは [Create: Frontier Science](https://github.com/Chemi-Create-Team/Create-Frontier-Science)（CFS）のアドオンなので、CFSも必要です（CFSの導入は[CFSの配布案内](https://github.com/Chemi-Create-Team/Create-Frontier-Science/blob/main/dist/README.md)）。

## 対応環境

| 項目 | 版 |
| --- | --- |
| Java | 21 |
| Minecraft | 1.21.1 |
| NeoForge | 21.1.249以降 |

依存MODの版はすべて「その版以降」で、上限はありません。

## 必須MOD

無いとCTCSは起動しません。

| MOD | 版 | 用途 |
| --- | --- | --- |
| Create | 6.0.10以降 | 列車・線路・駅 |
| Create: Frontier Science（CFS） | 1.0.42以降 | 共通制御コンピュータ、液晶ディスプレイボード、画面基盤、パワー半導体・液晶モジュールなどの材料 |
| Create: Refinery 'n' Reactors（RnR） | 0.52.99以降（CFS 1.0.42の前提） | 材料と流体 |
| Create: Electro Energetics（CEE） | 1.21.1-1.1.4以降 | 架線・パンタグラフ・電動機・蓄電池・変圧器 |
| Create Diesel Generators | 1.21.1-1.3.15以降 | 床下ディーゼルエンジンの燃料と音 |
| Create Railways Navigator | 1.21.1-beta-0.10.0-C6以降 | 列車用LCDと運行管理が使う路線・種別・行先・発車案内 |
| DragonLib | Navigatorの依存（検証版 1.21.1-beta-3.0.28） | Navigatorの前提 |

## 任意連携

無くてもCTCSは起動し、それぞれの連携だけが無効になります。

| MOD | 版 | 使用機能 |
| --- | --- | --- |
| Create: Media Systems（CMS） | 1.7.1以降 | 入れなくても放送は使えます（音声の配信・つなぎ再生・音声合成はCTCSに内蔵）。入れても並べて動きます |
| Create: Steam 'n' Rails | 0.2.1以降 | 給電用モノレール線路と、その進捗 |
| Sable | 検証版 2.0.6 | 船体の質量を編成の重量に含める |
| FramedBlocks・Copycats+ | 任意の版 | 貼付素材の重量と、床下機器の天板 |
| Create Train Physics | 任意の版 | 入れると列車の動きはそちらが受け持ち、CTCSの牽引は止まる（床下機器は使える） |

CTCSを前提とするアドオンに [Create Real Train](https://github.com/hayabusa255/CreateRealTrain)（0.4.5以降。CTCS 0.1.90以降、CMS 1.7.0以降、CFS 1.0.19以降が必要）があります。
