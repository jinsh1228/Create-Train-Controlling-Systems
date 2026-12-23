# LCDの取付側と列車種別

`useTrain()` または `trainlcd.train` から取得します。通常設置や列車以外のからくりでは `train` 自体が `null` です。

```jsx
import { mount, useTrain } from '@trainlcd/sdk';

function Display() {
  const train = useTrain();
  const side = train?.display?.side;
  return <div>
    <strong>{train?.service?.name ?? '種別未設定'}</strong>
    <p>{side === 'left' ? '左側のLCD' : side === 'right' ? '右側のLCD' : '中央または未取得'}</p>
  </div>;
}
mount(Display);
```

## LCDの取付側

| フィールド | 内容 |
| --- | --- |
| `train.display.side` | 車両の前方を向いて `left` / `right` / `center`。取得不能なら `null` |
| `train.display.travelSide` | 現在の進行方向を向いた左右。逆走時は左右が反転し、停止中・取得不能なら `null` |

車両の前方は組立時に決まるCreateの正方向です。運転席を切り替えても `side` は変えません。台車の中心線を基準に、描画時と同じ変換で求めたLCDパネルの中心を判定します。世界座標や車体全体の外接範囲を使わないため、カーブや非対称の装飾によって判定が変わることはありません。

設定画面の移動・回転・奥行きと、土台の向き・傾斜に対応します。同じ土台から左右に配置したパネルは、それぞれの値を受け取ります。画面が向いている方向やプレイヤーの視線を左右の基準にはしません。パネルの中心が台車の中心線上にある場合は `center` です。`travelSide` は絶対速度が0.02 m/s以下のとき停止中として扱います。

同じHTML・設定JSON・車両・取付側・画面の大きさのLCDは描画結果を共有します。左右で表示内容を切り替えられるよう、異なる側のLCDは別の描画状態を使います。左右の値は5ゲームtickごとに更新します。

## Create Railways Navigatorの種別

```js
trainlcd.train?.service
// { source: 'createrailwaysnavigator', id: 'カテゴリのUUID', name: '快速', color: '#ee8800ff' }
```

`service` はNavigatorが現在の運行区間に割り当てている**列車カテゴリ**です。普通・快速・急行・特急などの名前をそのまま返します。独自のカテゴリ名も利用でき、速度や列車名から種別を推測しません。

| フィールド | 内容 |
| --- | --- |
| `service.source` | `createrailwaysnavigator` |
| `service.id` | カテゴリのUUID。表示名を変更しても同じカテゴリを識別できます |
| `service.name` | Navigatorで設定したカテゴリ名 |
| `service.color` | CSSで使える `#RRGGBBAA`。色が未設定の場合は `null` |

Navigatorのグローバル設定でカテゴリを作成し、列車スケジュールの「New Schedule Section」で割り当ててください。運行区間が変わると、その区間のカテゴリへ更新されます。路線の色による上書きは行わず、カテゴリ自身の色を返します。[Navigator公式のカテゴリ設定](https://wiki.mrjulsen.net/createrailwaysnavigator/features/train_category/)

未追跡の列車やカテゴリ未設定では `service: null` です。未設定を「普通」に置き換えることはありません。

連携先は [Minecraft 1.21.1 / NeoForge用Navigator 0.10.0-C6](https://modrinth.com/mod/create-railways-navigator/version/rlsRwxq3) の公開Java API `RailwayBackendApi` です。HTTP APIの有効化やポート設定は不要です。NavigatorとDragonLibは任意で、使うときはサーバーとクライアントの両方へ導入します。CTCSのJARには同梱しません。カテゴリのない列車は `service: null`、路線のない列車は `line: null`、スケジュールのない列車は `destination: null` です。

## 開発環境と検証

開発環境の `runClient`・`runGameTestServer`・`test` はNavigator 0.10.0-C6とDragonLibを読み込みます。

```powershell
npm run dev
# 別のターミナル
.\gradlew.bat runClient -PlcdDev
```

開発接続はクライアントのJava起動引数 `-Dcreatetraincontrol.lcdDev=true` で有効になります（[開発手順](development.md)）。API追加を起動済みのクライアントへ反映するには再起動が必要です。ブラウザープレビューの `mock.json` には取付側とカテゴリの例を含めています。

```powershell
.\gradlew.bat test --tests net.createtraincontrol.lcd.DisplayMountTest
.\gradlew.bat runGameTestServer
```

以下はCreate-TrainLCD単体での確認記録です。CTCSへ移行した後の確認は[鉄道の記録](../archive/railway.md#train-lcd-migration-016)を参照してください。

2026-11-05、取付側の4方位・中央・逆走・停止、複数パネルの位置・土台の向き・傾斜、左右の描画キャッシュの分離を自動テストで確認しました。Navigatorを実際に読み込んだ専用サーバーのGameTestでは、4種類のカテゴリを持つスケジュールから現在区間の名前・UUID・色を取得し、区間切り替え、改名、未設定・未追跡時の動作を確認しています。

Navigator付きrunClientを別の検証ワールドで起動し、実際の列車上で左・右・中央の値と、それぞれ異なるGPUテクスチャを観測しました。停止中の `travelSide: null` と、前進中の左右・中央への更新も確認しています。逆走、傾斜した土台と複数パネルの配置、カテゴリ切り替えは自動テストまでで、ゲーム内の目視確認は未実施です。複数クライアントでの検証も行っていません。
