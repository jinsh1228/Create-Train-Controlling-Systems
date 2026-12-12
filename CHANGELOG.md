# 変更履歴

CFS時代（CFS 0.23.5まで）の鉄道機能の履歴は、[CFSの変更履歴](https://github.com/Chemi-Create-Team/Create-Frontier-Science/blob/main/CHANGELOG.md)を参照してください。

## 0.1.0

- ユーザー指定により、CFSの鉄道機能をこのMODへ移しました（CFS 0.24.0と同時）。床下機器（ディーゼル・VVVF・電動機・蓄電池・燃料タンク・ATS・コンプレッサー・抵抗制御器）、牽引と重量の計算、VVVFの合成音、マスコンと運転HUD、速度制限標識とATS、列車情報モニター、列車用LCD（車内案内・発車標・デザイナー・サーバー画面）、駅名の表記、運行管理コンピュータと共通制御コンピュータの鉄道アプリ、物理路線と区間別運行、高性能線、給電用モノレール線路（Steam 'n' Rails連携）、変電所のPonder、鉄道のテストワールドと文書です。
- mod IDは `create_train_controlling_systems`、Javaのパッケージは `net.createtraincontrol` です。CFS 0.24.0以降が必須です。
- CFS時代のID（`create_frontier_science:` のブロック・アイテム・ブロックエンティティ・音・電線・速度制限点・同梱画面）は登録の別名で新しいIDへ読み替えます。サーバー保存データの名前はCFS時代のまま引き継ぎます。
- 鉄道向けの電線は、CTCSの高性能線（銅線の抵抗の0.5倍・2,000 A・30 kV）です。CFSには別の汎用電線として大電力ケーブルが残ります。
- 共通制御コンピュータの鉄道アプリ（鉄道・在線モニタ／鉄道・運行操作盤）と運行管理の保存データは、CFSの `DesktopApps` と `ControlComputerEntity.Extension` を使って登録します。マイクロコンピュータ搭載液晶には路線運行管理のDisplay Linkを出しません（`MicroDisplaySources.exclude`）。
- 確認：`./gradlew test`（単体テスト86件）、`./gradlew runGameTestServer`（必須GameTest 193件）、`npm test`（画面54件）。CFS単体のGameTest（150件）も合格。実機のクライアント描画と旧ワールドの読み込みは未確認です。
