# Create: Train Controlling Systems

Createの列車に、電車らしい動力・運転・保安・案内・運行管理を加えるMODです。床下機器で走る列車、CEEの架線から受ける電力、VVVFの音、マスコンと運転HUD、ATSと速度制限標識、列車用LCDの車内案内と発車標、共通制御コンピュータで動かす運行管理を扱います。

Create: Train Controlling Systems（CTCS）は [Create: Frontier Science](https://github.com/Chemi-Create-Team/Create-Frontier-Science)（CFS）のアドオンです。鉄道の機能はCFS 0.24.0でCFSからこのMODへ移しました。

- [文書案内](docs/README.md)：機能別の操作・製法・設定値
- [変更履歴](CHANGELOG.md)
- [開発規約](AGENTS.md) · [デザイン指針](DESIGN.md)

## 対応環境

| 項目 | 版 |
| --- | --- |
| Minecraft | 1.21.1 |
| NeoForge | 21.1.249以降 |
| Create | 6.0.10 |

## 依存MOD

| MOD | 種類 | 用途 |
| --- | --- | --- |
| Create: Frontier Science | 必須（0.24.0以降） | 共通制御コンピュータ、液晶ディスプレイボード、画面基盤、パワー半導体・液晶モジュールなどの材料 |
| Create: Refinery 'n' Reactors | 必須（CFSの前提） | 材料と流体 |
| Create: Electro-Energetics（CEE） | 必須 | 架線・パンタグラフ・電動機・蓄電池・変圧器 |
| Create Diesel Generators | 必須 | 床下ディーゼルエンジンの燃料と音 |
| Create Railways Navigator・DragonLib | 必須 | 列車用LCDと運行管理が使う路線・種別・行先・発車案内 |
| Create: Steam 'n' Rails | 任意 | 給電用モノレール線路と、その進捗 |
| Sable | 任意 | 船体の質量を編成の重量に含める |
| FramedBlocks・Copycats+ | 任意 | 貼付素材の重量と、床下機器の天板 |

任意のMODが無くてもCTCSは起動し、それぞれの連携だけが無効になります。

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
