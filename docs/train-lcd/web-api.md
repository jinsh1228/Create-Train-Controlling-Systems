# LCD・列車情報API

画面ID `namespace:name` は `assets/namespace/screens/name.html` に対応します。UTF-8の単一HTML、上限4 MiB、描画領域は通常512×256（[画面サイズ](#画面サイズ)）、描画は最大10 Hzです。SDKで開発する場合は [開発手順](development.md)、画像の形式・上限は [画像表示](images.md) を参照してください。

## 画面サイズ

通常の画面は、パネルの形に関係なく512×256 CSS pxでレイアウトされます。パネルの縦横比が2:1でないときは、上下または左右に黒帯が付きます。

`<head>` に次のタグを書いた画面は、パネルの形に合わせてレイアウトされます。

```html
<meta name="trainlcd-viewport" content="flexible">
```

大きさは512×256 CSS pxが下限で、パネルの縦横比に合わせて幅か高さの一方だけが広がります。2:1より横長のパネルでは高さが256 CSS pxのままで、幅が2048 CSS pxまで広がります。4:1のパネルなら1024×256です。2:1より縦長のパネルでは幅が512 CSS pxのままで、高さが2048 CSS pxまで広がります。1:1のパネルなら512×512です。広がる側は8 px単位に丸めます。512×256に収まるレイアウトは、どのパネルでも欠けません。黒帯は付かず、パネル全体に表示されます。実際の大きさは `trainlcd.width` / `trainlcd.height` で受け取れるので、CSSの `width: 512px` のような固定値ではなく `100vw`・`100vh`・Flexなどでレイアウトしてください。大きさはドキュメントごとに固定です。LCDデザイナーでパネルの縦横比を変えると、新しい大きさの別ドキュメントで開き直します。

描画の解像度は、画面に映る大きさに応じて1〜3倍に自動で切り替わります。512×256より大きい画面では、総画素数が1,179,648画素以内に収まるように最大倍率が下がります。この画素数は1536×768と同じです。1024×256と512×512では2倍まで、2048×256と512×1024では1倍までです。

同梱の画面は、加速器設備管理を除いてこのタグを持ちます。

## 印刷の画面

[印刷の画面](../train-lcd.md#印刷の画面)では、画面が描かない部分が透明になり、土台の外装素材が見えます。印刷する画面は `body` の背景を `transparent` にして、文字と記号だけを描いてください。背景を塗ると、その色の板として印刷されます。液晶の画面では、透明な部分は暗いガラスの色になります。同じHTMLと設定でも、印刷の画面と液晶の画面は別のドキュメントで描きます。画面のスクリプトからは、どちらで描かれているかを判別できません。

## 書体

設定JSONの `fonts` に、役割の名前と書体IDの組を書くと、その書体を画面で使えます。書体IDの書体は、LCDを見るプレイヤーのリソースパックの `assets/<名前空間>/lcd_fonts/<名前>.ttf` か `.otf` から読みます。

```json
{"fonts": {"rows": "mypack:dot_gothic", "heading": "mypack:maru"}}
```

クライアントは、見つかった書体を `@font-face` としてドキュメントの `<head>` の先頭に加えます。書体の名前は `trainlcd-<役割の名前>` です。画面はCSSでこの名前を最初に書き、続けて既定の書体を書きます。書体が選ばれていないときと見つからないときは、`@font-face` を加えないので、次の書体で表示されます。

```css
main { font-family: "trainlcd-rows", "LCD Sans JP", sans-serif; }
```

- 役割の名前は英字で始まる英数字・`_`・`-` の32文字までで、1つの画面に4つまでです。
- 書体のファイルは1つ4 MiBまでです。この大きさは画面のHTMLの4 MiBに数えません。
- 加える `@font-face` は `font-weight: 1 1000` を持ちます。どの太さの文字にも、書体の字形をそのまま使います。
- 通常のプレイヤーが案内設定で書ける役割は、案内設定を持つ同梱の発車標7種の `heading`・`headingEn`・`rows` だけです。そのほかの画面と役割の `fonts` は、管理者が `/cfslcd panel_data` で書きます。

## 入力

HTMLのスクリプト実行前に次の値を設定します。SDKを使わず、通常のJavaScriptからも利用できます。

```js
window.trainlcd = {
  apiVersion: 1, width: 512, height: 256, data: {}, train: null, station: null,
  clock: { source: 'pc', hour: 9, minute: 5, second: 2, text: '09:05:02', navigatorTicks: null, timeZone: 'Asia/Tokyo' }
};
```

`data` は画面ごとに保存された設定用JSONです。`/cfslcd data <座標> <JSON>` は最初の画面を変更し、`/cfslcd panel_data <座標> <画面番号> <JSON>` では1から始まる番号で画面を指定します。最大16 KiB（UTF-8）、ネスト32段、オブジェクトのみです。初回に `trainlcd:update` イベントで通知します。設定を変更すると別のドキュメントへ切り替わります。

`train` は取り付け先の車両の実データです。Createのサーバー側の `Train`・`Navigation`・`ScheduleRuntime` から取得し、5ゲームtickごと（20 TPSで毎秒4回）に配信します。通常設置のLCD、列車以外のからくり、まだ情報を受信していない場合は `null` です。3ゲーム秒間更新を受信しなかった情報も破棄します。ワールド切り替え・切断時には以前の情報を消去します。

更新時には `trainlcd.train` を差し替え、`window` に `CustomEvent('trainlcd:train', {detail: trainlcd.train})` を送ります。ドキュメント、タイマー、JavaScriptの変数は維持されます。

```js
function update(train) {
  const station = train?.currentStation || train?.nextStation;
  document.getElementById('station').textContent = station?.name || station?.filter || '—';
}
update(trainlcd.train);
window.addEventListener('trainlcd:train', event => update(event.detail));
```

## 駅の発車情報

有効な `data.station = {kind: 'name' | 'tag', value: '駅名またはタグUUID', platform: '番線'}` を持つ画面は、列車への取り付けとは独立して `trainlcd.station` を受け取れます。番線は必須で、Navigatorの番線に完全一致する発車情報だけを受け取ります。SDKは `useStation()` / `useLcd().station` を提供します。初期スクリプト実行前から取得でき、変更時は `trainlcd:station` イベントを送ります。JavaScriptの状態を維持し、列車イベントを重複送信しません。

```js
trainlcd.station = {
  target: { key: 'N:1:2中央駅', label: '中央駅', platform: '2' },
  now: 12000,
  status: 'ok',
  entries: [{
    trainId: '列車UUID', name: '列車名', destination: '港', direction: '川崎・横浜',
    service: '快速', serviceColor: '#ee8800ff', platform: '2',
    scheduledTime: '08:00', departureTime: '08:02', departureTick: 12200,
    cancelled: false, delayed: true,
    line: { name: '京浜東北線', color: '#00b2e5ff' }, carriages: 10,
    via: ['川崎', '横浜'],
    approach: { stations: ['大森', '大井町', '品川'], position: 1.5 }
  }]
};
```

| フィールド | 内容 |
| --- | --- |
| `target.platform` | 発車標に設定した番線。設定が有効な発車標だけに返します |
| `destination` | 行先の文字。[運行設定](../railway-line-control.md#運行設定と時刻表)で折返しを指定した列車は、発車方向の折返し駅を使います。折返しのない種別は、以前から保存された固定の行先か次の停車駅を使います。管理側の行先が空の場合は、[時刻表の行先](../train-lcd.md#時刻表での方面と行先)かNavigatorの行先を使います |
| `direction` | この駅で有効な時刻表の方面。末尾の「方面」を除いた文字で、例は `川崎・横浜`。設定のない発車は `null` |
| `line` | Navigatorの路線（名前と `#rrggbbaa` の色）。路線のない列車は `null` |
| `carriages` | Navigatorの両数。不明は `null` |
| `via` | この駅より後の停車駅（Navigatorの経由駅）。最大8駅、順番どおり |
| `stationNames` | この発車標に出てくる駅の[駅名の表記](#駅名の表記)。`entries` の中ではなく `station` の直下にあります |
| `approach` | 列車の行程でこの駅の手前にある駅（`stations`、近い順に最大3駅）と、その中の列車の位置（`position`）。`position` は0がこの駅、kが手前からk番目の駅、k + 0.5がk番目の駅とその1つ手前（この駅寄り）の駅の間。手前の駅より遠い・不明は `null`。Navigatorが行程を持たない列車は `approach: null` |

`station: null` は未設定・未受信・情報の期限切れです。`status` は `ok` / `missing` / `inactive` / `error`。`ok` で `entries: []` は発車予定なしです。`now` と `departureTick` はNavigatorのtickで、Unix時刻ではありません。時刻文字列はNavigatorとDragonLibの設定に従う24時間制 `HH:mm`、取得不能な時刻・種別・色は `null` です。

最大8件、発車予測順、同一列車は先頭1件です。一般的な到着順一覧と順序が異なる場合があります。運休と遅延はNavigatorの値を使います。20ゲームtickごとに更新し、未受信3ゲーム秒で破棄します。対象名・ラベル・列車名などは最大256文字、返信JSONは16 KiB以内に制限します。操作手順は [駅の発車標](departure-boards.md) を参照してください。

## 現在時刻

`trainlcd.clock` は列車情報とは独立しており、駅に設置したLCDでも使えます。クライアントにCreate Railways Navigatorがある場合は、公開APIの `RailwayBackendApi.getCurrentTime()` とDragonLibの設定済み時刻体系を使います。Navigatorの時計と同じ時刻オフセット・1日の長さを反映し、`train.dayTime` から独自に推測しません。

Navigatorがない場合は、そのLCDを見ている**クライアントPCの現地時刻**です。PCの時計・タイムゾーンが違うプレイヤー間では異なる表示になります。対応外のNavigator APIで連携できない場合も、ログに記録してPC時刻へ切り替えます。ブラウザプレビューではPC時刻または明示したモック時刻を使います。

| フィールド | 内容 |
| --- | --- |
| `source` | `createrailwaysnavigator` または `pc` |
| `hour`, `minute`, `second` | 24時間制の時・分・秒。整数 |
| `text` | `09:05:02` のような `HH:mm:ss` |
| `navigatorTicks` | Navigator APIの時刻tick。PC時刻では `null`。Unix時刻ではありません |
| `timeZone` | PCのタイムゾーンID。Navigator時刻では `null` |

初回のスクリプト実行前から取得できます。値が変わると `trainlcd:clock` イベントを送ります。描画は最大10 Hzなので、Minecraft内で速く進む秒をすべて表示する保証はありません。ゲーム内時刻の変更にも追従します。時計の更新で列車の発着イベントやドキュメントの再読み込みは発生しません。

```js
function updateClock(clock) {
  document.getElementById('time').textContent = clock.text;
}
updateClock(trainlcd.clock);
window.addEventListener('trainlcd:clock', event => updateClock(event.detail));
```

SDKでは `getClock()`、`useClock()`、`useLcd().clock` を使えます。

```jsx
import { mount, useClock } from '@trainlcd/sdk';

function Clock() {
  const clock = useClock();
  return <span>{clock.text}</span>;
}
mount(Clock);
```

同梱の `trainlcd:clock` 画面もこのAPIを使います。`text` はNavigatorの12時間表示などの見た目の設定には依存せず、常に24時間制です。12時間表示にする場合は `hour` を画面側で整形してください。

## 列車情報

全フィールドの型は [SDKの型定義](../../web/sdk/index.d.ts) にあります。取得不能な数値を0で代用せず `null` とします。距離はブロック数をメートルとして扱います。速度・秒数は20 tick＝1ゲーム秒で換算し、TPS低下や `/tick rate` に追従する壁時計の秒数ではありません。

| フィールド | 内容 |
| --- | --- |
| `id`, `name` | Createの列車UUID、列車名 |
| `service` | Navigatorの現在の列車カテゴリ。名前・UUID・色。未取得なら `null` |
| `line` | Navigatorの路線。`id`・`name`・`color`（`#rrggbbaa`、未設定は `null`）。路線のない列車は `null` |
| `destination` | 行先。`name` はNavigatorの終着駅のCreateの駅名、`label` は表示する文字、`platform` は終着駅ののりば。[時刻表の行先](../train-lcd.md#時刻表での方面と行先)が有効な間は `custom` が `true` で、`label` はその文字。`custom` が `false` の間の `label` はNavigatorの終着駅の表示名。Navigatorが終着駅を持たない列車に時刻表の行先があるときは、`name` もその文字。行先のない列車は `null` |
| `direction` | 有効な時刻表の方面。末尾の「方面」を除いた文字で、例は `川崎・横浜`。設定のない区間は `null` |
| `display.side`, `display.travelSide` | LCDパネルの左右と、進行方向を基準にした左右 |
| `status` | `at_station`, `departing`, `arriving`, `travelling`, `waiting_signal`, `stopped`, `stalled`, `derailed` |
| `speedMps`, `speedKmh` | 現在速度の絶対値 |
| `signedSpeedMps` | Create内部の向きを保った符号付き速度 |
| `targetSpeedMps`, `maxSpeedMps` | 目標速度、現在の燃料・設定での最高速度 |
| `throttle`, `reversing` | スロットル値、逆方向走行 |
| `automated`, `forwardConductor`, `backwardConductor` | 自動運転中か、各方向の車掌がいるか |
| `derailed`, `stalled` | 脱線、からくり停止・チャンク待ち |
| `carriageCount`, `lengthMeters`, `playerPassengers` | 編成両数、Createが算出する編成長、プレイヤー乗客数 |
| `currentStation` | 停車駅。駅以外で停止している場合は `null` |
| `nextStation` | ナビゲーションの目的駅、または次のスケジュール上の停車指示 |
| `distanceMeters` | 目的駅までの線路沿いの残距離。直線距離ではありません |
| `arrivalSeconds` | 次駅までの予測時間 |
| `arrivalEstimateSource` | `create`＝Createの予測、`current_speed`＝残距離÷現在速度、取得不能なら `null` |
| `departureSeconds` | 停車条件が時間待ちだけの場合の発車までの推定秒数 |
| `lastArrival`, `lastDeparture` | 最後に観測した到着・出発。`station`, `gameTick`, `sequence` を持つ |
| `signal.waiting`, `signal.distanceMeters`, `signal.waitSeconds` | 信号による進路制限、信号までの距離、待機時間 |
| `schedule` | 下記のスケジュール情報 |
| `stationNames` | この列車の情報に出てくる駅の[駅名の表記](#駅名の表記)。駅ブロックの画面で入力した漢字・ひらがな・英語 |
| `carriage.number`, `carriage.index`, `carriage.passengers` | LCDが載った号車番号（1始まり）、配列番号（0始まり）、その車両の乗客エンティティ数 |
| `carriage.x`, `carriage.y`, `carriage.z`, `carriage.dimension` | 車両エンティティの位置とディメンション。LCD自体の座標ではありません |
| `gameTick`, `dayTime`, `tickRate` | 取得時のゲームtick、ワールド時刻、設定されたtick rate |

`Station` は `{id, name, filter, resolved, doors}` です。Createが経路を決めた駅は `resolved: true`。停車中にスケジュールから先読みした駅は `resolved: false`, `id: null` です。ワイルドカード指示では `name: null`、`filter` に `Central*` などの文字列を返します。候補から勝手に1駅を選びません。

`departing` は観測した出発から100 tick未満で走行中、`arriving` は目的駅まで32 m未満で走行中、という表示用の判定です。`waiting_signal` は信号による制限があり停止中の場合です。減速中に信号を検知している場合は `signal.waiting` を確認してください。

到着時間は確約時刻ではありません。Createの予測は速度・残距離・過去の走行実績を利用します。信号制限中、脱線、チャンク待ちでは `arrivalSeconds: null` です。時間以外の停車条件、スケジュール一時停止時は `departureSeconds: null` です。スケジュールもナビゲーションもない手動運転では次駅・残距離・ETAを推測しません。速度、位置、Createに登録された停車駅などは引き続き返します。

発着履歴はワールドを開いてからサーバーが観測したものです。読み込み時点の停車を新しい到着として通知しません。まだ観測していない発着は `null` です。履歴の永続保存、鉄道運行上の遅延、各ドアの実際の開閉状態、実時刻のダイヤは、このAPIには含めません。

号車番号は、そのLCDを含むCreate車両の配列順＋1です。近くの列車から推測せず、取り付け先の車両を使います。逆走しても番号は変えません。例えば `train.carriage.number === 2`、`train.carriageCount === 4` なら「4両編成の2号車」です。編成を組み直した場合はCreateの新しい配列順に従います。

## 駅で開くドアの側

`currentStation.doors` と `nextStation.doors` で、停車駅・次駅の自動開扉設定を取得できます。`schedule.stops[].doors` にも停車指示ごとの情報を入れます。`lastArrival.station.doors` と `lastDeparture.station.doors` は、その発着を観測した時点の情報です。

```js
const station = trainlcd.train?.currentStation ?? trainlcd.train?.nextStation;
const side = station?.doors?.side;
// 例: { mode: 'north', side: 'left', source: 'live' }
```

| フィールド | 内容 |
| --- | --- |
| `mode` | Createの駅ブロックの設定。`north`, `east`, `south`, `west`, `all`, `none` |
| `side` | 駅への進入方向に向かって `left`（左）、`right`（右）、`both`（両側）、`none`（自動開扉なし）。方向設定が進入方向と平行なら `front` / `rear`。向きを判断できなければ `null` |
| `source` | `live`＝読み込み中の駅から取得、`cached`＝その駅で最後に取得した設定 |

左右の基準は、その駅の線路に設定された**進入方向**です。LCDやプレイヤーが向いている方向、駅へ向かう途中の列車の向きではありません。たとえば東向きに入る駅で北側を開ける設定なら `left` です。逆走する列車でも、その駅への進入方向が同じなら左右は変わりません。斜めの線路で左右と前後の判定が同率になる場合は `side: null` にします。

Createの駅ブロックでドアを開く方角を設定してください。初期設定の `all` は `both` になり、前後を含む全方向の自動ドアが対象になります。標準の `create_train_controlling_systems:welcome` 画面は `left` / `right` / `both` / `none` を日本語で案内します。SDKでは `useTrain()` から同じ値を取得できます。

駅の設定を20ゲームtickごとに読み、UUID単位でワールドへ保存します。駅のチャンクを強制的に読み込むことはありません。一度取得した駅は未読み込みでも `source: 'cached'` で返します。未取得の駅は `doors: null` です。停車予定については、列車と同じ線路ネットワーク内で名前・ワイルドカードに一致する駅が1つだけの場合に情報を返します。候補が複数ある場合は `doors: null` になり、Createが次駅を確定すると、その駅の情報を使います。

この値は**駅の自動開扉設定**です。車両に実際にドアがあるか、手動操作されたか、個別に自動動作を無効にしているかは表しません。長い編成が曲線上に停車する場合は、各車両の向きと駅の線路の向きが異なり、実際に動くドアが案内と一致しないことがあります。

## 駅名の表記

Createの駅ブロックの画面で入力した駅名の漢字・ひらがな・英語を、`train.stationNames` と `station.stationNames` で受け取れます。
入力の手順と保存先は[駅名の表記](../train-lcd.md#駅名の表記)を参照してください。

```js
trainlcd.train.stationNames = {
  'Tokyo': { kanji: '東京', kana: 'とうきょう', en: 'Tōkyō' },
  'Ueno': { kanji: '上野', kana: null, en: null }
};

const next = trainlcd.train?.nextStation;
const spelled = trainlcd.train?.stationNames[next?.name ?? next?.filter];
document.getElementById('kana').textContent = spelled?.kana ?? next?.name ?? '';
```

どちらの `stationNames` も、キーが駅を表す文字列、値が `{kanji, kana, en}` のオブジェクトです。
入力していない表記は `null` です。
表記を1つも入力していない駅は `stationNames` に入りません。
入る駅がないときは空のオブジェクト `{}` です。

表 `stationNames` のキーになる文字列

| 場所 | キーになる文字列 |
| --- | --- |
| `train.stationNames` | `currentStation.name`、`nextStation.name`、`destination.name`、`destination.label`、`direction` を区切った各駅名、`lastArrival.station.name`、`lastDeparture.station.name`、`schedule.stops[].filter` |
| `station.stationNames` | `target.label`、`entries[].destination`、`entries[].direction` を区切った各駅名、`entries[].via[]`、`entries[].approach.stations[]` |

キーは、その情報の中で駅を表している文字列そのものです。
サーバーは、その文字列が指すCreateの駅名で表記を引きます。

- `schedule.stops[].filter` は、同じ線路ネットワークで一致する駅が1つだけのときに、その駅の表記を持ちます。複数の駅に一致するワイルドカードのフィルターは表記を持ちません。
- 発車標の文字列がNavigatorの駅タグ名のときは、タグに入っているCreateの駅のうち、その列車が停車する駅の表記です。`target.label` がタグ名のときは、先頭の列車が停車する駅の表記です。
- `entries[].destination` は列車の終着駅の表記です。Navigatorが終着駅を持たない行先の文字列は表記を持ちません。
- 時刻表の行先の文字と、方面を「・」「、」「,」で区切った各部分は、Createの駅名と同じときにその駅の表記を持ちます。

各表記は64文字までです。
列車の情報は全体で16,384文字までなので、サーバーは残りに収まる駅だけを `train.stationNames` へ入れます。
入れる順は、現在駅、次駅、直前の到着駅と出発駅、行先、時刻表の行先と方面の駅、時刻表の停車駅です。
発車標の情報は全体で16 KiBまでです。収まらない発車は、その発車だけが使う駅の表記と一緒に省きます。

SDKの型は `StationSpellings` です。`useTrain()?.stationNames` と `useStation()?.stationNames` で同じ値を取得できます。

## スケジュール

`schedule` は `present`, `paused`, `completed`, `cyclic`, `automatic`, `state`, `entryIndex`, `title`, `stops`, `totalStops`, `truncated` を持ちます。

- `state`：Createの `pre_transit` / `in_transit` / `post_transit`。
- `entryIndex`：タイトル変更・速度変更などを含むCreateのスケジュール全体での現在位置。
- `title`：Createの「時刻表名の変更」指示による現在の表示名。Createは次の駅へ向かう前にこの値を変えます。区間ごとの行先は `destination.label` を使ってください。
- `stops`：停車指示だけを元の順で列挙。各要素は `{entryIndex, filter, learnedTravelSeconds, outgoingColor, doors}`。学習済み所要時間、ドアの設定が取得できない場合はそれぞれ `null`。
- `stops[].outgoingColor` はその駅を発車する区間の路線色（`#rrggbb`）です。境界駅では直通先の色になり、区間の情報がないときは `null` です。
- `totalStops`：全停車指示数。リストは最大64件で、超過時は `truncated: true`。

## SDK

```jsx
import { mount, useTrain, formatDistance, formatDuration } from '@trainlcd/sdk';

function Display() {
  const train = useTrain();
  return <div>
    <h1>{train?.nextStation?.name || '次駅未定'}</h1>
    <p>{formatDistance(train?.distanceMeters)} / 約 {formatDuration(train?.arrivalSeconds)}</p>
  </div>;
}
mount(Display);
```

`useLcd()` は `data` を含む全入力、`useTrain()` は列車情報を返すPreactフックです。フックを使わない場合は `getLcd()` で現在値、`subscribe(listener)` で即時通知＋更新購読ができます。`subscribe` は解除用の関数を返します。

`onTrainEvent('arrival' | 'departure', listener)` は発着の `sequence` を比較して重複通知を避けます。購読開始時や別の列車への切り替えは発着として扱いません。画面が見られていない間は描画が止まるため、全発着を必ず受け取るイベントログとしては使用しないでください。

## 共有・保存・制限

同一HTML＋設定JSON＋車両＋取付側＋画面の大きさのLCDはDOM、JavaScript実行状態、GPUテクスチャを共有します。可変サイズの画面は、パネルの縦横比が違うと共有しません。通常設置・列車以外のからくりでは車両情報のない画面として共有します。車両や取付側が異なるLCD同士は共有しません。左右の基準、Navigatorの導入と種別設定は [LCDの取付側と列車種別](train-integrations.md) を参照してください。APIは読み取り専用で、列車の運転操作は行いません。

JSONは文字列から復号し、JavaScriptのソースとして組み立てません。外部スクリプト、ネットワークアクセス、ローカルファイル読み込みは無効です。Blitz/BoaのDOM・CSSはブラウザーとの完全互換ではありません。

Java側ではサーバースレッドから `LcdBlockEntity#setPanels` で各画面の設定を変更します。`setContent` は最初の画面を変更します。列車データは専用の配信経路を使い、ブロックNBTへ毎tick書き込みません。組立・分解時に画面IDと設定JSONは保持されます。LCDを壊した場合、アイテムには設定を保存しません。
