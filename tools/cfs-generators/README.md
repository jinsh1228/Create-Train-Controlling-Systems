# CFS時代の生成スクリプト（参照用）

鉄道機能がCreate: Frontier Science（CFS）にあった頃、`src/main/resources` の鉄道アセットはCFSの `tools/generate_assets.py` からこれらのモジュールを呼んで生成していました。

- 呼び出し元の `g`（CFSの `generate_assets`）が無いため、このリポジトリ単体では実行できません。
- 生成結果は名前空間を `create_train_controlling_systems` に書き換えて `src/main/resources` へ取り込み済みです。今はその取り込んだファイルが正本です。
- モデル・レシピ・Ponderの構造物を直すときは、ここにある元の値（寸法、色、レシピ）を参照して `src/main/resources` を直接編集してください。
- 言語ファイルだけは例外です。`tools/lang.py` を編集して `python3 tools/lang.py` で生成します。JSONを直接編集しないでください。

| ファイル | 生成していたもの |
| --- | --- |
| `trains.py` | 床下機器のモデル・レシピ・Ponder、VVVFプロファイル、効果音一覧 |
| `train_protection.py` | ATS・空気圧縮機・抵抗制御器・速度制限標識 |
| `train_lcd.py`, `train_lcd_texts.py` | 列車用LCDのモデル・レシピ・Ponder・UI文言 |
| `rail_dispatch_assets.py` | 運行管理コンピュータ |
| `monorail_assets.py` | 給電用モノレール線路（Steam 'n' Rails連携） |
| `mascon_ponder.py` | ZUIKIマスコンのPonder |
| `author_railway_instruments.py` | 床下機器のピクセルアートとモデル |
