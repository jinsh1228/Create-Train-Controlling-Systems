# 列車の動力・床下機器

既存列車も含め、使用できるCEE電源か、燃料付きディーゼルがなければ自力発進できません。惰行・制動は残り、無電源になった瞬間に速度0へ書き換える方式ではありません。石炭だけの運転は無効です。

加減速・架線は[列車性能](railway-performance.md)、重量は[組立時保存](train-mass-and-grid.md)、給電は[電力ガイド](railway-power-guide.md)、電池・回生・計器は[蓄電池とモニター](train-battery-and-monitor.md)が詳細の正本です。

## 床下機器

IDの名前空間は `create_train_controlling_systems:`。いずれも1×1×1の部品で、電源・モーター・列車等と組み合わせて動きます。

| 部品ID | 能力 | 必要な組合せ |
| --- | --- | --- |
| `underfloor_diesel_engine` | 機械出力300 kW/台 | 編成内の燃料入りCTCS専用／Create互換タンク |
| `underfloor_resistance_controller` | 制御容量300 kW、効率50％、回生ブレーキなし（その分は空気のみ） | 同上 |
| `underfloor_gto_vvvf` | 制御容量300 kW、基礎効率80％ | CTCS床下電動機またはCEE電動機と有効な電源 |
| `underfloor_igbt_vvvf` | 制御容量600 kW、基礎効率92％ | 同上 |
| `underfloor_sic_vvvf` | 制御容量1,000 kW、基礎効率98％ | 同上 |
| `underfloor_motor` | VVVF使用時の電動容量500 kW/台 | VVVFと有効なCEE車上電源。CEE標準モーターと合算 |
| `underfloor_fuel_tank` | ディーゼル16,000 mB | 側面・下面から給油、上面は天板操作 |
| `underfloor_accumulator` | 電動補助出力上限500 kW/個、製作直後は空 | CEE電動機。充電・保存は[電池仕様](train-battery-and-monitor.md) |
| `underfloor_ats` | 手動運転を速度制限と停止信号から守る。動力・重量以外の性能は変えない | 編成の動力。1編成に1台。[ATSの仕様](train-protection.md) |

VVVFは電動機そのものではありません。床下電動機は既存VVVFと同じ黒に近い筐体・放熱リブ・取付金具とCopycat天板を持ちます。モーター自体を増やすだけでは制御容量を増やせません。VVVF使用時の電動定格は、CTCS床下電動機とCEE標準モーターの合計数×500 kWと制御容量の小さい方です。混載の変換損失は容量で重み付けし、音色を変えても出力・効率は変わりません。

## 天板・組立・保存

