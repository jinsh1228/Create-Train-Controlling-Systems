# 文書案内

[導入と依存MOD](../README.md) · [変更履歴](../CHANGELOG.md) · [開発規約](../AGENTS.md) · [デザイン指針](../DESIGN.md)

Create: Train Controlling Systems（CTCS）の操作、製法、設定値を機能別にまとめています。CTCSは [Create: Frontier Science](https://github.com/Chemi-Create-Team/Create-Frontier-Science/blob/main/README.md)（CFS）1.0.20以降が必須です（Create: Media Systemsは不要です）。共通制御コンピュータ・液晶ディスプレイボード・パワー半導体・液晶モジュールなど、CTCSの機器の材料や土台はCFSの文書を参照してください。

- [曲線線路の自動カント](track-cant.md)

## 設定ファイル

CTCSの設定は、ゲームを起動したまま書き換えて保存すると、その場で読み込み直します（0.1.64）。シングルプレイでもマルチプレイでも同じです。

| ファイル | 内容 | 読み込み直したとき |
| --- | --- | --- |
| `create_frontier_science-server.toml`（サーバー設定。シングルプレイはワールドの `serverconfig/`） | 牽引・質量・公称電圧など | 走行中の全編成の質量を測り直す。接続中のプレイヤーへも送り直す |
| `config/create_train_controlling_systems-tts.toml` | 放送の音声合成 | 次の合成から新しい設定を使う |
| `config/create_frontier_science-client.toml`・`-mascon.toml` | 走行音・マスコン・HUD | すぐに反映。走行音の有効・無効の切り替えも含む |

## 機能別の文書

| 知りたいこと | 文書 |
| --- | --- |
| ディーゼル・VVVF・電動機・燃料タンク | [列車の動力](train-traction.md) |
| 加減速・高性能架線・音色の選択 | [列車性能と架線](railway-performance.md) |
| Sable質量・貼付素材・組立時の性能保存 | [重量と共通給電](train-mass-and-grid.md) |
| CEE給電・電圧降下・変電所 | [給電ガイド](railway-power-guide.md) |
| 車上電池・回生・モニター | [蓄電池と計器](train-battery-and-monitor.md) |
| 運転HUD・マスコン・ドア・TASC・ZUIKI | [運転操作](mascon.md) |
| 路線運行の監視・間隔調整・遠隔停止 | [運行管理コンピュータ](railway-line-control.md) |
| Steam 'n' Railsのモノレール | [運行管理と線路給電](railway-monorail.md) |
| 種別・区間別の本数・単線・待避・折返し・直通・行先予約 | [物理路線・種別・区間別運行](railway-service-operation.md) |
| 速度制限と停止信号 | [速度制限標識とATS](train-protection.md) |
| 空気ブレーキの元空気とコンプレッサー | [床下コンプレッサー](train-air-brake.md) |
| 車内案内・発車標・駅名標・時刻表の方面と行先 | [駅名標](train-lcd.md#駅名標) · [列車用LCD](train-lcd.md) · [駅の発車標](train-lcd/departure-boards.md) · [時刻表の設定](train-lcd.md#時刻表での方面と行先) |
| 接近・発車メロディ、放送、車内放送、検知器 | [放送と検知器](train-announcements.md) |
| HTML画面の制作と配布 | [画面の開発](train-lcd/development.md) · [描画構成](train-lcd/architecture.md) · [Web API](train-lcd/web-api.md) · [サーバー画面](train-lcd/server-designs.md) |
| VVVF設定・走行音・試聴・利用条件 | [音響仕様](train-vvvf-synthesis.md) · [走行音・ジョイント音](train-vvvf-synthesis.md#走行音ジョイント音分岐器の通過音) · [試聴](audio/README.md) · [帰属](third-party-vvvf.md) |


## CFSにある関連文書

| 知りたいこと | 文書 |
| --- | --- |
| GTO・IGBT・SiCパワーモジュール（床下VVVFの材料） | [パワー半導体](https://github.com/Chemi-Create-Team/Create-Frontier-Science/blob/main/docs/power-semiconductors.md) |
| 液晶モジュール（列車情報モニター・列車用LCDの材料） | [液晶製造](https://github.com/Chemi-Create-Team/Create-Frontier-Science/blob/main/docs/lcd-manufacturing.md) |
| 共通制御コンピュータの組み立てとアプリ | [共通制御コンピュータ](https://github.com/Chemi-Create-Team/Create-Frontier-Science/blob/main/docs/control-computer.md) · [アプリAPI](https://github.com/Chemi-Create-Team/Create-Frontier-Science/blob/main/docs/api/control-computer.md) |
| 液晶ディスプレイボード（在線モニタ・運行操作盤の表示先） | [液晶ディスプレイボード](https://github.com/Chemi-Create-Team/Create-Frontier-Science/blob/main/docs/lcd-display-board.md) |

## テストワールド

各ワールドの対象版とセットアップは同梱案内を参照してください。ワールドはCFS時代に作ったもので、CFS時代のIDはCTCSの別名で読み替えます。

- [鉄道の比較試験](../worlds/README.md)
- [箱根登山鉄道](../worlds/hakone.md)
- [南海高野線・泉北線（堺東〜河内長野・中百舌鳥〜和泉中央）](../worlds/koya.md)
- [京浜東北・根岸線（横浜〜大船）](../worlds/negishi.md)
- [運行管理テスト（物理路線・待避・単線・配線図）](../worlds/dispatch.md)

## 計画と調査

- [鉄道の種別と区間別運行の設計・追加検証](plans/railway-services.md) · [路線運行管理の計画](plans/railway-line-control.md)
- [鉄道給電容量](research/railway-power-capacity-study.md) · [メーカー別VVVF](train-manufacturer-sound-plan.md)

## 開発・検証記録

[鉄道・電力](archive/railway.md)。CFS時代の音響・保守の記録は [CFSの音響](https://github.com/Chemi-Create-Team/Create-Frontier-Science/blob/main/docs/archive/audio.md) と [計画・保守](https://github.com/Chemi-Create-Team/Create-Frontier-Science/blob/main/docs/archive/maintenance.md) にあります。
