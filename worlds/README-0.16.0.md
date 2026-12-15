# 鉄道テストワールド：CFS 0.16.0

> 履歴：CFS 0.16.0時点の手順です。今このワールドを開くには、NeoForge 21.1.x、Create 6.0.10以降、Create: Frontier Science 1.0.20以降、CTCS 0.1.42以降と[CTCSの依存MOD](../README.md#依存mod)を導入します。下の必要環境の節の版と、開発用の生成コマンドは当時のものです。CFS時代のID・保存データはCTCSが読み替えます。

VVVF・液晶の装置試験は新しい[製造テストワールド0.18.2](https://github.com/Chemi-Create-Team/Create-Frontier-Science/blob/main/worlds/manufacturing-0.18.2.md)を使用してください。UVとArFの両方、各クリーンルーム内の資材、自動供給・回収、流体に対応した耐食配管を含みます。

最新の同版JARはCEE架線の黒い三角形への描画対策も含みます。ワールドZIPの再取得・架線の張り直しは不要。[修正と設定](../docs/archive/railway.md#cee-wire-rendering-fix-016)。

[ワールドZIP](cfs-railway-test-0.16.0.zip) の中の `cfs-railway-test-0.16.0` をMinecraftインスタンスの `saves/` に置きます。`saves/cfs-railway-test-0.16.0/level.dat` となる配置です。メニュー名は **CFS Railway Test 0.16.0**。

新しい半抵抗の高性能架線、**給電点512ブロック間隔**、3 kV直流、実際の4編成・8駅・架線99区間を含む保存データです。**車上蓄電池・車上Creative電源はゼロ**。GTO・IGBT・SiCは架線、Dieselはタンクの燃料で自動往復を完了し、HOMEで時刻表一時停止にしてあります。組立質量はSableで保存済み。Creative・Peaceful・チート有効。

## 必要MOD

Java 21 / Minecraft 1.21.1 / NeoForge **21.1.228**、[今回のCFS 0.16.0 JAR](https://github.com/Chemi-Create-Team/Create-Frontier-Science/blob/main/dist/create-frontier-science-0.16.0.jar)、Create 6.0.10、CEE 1.21.1-1.1.4、Create Diesel Generators 1.21.1-1.3.15、Create: Refinery ’n’ Reactors 0.1.0（旧Create-Plant、固定コミット `19c70d79a143a86fb2c5c0bd38075a74e3f578a0`）。MOD JARはワールドZIPに含みません。[導入手順](https://github.com/Chemi-Create-Team/Create-Frontier-Science/blob/main/dist/README.md)。

確認時は Sable 2.0.6 / Sable Companion 1.6.0 / Veil 4.3.2 / FramedBlocks 10.6.3 / Copycats+ 3.0.11 / AE2 19.2.19 / GuideME 21.1.22 を併用。SableはNeoForge 21.1.228以上が必要です。車体の天板はCreate標準Copycatで、専用Copycats+/Framed車体は必須ではありません。Sableなしで再組立すると推定重量へ変わります。

同じ0.16.0でも以前のJARとは通信版が違います。クライアント・サーバー双方を今回の通信版6のJARへ揃えてください。

## 配置・再開

走行線はX方向、Y=-60、HOME x=0、FAR x=-488。架線ホルダーはx=-512～16を16ブロックごと。給電ホルダーはx=16とx=-496、差が**512**です。変電所の間隔と個々の架線スパンの長さを混同しないでください。初期視点はCreative飛行中 `(28,-40,24)`。

| 線路Z | 編成 | 搭載品 |
| ---: | --- | --- |
| 0 | Diesel | 床下ディーゼル1、専用タンク1、車上モニター1 |
| 16 | GTO | GTO1、CEE赤電動機2、パント1、車上モニター1 |
| 32 | IGBT | IGBT1（東洋・京急2100更新後）、CEE赤電動機2、パント1、車上モニター1 |
| 48 | SiC | SiC1、CEE赤電動機2、パント1、車上モニター1 |

全編成に両方向運転台と実入りブレイズ運転手があります。**空の手で運転手を右クリックすると時刻表再開**。走行中に再度クリックで時刻表を回収して解除できます。手動はCreate標準の運転台。各駅で5秒待ちます。参考加速3.0・最大5.0、共通常用減速4.0 km/h/s。重量・出力・実電圧により加速は弱くなり、短い区間で設計最高速度まで届く保証はありません。

静置のIGBT試聴見本は `(12,-60,-5)` が東洋、`(15,-60,-5)` が三菱系。水平側面の設定箇所をレンチで右長押ししCreate標準Value Settingsで選びます。列車は再組立して反映。同じIGBT内の音色だけが変わり、性能やレシピは変わりません。

## 給電と確認項目

共通CEE Creative Batteryは **`(20,-60,32)` と `(-496,-60,38)`**。操作設定・回路保存の両方が **DC 3,000 V、AC 0** で一致します。正極から3線へ高性能給電線、負極は接地。予備 `(-496,-60,22)` と `(-496,-60,54)` は正極未接続です。試験用の外部電源であり、サバイバルの発電機・変電器能力を省略できる仕様ではありません。高性能発電機は保留。

駅モニターは `(0,-60,Z+4)`。駅にいる編成だけを表示し、出発後は消えます。車上の速度・現在MAX・電圧・受電などを確認します。[表示の単位](../docs/train-battery-and-monitor.md)。

1. 3電車の時刻表を再開し、同時加速時の電圧・速度・受電を比較。今回の5秒ごとの記録では最低約GTO 2.642、IGBT 2.615、SiC 2.565 kV。電圧降下は残ります。走行完了は全車1 MWの8編成まで保証する結果ではありません。
2. 電源**2台を両方0 V**へ変更し、架線だけの電車は自力発進できなくなることを確認。電池は積んでいないのでバックアップはありません。3 kVへ戻すと再給電。片方だけ停止した場合はもう一方が給電します。
3. 停車してCopycat天板・車体・VVVF・電動機を変更し再組立。質量・設計性能・消費を比較。増設しても最大5.0 km/h/s、強い加速ほど加速度あたりの必要電力が増えます。
4. 高性能リールとCEE標準リールで別の区間を作り、電圧・過熱を比較。高性能線は銅線の半抵抗、連続2,000 A・動作上限30 kV、裸線。過負荷・過電圧では断線します。回収には空リールを使います。
5. IGBTの音色を変更して再組立し、力行・惰行・減速を比較。追加2種の切替表以外の厳密な実機校正は未完です。資料不足のドレミファ・墜落その他は保留。
6. 高性能リール・VVVFへカーソルを合わせW長押し。高性能架線、加減速度・音色選択の新Ponderを確認できます。

チャンク条件は175チャンク（x=-528～31、z=-16～63）を強制読込。解除は `/forceload remove all`。初期状態に戻すには元ZIPを別フォルダーへ展開してください。既存路線には適用せず、このワールドで試験します。

## 検証・再生成

自動往復後に保存し、生成フラグなしで保存ワールドを再読込。梱包時に4編成・8駅・停止時刻表・無電池・Version 2性能表・99本の型付き架線・4電源の設定一致・実運行範囲の線路2,116ブロックの連続性を検査しました。[manifest](manifest-0.16.0.json)、[SHA-256](SHA256SUMS)、[検証記録と制約](../docs/archive/railway.md#railway-next-update-016)。

作成は開発用 `./gradlew -PcapacityCheck=true -PneoVersion=21.1.228 -PwithSable=true -PwithTrainCompat=true -PwithAE2=true runClient`。明示フラグでのみ新規作成・自動走行します。通常起動はワールドを作り直しません。ゲームを閉じた後、nbtlib 2.0.4のあるPythonで `python tools/package_railway_world.py --version 0.16.0 run/saves/cfs-railway-test-0.16.0`。旧試験ワールドを上書きしません。

ZIPから個人別プレイヤーデータ・実績・統計・ログ・セッションロック・バックアップを除外し、Create列車・CEE回路・CFS保存性能を保持します。

![512ブロック給電試験ワールド](../docs/images/railway-512-world-0.16.png)

旧版：[0.15.0電池・回生ワールド](cfs-railway-test-0.15.0.zip)、[旧手順](README-0.15.0.md)、[0.14.0](README-0.14.0.md)、[0.13.0](README-0.13.0.md)。**旧3世代ZIPは電源設定300 V／デバイス保存3,000 Vの既知不整合がある履歴資料**です。今回の新ワールドを使うとその不整合を避けられます。