上面の2/16厚はCreateのCopycat天板です。受け付ける建材で上面を右クリックすると貼付でき、返却・レンチ操作はCreate標準方式です。Copycats+は必須ではありません。既存部品は完成した筐体のモデル・PNGを使います。床下電動機はユーザー指定でCodexが制作した黒い密閉筐体・冷却リブ・取付金具のモデルを使います。仕様と埋込み編集元は[専用作業フォルダー](https://github.com/Chemi-Create-Team/Create-Frontier-Science/blob/main/art/claude-process-workspace/START_HERE.md)へ保存済みです。画像でのユーザー確認待ちです。既存機器のアート状態は[制作管理](https://github.com/Chemi-Create-Team/Create-Frontier-Science/blob/main/art/claude-workspace/progress.json)で確認します。

車体へ接着して駅でアセンブルします。車体・貼付素材・機器・音色を変えた後は再組立して性能を更新します。重さと定格性能はサーバーへ保存し、走行中の全ブロック走査は行いません。

床下機器はすべて、設置したプレイヤーの方へ正面を向けて置かれます（0.3.46から）。燃料タンクは正面から見て横長に置かれるので、車両の側面から設置すると車両の長手方向に沿います。

床下ディーゼルタンクは、床下に2本の鋼帯で吊った横置き円筒形のタンクです（0.3.35から。下の写真は0.3.34の角形）。側面に給油口、底に排油栓の意匠があります。外付けの配管口はありません。側面か下面を軽油入りのバケツなどで右クリックして給油できます。給油設備からの搬送には流体パイプや可搬式流体インターフェースも使えます。

**タンクとエンジンの間に配管は不要です。** 同じ編成ならエンジンとタンクが別の車両でも、力行時にタンクから燃料を消費します。専用タンクは `createdieselgenerators:diesel` と `create_refinery_n_reactors:diesel` を受け付け、通常のCreate液体タンクも使用できます。アドオンはCreateのMounted Fluid Storage APIで排出可能なディーゼルを公開するタンクに対応します。APIに参加しないタンクや各MOD独自の車上貯蔵を一律に読み取るものではありません。水などの非燃料は消費しません。組立後はMounted Fluid Storageで保存し、可搬式流体インターフェースも利用できます。

停車・解体ではタンク内容と天板を復元します。燃料タンクを破壊した通常ドロップには燃料を保存しないため、事前に空のバケツや給油設備で回収してください。電池の破壊時保存とは別の仕様です。赤石等によるアクター停止も適用し、燃料不足で牽引を止め、再給油で復帰します。

燃料切れや停電で動けない列車は、自力で駅へ入れないため、Createの「駅に到着した」状態になりません。そこで、燃料も架線電力も電池もなく自走できない列車が停止したまま、いずれかの車両が駅ブロックから2ブロック以内にあれば、その駅に到着したものとして扱います（0.3.47から）。レンチで駅のそばへ移動させれば、駅の画面から解体できます。自走できる列車は、従来どおり駅へ進入して到着します。ほかの列車が使っている駅や、時刻表で運行中の列車には適用しません。

![0.3.34の角形の床下ディーゼルタンク、奥の別車両にディーゼルエンジンを取り付けた例](images/underfloor-fuel-tank-0.3.34.jpg)

## 燃料・電力の消費

**300 kWのエンジン1台で平坦線を定格速度（約97 km/h）で走ると、1,000 mBで約1,500ブロック走れます。** 1ブロックを1 m、1,000 mBを1 Lとして、キハ110系の参考値として指定された1.5 km/Lに合わせました。16,000 mBの床下タンクを満たすと、この条件で約24 kmです。

燃料は力行時の要求出力と速度から計算します。既定の実効換算は16,700 J/mBで、300 kWの全出力時は最大約17.96 mB/秒です。6 m/s未満では、発進時の牽引力計算に使う仮想速度を実際の速度に補正します。発進に必要な燃料を確保するため、力行中の換算速度には1 m/sの下限を設けています。加速や勾配で必要な仕事が増えれば、燃費も変わります。力行を切った停車・惰行・制動中の燃料消費はゼロです。

燃料の端数は、専用タンクならタンク側、Create／互換タンクなら引き出した1 mBの未使用分を編成の保存データに記録します。編成解体時に残った通常タンクの前払い分は、引き出し済みの燃料として扱います。既存ワールドはそのまま新しい消費計算を使い、再組立は不要です。サーバー設定の `traction.dieselJoulesPerMb` は換算の基準値（既定14,000）で、実効換算は設定値に 16,700 ÷ 14,000 を掛けた値です。

![床下機器のPonderに表示したディーゼル燃費の目安](images/diesel-fuel-economy-ponder.jpg)

CDG小型 `diesel_engine` も編成内の共有燃料を使って300 kWとして認識します。大型・巨大エンジン、他MOD固有エンジンは未対応です。

電動車はCTCS床下電動機またはCEE電動機とパンタグラフを設置し、集電可能な配置でCEE回路へつなぎます。床下電動機とVVVFはCEEの既存車上電力バスを使用し、据置用の外部電線端子を追加しません。新モーターも組立・再組立で台数と質量を保存し、走行中の全ブロック走査はしません。VVVFなしのCEE互換経路では既存の200 kW/台を維持します。定格は上限で、実入力・加速は要求仕事、CEEの実測電圧・電流・損失に従います。公称電圧は既定3,000 V。CEE最低運転電圧ちょうどでも架線牽引を止め、電池・燃料があれば条件の範囲で補えます。

## 作業台のレシピ

全て3×3クラフト、出力1個、全材料消費、加工時間・温度・回転・電力の追加条件はありません。筐体組立はクリーンルーム外で可能ですが、材料となる精密電子部品の製造条件は維持します。

![JEIの「床下ディーゼルエンジン」のレシピ。ステンレス鋼板で囲み、中央にエンジン部品を置く作業台の配合](images/jei-underfloor-diesel-engine-recipe.png)

S＝`create_refinery_n_reactors:stainless_steel_sheet`、C＝`create:copper_sheet`。他の記号は各行の材料に対応します。

| 製品 | 入力 | パターン |
| --- | --- | --- |
| ディーゼル | S×5、`create:precision_mechanism` M×2、`createdieselgenerators:diesel_engine` E×1、C×1 | `SSS / MEM / SCS` |
| 燃料タンク | S×6、`create:fluid_tank` T×1 | `SSS /  T  / SSS`（中段は中央のみ） |
| 床下電動機 | S×4、`electroenergetics:red_electric_motor` M×1 | ` S / SMS / S `（上下行は中央1枚） |
| 抵抗制御器 | S×4、`create:iron_sheet` I×1、`electroenergetics:copper_wire` W×2、`create:cogwheel` G×1、C×1 | `SIS / WGW / SCS` |
| GTO VVVF | S×3、`gto_power_module` P×2、`electronic_control_board` B×1、C×3 | `SSS / PBP / CCC` |
| IGBT VVVF | S×3、`igbt_power_module` P×2、B×1、C×3 | 同上 |
| SiC VVVF | S×3、`sic_power_module` P×2、B×1、C×3 | 同上 |

省略した部品IDはCTCS名前空間です。モジュール自体の全工程は[パワー半導体](https://github.com/Chemi-Create-Team/Create-Frontier-Science/blob/main/docs/power-semiconductors.md)、電池とモニターのレシピは[電池仕様](train-battery-and-monitor.md#製作レシピ)へまとめています。上表は実際のレシピJSONに照合しています。

## 操作と互換性

静止機器のゴーグル・Display Linkは燃料や定格を表示。組立済みの床下機器を右クリックすると、保存重量・設計速度・95％への加速時間・現在の上限と受電を確認できます。車上表示はモニター、組立は各部品のPonderを使います。

`serverconfig/create_frontier_science-server.toml` の `traction.enabled` で制限を無効化できます。公称電圧・質量換算・燃料換算等も設定し、重量・定格への変更は再組立で反映します。Create Train Physics検出時はCTCSの牽引介入を自動無効化し、床下部品を残します。

列車介入は既存のTrain Mixin 1クラス。加速・常用制動の基準を揃え、Createの経路・信号・時刻表を維持します。架線保存とクライアントの安全描画は別の限定互換層で、詳細と競合範囲は[性能・架線](railway-performance.md)を参照してください。
