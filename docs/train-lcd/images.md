# 画像を表示する

LCDの画面IDを `create_train_controlling_systems:images` にすると、静止画・アニメーション画像・CSS背景・CSSアニメーションのサンプルを表示できます。ソースは [web/screens/images](../../web/screens/images/main.jsx) です。

![同梱エンジンによる画像サンプルの描画](images/image-demo.png)

## JSXから使う

画像を `web/` 内へ置き、importします。`npm run dev` 中は画像だけの保存でもブラウザーとゲーム内LCDへ反映されます。`npm run build` では画像も単一HTMLへ埋め込むため、配布先に画像サーバーは不要です。

```jsx
import logo from './assets/logo.svg';
import animation from './assets/route.webp';

export function Display() {
  return <>
    <img class="logo" src={logo} width="128" height="64" alt="路線ロゴ" />
    <img src={animation} style={{ width: '50%', height: 'auto' }} alt="路線案内" />
  </>;
}
```

HTMLテンプレート内の `<img src="./assets/photo.png">`、インラインSVGの `<image href="...">`、SVGファイル内部の相対画像参照も同梱します。相対パスは記述したファイルを基準に解決します。JSXの文字列 `src="./photo.png"` はimportに置き換えてください。JavaScriptで画像を切り替える場合も、各画像をimportして `src` に渡します。

## サイズと配置

HTMLの `width`・`height` とCSSの `width`・`height`・`min-width`・`max-width`・`aspect-ratio` を使えます。px・%・auto、Flex/Grid内のサイズ調整もCSSで指定します。

```css
.logo {
  display: block;
  width: 128px;
  height: 64px;
  max-width: 100%;
  object-fit: contain;
  object-position: center;
}
.photo {
  width: 160px;
  height: 90px;
  object-fit: cover;
  object-position: right center;
  border-radius: 8px;
}
```

`contain` は縦横比を保って全体を収め、`cover` は枠を埋めるように切り抜きます。`fill`・`none`・`scale-down` も使用できます。ドット絵には `image-rendering: pixelated` を指定します。透過PNG・WebP・SVGは背景に重ねられます。

写真のEXIF回転情報は読み込み時に反映します。

CSSファイルの `url()` も自動で同梱します。

```css
.panel {
  background-image: url('./assets/map.svg');
  background-size: cover;
  background-position: center;
  background-repeat: no-repeat;
}
```

背景の `contain`・px・%指定、繰り返し、複数レイヤーもCSSで調整します。

## アニメーション

GIF・アニメーションWebP・APNGは `<img>` とCSS背景で自動再生します。フレームの表示時間・合成・消去方法・ループ回数を画像から読み取り、有限ループは最後のフレームで停止します。同じ画面内の同じ画像はデコード結果と再生時刻を共有します。

画像全体の移動・回転・拡縮・フェードにはCSSを使います。

```css
.logo { animation: float 2s ease-in-out infinite alternate; }
@keyframes float {
  from { transform: translateY(0) rotate(-3deg) scale(.95); opacity: .5; }
  to   { transform: translateY(8px) rotate(3deg) scale(1); opacity: 1; }
}
```

再生速度、遅延、繰り返し回数、方向、`animation-play-state` はCSSアニメーション側の指定です。GIFなどの画像内部の再生をこれらのプロパティで停止・速度変更することはできません。画像側のタイミングは画像編集ツールで設定してください。

インラインSVGはJavaScriptで `fill`、パス、図形の属性を変更できます。外部SVGを `<img>` で読む場合、その内部DOMにはアクセスできません。SVGのマスク・クリップ・グラデーション・パターン・フィルターはresvgで描画します。

## 対応範囲と上限

| 項目 | 対応 |
| --- | --- |
| 静止画 | PNG、JPEG、WebP、GIF、BMP、ICO、SVG |
| アニメーション画像 | GIF、WebP、APNG |
| SVGの動き | 画像全体のCSSアニメーション、インラインSVGのJavaScript属性変更 |
| 単一HTMLを手作業で作る場合 | `data:image/...` URL、インラインSVG |
| 未対応 | AVIF、TIFF、SVGZ、SVGのSMIL、SVG内部のscript、動画、Canvas/WebGL、`picture`/`srcset`による画像選択 |

描画は最大10回/秒です。高フレームレートの画像は経過時間に対応するフレームを表示し、途中のフレームを間引きます。ブラウザーのプレビューより動きが粗くなる場合があります。実際の負荷は表示内容と画面種類数で変わります。

HTMLは画像を含めて4 MiB、ビットマップは各辺2048pxまで、1画面のビットマップとアニメーション全フレームの展開量は合計32 MiBまでです。アニメーションは1画像512フレームまでです。SVG内に埋め込んだ画像にも寸法・展開量の制限があります。SVGの描画キャッシュはプロセス全体で32 MiBまでです。

外部HTTP URLやローカルファイルをゲームから直接読む機能はありません。画像は `web/` 配下から同梱するか、data URLを使用してください。SVGからのファイル参照も無効です。壊れたビットマップや上限を超えた画像はLCDの読み込みエラーになります。SVGはUTF-8で保存してください。SVGの構文エラーはログへ出力され、その画像は表示されません。ビルドエラー時は最後に成功した画面を保持します。

Blitz/Boaは完全なブラウザーではありません。未対応の機能を含むSVGは静止画へ書き出すか、動きをCSS・JavaScriptへ移してください。ブラウザー上の見え方だけで判断せず、`create_train_controlling_systems:images` と同様にゲーム内でも確認してください。
