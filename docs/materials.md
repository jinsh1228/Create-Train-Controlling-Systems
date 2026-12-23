# シリコンと電子部品

CTCSの機器に使う電子部品は、CTCSが追加する**シリコン鉱石**と、CreateとCreate: Electro Energetics（CEE）の材料から作ります。専用の製造装置はありません。Createのシーケンス組立・加圧・切断・混合と作業台だけで作れます。

IDの名前空間は `create_train_controlling_systems:` です。

## シリコン鉱石

![石の中のシリコン鉱石と、深層岩の中の深層シリコン鉱石](images/silicon-ore.png)

*左が石の中のシリコン鉱石、右が深層岩の中の深層シリコン鉱石。*

| 項目 | 値 |
| --- | --- |
| ブロック | `silicon_ore`（石）・`deepslate_silicon_ore`（深層岩） |
| 生成 | オーバーワールドの全バイオーム。Y −48～80に均等、1チャンクあたり8か所、1か所最大9個 |
| 採掘 | 石のツルハシ以上。`raw_silicon`（シリコンの原石）が出る。幸運が効き、シルクタッチなら鉱石のまま回収 |
| タグ | 鉱石 `#c:ores/silicon`、原石 `#c:raw_materials/silicon`、シリコン `#c:silicon` |

すでに生成されたチャンクには鉱石は増えません。既存のワールドでは、まだ行っていない場所を探します。ウェハーの材料はタグ `#c:silicon` なので、このタグに入れているほかのMODのシリコンも使えます。

## シリコンの製錬

| 方法 | 材料 | 出力 |
| --- | --- | --- |
| 破砕 | シリコン鉱石 ×1 | 原石 ×1、75％で+1（ほかに経験値の塊75％、丸石12％） |
| 破砕 | 深層シリコン鉱石 ×1 | 原石 ×2、25％で+1（ほかに経験値の塊75％、深層岩の丸石12％） |
| 溶鉱炉・かまど | 原石または鉱石 ×1 | シリコン ×1 |
| 加熱混合（ブレイズバーナーの通常加熱） | 原石 ×2、石炭か木炭 ×1 | シリコン ×3 |

加熱混合なら、原石2個からシリコンが3個取れます。

## 部品の作り方

![JEIのマイクロプロセッサのシーケンス組立。基本ICへウェハーと金塊を取り付けて加圧する工程を3回繰り返す](images/jei-microprocessor.png)

*マイクロプロセッサのシーケンス組立（JEI）。*

| 部品 | 作り方 | 材料 | 出力 |
| --- | --- | --- | --- |
| シリコンウェハー `silicon_wafer` | 切断（メカニカルソー） | シリコン ×1 | 2 |
| 基本IC `basic_ic` | シーケンス組立（1周） | ウェハーへ銅塊、レッドストーンを取り付けて加圧 | 2 |
| マイクロプロセッサ `microprocessor` | シーケンス組立（3周） | 基本ICへウェハー、金塊を取り付けて加圧 | 1 |
| 液晶モジュール `lcd_module` | シーケンス組立（1周） | 板ガラスへウェハー、レッドストーン、板ガラスを取り付けて加圧 | 2 |
| GTOパワーモジュール `gto_power_module` | シーケンス組立（1周） | 銅板へウェハー、CEEの銅線を取り付けて加圧 | 1 |
| IGBTパワーモジュール `igbt_power_module` | シーケンス組立（1周） | 銅板へ基本IC、ウェハーを取り付けて加圧 | 1 |
| SiCパワーモジュール `sic_power_module` | シーケンス組立（2周） | 金板へウェハー、石炭か木炭を取り付けて加圧 | 1 |
| 電子制御基板 `electronic_control_board` | 作業台 `RIR / CCC` | R：レッドストーン ×2、I：基本IC ×1、C：銅板 ×3 | 1 |
| マイコン `microcontroller` | 作業台 `NIN /  B ` | N：金塊 ×2、I：基本IC ×1、B：電子制御基板 ×1 | 1 |
| メモリモジュール `ram_module` | 作業台 `III / NNN` | I：基本IC ×3、N：金塊 ×3 | 2 |

失敗して別の物になる工程はありません。

## 使いみち

| 部品 | 主な使いみち |
| --- | --- |
| パワーモジュール3種 | [床下VVVF](train-traction.md#作業台のレシピ) |
| 電子制御基板・基本IC | VVVF、[床下蓄電池・列車情報モニター](train-battery-and-monitor.md#製作レシピ)、[速度制限標識・床下ATS装置](train-protection.md) |
| 液晶モジュール | [列車用LCD](train-lcd.md)、[液晶ディスプレイボード](lcd-display-board.md)、列車情報モニター |
| マイコン | LCD土台、[マイクロコンピュータ](control-computer.md#マイクロコンピュータ) |
| マイクロプロセッサ・メモリモジュール | [CPUクラスタ・GPUカード](control-computer.md#部品のレシピ) |

## Create: Frontier Scienceの部品からの移行

以前の版で使っていたCFSの部品は、CFSを外して開くと次のように読み替えます。CFSを入れたまま開いたときは、CFSのアイテムのままです。

| CFSのアイテム（`create_frontier_science:`） | 読み替え先 |
| --- | --- |
| `metallurgical_silicon`・`polysilicon_chunk` | シリコン |
| `silicon_wafer_low`・`silicon_wafer_medium`・`silicon_wafer_high` | シリコンウェハー |
| `basic_ic`・`microprocessor`・`ram_module`・`electronic_control_board`・`microcontroller`・`lcd_module` | 同じ名前の部品 |
| `gto_power_module`・`igbt_power_module`・`sic_power_module` | 同じ名前の部品 |

コンピュータと液晶の読み替えは[共通制御コンピュータの移行](control-computer.md#以前の版からの移行)を参照してください。
