# VVVF Simulatorの利用条件と帰属

- 原作：[VvvfGeeks / VVVF-Simulator](https://github.com/VvvfGeeks/VVVF-Simulator)
- 作者のREADME：「プログラムのコードは非商用に限り、無償で使用できます」。プログラム改造や動画利用では元ページへのリンク掲示を求めています。原文は [日本語README](https://github.com/VvvfGeeks/VVVF-Simulator/blob/main/README_JPN.md) を参照。
- CTCSは非商用MODとして使用。今回は`VvvfSimulator/Vvvf/Calculation/L2.cs`、`L3.cs`および`Common.cs`のキャリア比較方式をJavaへ再実装している。
- 元プロジェクトのUI・WPFコード・音声サンプル・設定ファイルや各個人が作成した音源は再配布していない。CTCS側の電流近似・モーター共振・Minecraftストリーム連携は独自実装。
- CTCSを商用化・有料配布・広告収益化を目的に再利用する場合は、元コードの許諾条件を再確認し、必要なら権利者の追加許可を得ること。

元プロジェクトへのリンクを、配布ページまたは同梱文書から見える位置に保持すること。

## 京急新1000形シーメンスGTOの音程・切替点

- 出典：hayabusa255氏のプルリクエスト（`feat/keikyu-siemens-gto-v8`、京急新1000形V8音響モデル）。合成器そのものは取り込まず、音階（×0.975）、速度換算 q=2.27×速度・電気周波数1.95q、力行・回生の切替点、各区間の主要な倍音次数だけを `siemens_gto` の制御表へ反映しました。

## 再現制御表（YAML-Files）

- 出典：[VvvfGeeks / YAML-Files](https://github.com/VvvfGeeks/YAML-Files)（コミット2f83dc2c）。README：「再現であり、原物と完全には同じではない」。ライセンス表記なし。
- CTCSはYAMLファイルを同梱・再配布せず、5機種（0.3.55で東急9000系日立GTO `TOKYU_9000_HITACHI_GTO.yaml` を追加）の切替周波数・キャリア・パルス数・変調率の数値だけを `tools/cfs-generators/trains.py` に書き写し、出典をプロファイルの `evidence` に記録している。
