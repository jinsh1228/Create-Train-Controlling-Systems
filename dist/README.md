# Create: Real Trains 0.2.3

**[最新の配布JAR（0.2.3）をダウンロード](create-real-trains-0.2.3.jar)** · [SHA-256](SHA256SUMS) · [変更履歴](../CHANGELOG.md) · [文書案内](../docs/README.md)

SHA-256 `83e01725c4be82503edd67ffcce4c3fb16e7c626ffb18fcf463ea9ec7525e6ff`

クライアントとサーバーの両方に同じ版を入れ、旧版（`create-train-controlling-systems-*.jar` を含む）のJARをmodsから取り除いてください。0.2.2から、Create: Frontier Science（CFS）とCreate: Refinery 'n' Reactors（RnR）は不要です。以前の版から移るときは[移行の説明](../README.md#以前の版から移るとき)を参照してください。

## 対応環境

| 項目 | 版 |
| --- | --- |
| Java | 21 |
| Minecraft | 1.21.1 |
| NeoForge | 21.1.249以降 |

依存MODの版はすべて「その版以降」で、上限はありません。

## 必須MOD

無いとCRTは起動しません。

| MOD | 版 | 用途 |
| --- | --- | --- |
| Create | 6.0.10以降 | 列車・線路・駅、部品の加工 |
| Create: Electro Energetics（CEE） | 1.21.1-1.1.4以降 | 架線・パンタグラフ・電動機・蓄電池・変圧器 |

## 任意連携

無くてもCRTは起動し、それぞれの連携だけが無効になります。

| MOD | 版 | 使用機能 |
| --- | --- | --- |
| Create Railways Navigator | 1.21.1-beta-0.10.0-C6以降 | 運行管理（在線モニタ・運行操作盤）に必要。列車用LCDと放送も、路線・種別・発車案内をここから取る（無いときはCreateの時刻表） |
| DragonLib | Navigatorの依存（検証版 1.21.1-beta-3.0.28） | Navigatorの前提 |
| Create: Media Systems（CMS） | 1.7.1以降 | 鉄道用・ホーム用スピーカーの材料、液晶の画像ビューアと動画プレーヤー |
| Create Diesel Generators（CDG） | 1.21.1-1.3.15以降 | 軽油、床下ディーゼルエンジンの材料と専用の音 |
| Create: Steam 'n' Rails | 0.2.1以降 | 給電用モノレール線路と、その進捗 |
| Sable | 検証版 2.0.6 | 船体の質量を編成の重量に含める |
| FramedBlocks・Copycats+ | 任意の版 | 貼付素材の重量と、床下機器の天板 |
| Create Train Physics | 任意の版 | 入れると列車の動きはそちらが受け持ち、CRTの牽引は止まる（床下機器は使える） |

CRTを前提とするアドオンに [Create Real Train](https://github.com/hayabusa255/CreateRealTrain) があり、今後CRTへ統合する予定です。現在の公開版（0.4.5以降）は旧ID `create_train_controlling_systems` とCFSを必須にしているため、CRT 0.2.3とは一緒に起動できません。
