# LCD画面の開発

Node.js 22以上を用意し、リポジトリのルートで実行します。

```powershell
npm ci
npm run dev
```

[開発プレビュー](http://127.0.0.1:8450) を開きます。別のターミナルからMinecraftを起動します。

```powershell
.\gradlew.bat runClient -PlcdDev
```

`-PlcdDev` を付けた `runClient` はローカル開発サーバーへの接続を有効にします。親MODのソースが隣にない場合は `-PcreatePlantDir=<path>` も指定します。列車に設置済みの `create_frontier_science:welcome` も、そのまま編集中の画面に切り替わります。**HTML・CSS・JS/JSX・依存モジュールを保存すると、ブラウザーとゲーム内LCDが自動更新されます。F3＋Tや再起動は不要です。** 通常、ビルド後1秒程度で反映します。

ソース変更時はWebドキュメント全体を読み直すため、コンポーネントのローカル状態やタイマーはリセットされます。列車情報だけの更新ではリセットされません。ブラウザーは編集できるモック情報、ゲームは実際の列車情報を使用します。ブラウザーのプレビューへ実列車情報を転送する機能はありません。

## プレビューの使い方

画面一覧は日本語名と画面IDを表示し、同梱画面（時計・発車標を含む）を選べます。モックの状態一覧から、走行・停車・接近・逆走・信号待ち・列車なし・京浜東北線の例・WESTビジョン風の例（大阪→新大阪→高槻→京都、快速 米原ゆき）、発車標の通常／遅延／運休・予定なし・読み込み中・取得失敗、LED発車標風（高崎線の例）・フルカラー発車標風（京浜東北線 蒲田の例）を切り替えます。状態を切り替えると、以前の駅の返信は残りません。

パネルサイズを512×256・1024×256・512×512に切り替え、可変画面の横長と縦長の配置と、固定画面の黒帯を確認できます。「PC時刻」または固定したNavigatorモック時刻を使います。JSONも直接編集でき、モック時刻を消すとPC時刻へ戻ります。ここでのNavigator情報はサンプルで、実際のサーバーへ問い合わせません。ゲーム内のBlitzとブラウザーでは対応するCSSが異なるため、仕上げはMinecraftでも確認してください。

## 編集するファイル

```text
web/
├── screens.json             画面IDと入口ファイル
├── screens/
│   ├── index.html           HTMLテンプレート
│   ├── welcome/             駅案内（main.jsx、style.css）
│   ├── telemetry/           速度・車両情報（main.jsx、style.css）
│   ├── keihin-tohoku/       京浜東北線E233系1000番台（main.jsx、route.js、style.css）
│   ├── west-vision/         JR西日本WESTビジョン風（main.jsx、route.js、style.css。駅の照合はkeihin-tohoku/route.jsを共用）
│   ├── jre-led/             JR東日本LED発車標風（main.jsx、style.css）
│   ├── jre-lcd/             JR東日本フルカラー発車標風（main.jsx、style.css）
│   └── shared/              共用の日本語フォント（fonts.css、fonts/）とJR東日本風発車標の共通処理（jre-board.js）
├── sdk/                    @trainlcd/sdk と型定義
├── preview/                ブラウザーの開発画面・モック情報
├── tools/                  esbuildによるビルド・開発サーバー
└── test/                   SDKとバンドル処理のテスト
```

UIライブラリはPreact 10、バンドラーはesbuildです。両方MITライセンスで、依存版を `package-lock.json` に固定しています。独自の仮想DOMを作らず、SDKは列車情報の購読、Preactフック、表示用の整形関数に絞っています。JSX/TSXの変換とモジュールの結合はesbuildが担当します。TypeScriptの型チェックはビルド処理には含まれません。

HTMLには `<!-- trainlcd:style -->` と `<!-- trainlcd:script -->`、描画先の `<div id="app"></div>` を置きます。JavaScriptからCSS・画像をimportすると、単一HTMLへ埋め込みます。HTMLの画像参照やCSSの `url()`、画像の保存時の自動更新にも対応します。指定方法は [画像表示](images.md) を参照してください。外部URLへのアクセスは対象外です。

フォントは、`web/` 配下のTrueType（`.ttf`）・OpenType（`.otf`）をCSSの `@font-face` から `url()` で参照すると埋め込めます（1ファイル4 MiBまで。HTML全体の4 MiBにも数えます）。描画エンジン（Blitz）は、`format()` を**引用符なしのキーワード**で書いた場合だけ埋め込みフォントを読みます。`format("truetype")` のように引用符で囲むと読まれず、端末のフォントで表示されます。WOFF・WOFF2には対応していません。

```css
@font-face { font-family: "My Sans"; font-weight: 700; src: url("./fonts/my-sans-bold.ttf") format(truetype); }
```

フォントを同梱するときは、そのライセンスが再配布を認めているか確認し、ライセンス文を `licenses/` へ置きます。HTMLに埋め込まず、プレイヤーがリソースパックから選んだ書体を使う方法もあります。[書体](web-api.md#書体)を参照してください。

## 画面を増やす

`web/screens/my-display/main.jsx` とCSSを作り、`web/screens.json` に追加します。

```json
{
  "create_frontier_science:welcome": { "entry": "screens/welcome/main.jsx", "template": "screens/index.html" },
  "railway:platform": { "entry": "screens/my-display/main.jsx", "template": "screens/index.html" }
}
```

開発サーバーはこの設定ファイルの変更も読み直します。LCDを右クリックして `railway:platform` を選ぶと、その画面を表示します。列車では組み立て前に画面IDを選んでください。複数種類の画面を同時に使用できます。

コード例と全列車情報は [Web API](web-api.md) を参照してください。SDKを使わず、単一HTMLをリソースパックへ置く方法も引き続き使えます。

## 配布

```powershell
npm run build
```

`build/lcd-screens-pack/` が通常のリソースパックになります。このフォルダーを各クライアントの `resourcepacks/` へコピーして有効化します。開発サーバー、Node.js、SDKを利用者のPCで起動する必要はありません。

Mod同梱のサンプル画面を更新する場合は次を実行します。生成済みHTMLはリポジトリに含めているため、通常のModビルドだけならNode.jsは不要です。

```powershell
npm run build:mod
.\gradlew.bat build
```

`src/main/resources/assets/create_frontier_science/screens/` の同梱HTMLは生成物です。変更は `web/screens/` 側で行ってください。

CFSに同梱する液晶画面の新規制作・デザイン変更では、実ゲームで撮影したスクリーンショットを `docs/images/` に収録し、該当するGitHubの機能別文書に埋め込みます。 [開発規約](../../AGENTS.md#文書と検証)

同梱画面のNoto Sans JPは、Minecraftの液晶表示が使うJAR内のフォントを共用します。Mod向けの生成時はHTML中のフォントを参照に置き換え、描画や内蔵画面の共有用コピーを作るときに元のデータURLに戻します。通常の `npm run build` と開発サーバーは、従来どおりフォントを埋め込んだ単一HTMLを出力します。

## 接続範囲とエラー

開発サーバーは `127.0.0.1:8450` だけで待ち受けます。ModのHTTP取得もこの宛先に固定します。外部サイトからの要求を拒否し、Minecraftの描画スレッドでは通信しません。

通常の配布JARでは開発接続は無効です。配布JARでローカル開発する場合だけ、クライアントのJava起動引数に `-Dcreatefrontier.lcdDev=true` を追加します。`npm run dev` を止めた場合、クライアントは最後に成功した画面を保持します。

ビルドエラーはターミナルとプレビューに表示し、最後に成功した画面を維持します。実行時エラーはMinecraftの `logs/latest.log` に出ます。画面を修正して保存すれば再読み込みできます。エンジンの描画失敗や同じ内容の再試行にはF3＋Tも使えます。

画面数・HTMLの上限は [Web API](web-api.md)、画像の上限は [画像表示](images.md) を参照してください。簡単なテキスト・Flexレイアウトから始め、Blitz上でも表示を確認してください。LCDは表示専用で、ゲーム内でWebボタンをクリックする操作には対応しません。

<a id="windows-cross-build"></a>
## LinuxからWindows x64用JARを生成する

Rust 1.95以上、Java 21、MinGW-w64のx86_64 GCC・binutils・ヘッダーとライブラリが必要です。まず通常のLinuxビルドでJava・描画処理の試験を行い、別途Windows用JARを生成します。

```bash
rustup target add x86_64-pc-windows-gnu
CARGO_TARGET_X86_64_PC_WINDOWS_GNU_LINKER=x86_64-w64-mingw32-gcc \
CC_x86_64_pc_windows_gnu=x86_64-w64-mingw32-gcc \
AR_x86_64_pc_windows_gnu=x86_64-w64-mingw32-ar \
CARGO_TARGET_X86_64_PC_WINDOWS_GNU_RUSTFLAGS='-C target-feature=+crt-static -C link-arg=-static' \
./gradlew --no-daemon clean jar -PlcdCrossWindows=true
```

`clean`は前のOS向けのファイルがリソースへ残るのを防ぎます。`build/libs/` の配布JARには、`create_frontier_science/native/windows-x86_64/trainlcd-renderer.exe.xz` と展開後のSHA-256を収録します。GNUランタイムは静的リンクします。Windows/MSVCで直接ビルドした場合や、Linuxなどで自分のOS向けにビルドした場合も同じ圧縮・展開の仕組みを使います。

クライアントは液晶を最初に描画するとき、同梱したデコーダーで実行ファイルをゲームディレクトリの `create_frontier_science/lcd_renderer/` に展開します。展開したバイナリはSHA-256を照合して再利用するため、追加のダウンロードや解凍ツールは不要です。 [XZ for Java](https://tukaani.org/xz/java.html)

このJARのWindows実行ファイルはLinuxでは起動できないため、交差生成時は`build`ではなく`jar`を使います。Windowsでの実行試験とは区別し、`file`やMinGWの`objdump -p`でx86-64形式・DLL依存・同梱パスを確認してください。サーバーは描画エンジンを起動しません。

固定した描画依存の`ps-boa-engine 1.1.4`はmatch内のif-let guardを使用するため、Rust 1.95以上が必要です。[Rust公式の安定化記録](https://blog.rust-lang.org/2026/04/16/Rust-1.95.0/)を参照。1.91では実際に依存のコンパイルが失敗することを確認しています。

## デザイナーのGPU確認

`mc-debug ./gradlew --no-daemon -PlcdUiCheck=true runClient` は、開発用の `cfs-lcd-ui-check` ワールドで空手の右クリックイベントからUIを開きます。この検証用ワールドを事前に用意してください。通常起動では検証処理を登録しません。

F4は幅32の確定を実際のクライアント送信・サーバー応答で確認し、幅36のキャンセルが保存されないことを検査します。F5は3D、F6はデザイナー、F7は画面一覧、F8は駅設定、F9はプリセット、F10はサーバー画面、F12は表示設定を開きます。F2でスクリーンショットを保存できます。検証用のキーと設備の自動配置はこの起動オプションだけで有効です。
