<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/images/logo-white.png">
    <img src="docs/images/logo.png" alt="Create: Train Controlling Systems" width="420">
  </picture>
</p>

# Create: Train Controlling Systems

Createの列車に、電車らしい動力・運転・保安・案内・運行管理を加えるMODです。床下機器で走る列車、CEEの架線から受ける電力、VVVFの音、マスコンと運転HUD、ATSと速度制限標識、列車用LCDの車内案内と発車標、共通制御コンピュータで動かす運行管理を扱います。

Create: Train Controlling Systems（CTCS）は [Create: Frontier Science](https://github.com/Chemi-Create-Team/Create-Frontier-Science)（CFS）のアドオンです。鉄道の機能はCFS 0.24.0でCFSからこのMODへ移しました。

- [配布JAR（GitHub Releases v0.1.1）](https://github.com/jinsh1228/Create-Train-Controlling-Systems/releases/tag/v0.1.1)：クライアントとサーバーの両方に入れる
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

### 必須

無いとCTCSは起動しません。

| MOD | 版 | 用途 |
| --- | --- | --- |
| Create | 6.0.10 | 列車・線路・駅 |
| Create: Frontier Science（CFS） | 0.24.0以上 | 共通制御コンピュータ、液晶ディスプレイボード、画面基盤、パワー半導体・液晶モジュールなどの材料 |
| Create: Refinery 'n' Reactors・RnR Atomics | 0.46.1以上（CFSの前提） | 材料と流体 |
| Create: Electro Energetics（CEE） | 1.21.1-1.1.4以上 | 架線・パンタグラフ・電動機・蓄電池・変圧器 |
| Create Diesel Generators | 1.21.1-1.3.15以上 | 床下ディーゼルエンジンの燃料と音 |
| Create: Media Systems | 1.2.0以上 | 放送・メロディの再生と音声ファイル配信のAPI（鉄道用スピーカー等を移した先） |
| Create Railways Navigator | 1.21.1-beta-0.10.0-C6以上 | 列車用LCDと運行管理が使う路線・種別・行先・発車案内 |
| DragonLib | Navigatorの依存（検証版 1.21.1-beta-3.0.28） | Navigatorの前提 |

### 任意

無くてもCTCSは起動し、それぞれの連携だけが無効になります。

| MOD | 版 | 使用機能 |
| --- | --- | --- |
| Create: Steam 'n' Rails | 0.2.1以上 | 給電用モノレール線路と、その進捗 |
| Sable | 検証版 2.0.6 | 船体の質量を編成の重量に含める |
| FramedBlocks・Copycats+ | 任意の版 | 貼付素材の重量と、床下機器の天板 |
| Create Train Physics | 任意の版 | 入れると列車の動きはそちらが受け持ち、CTCSの牽引は止まる（床下機器は使える） |

CTCSを前提とするアドオンに [Create Real Train](https://github.com/hayabusa255/CreateRealTrain)（0.4.0以上）があります。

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
