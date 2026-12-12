# 実機別VVVF音響モデルの試聴

[東洋・京急2100形更新後](toyo_igbt.wav)、[三菱系・E233系1000番台](mitsubishi_igbt_2level.wav)、[東洋GTO・京急1500形120kW車](toyo_gto.wav)、[三菱3レベル・E231系0番台更新前](mitsubishi_igbt_3level.wav)、[東芝3レベル・313系初期車](toshiba_igbt.wav)、[シーメンスGTO・京急新1000形](siemens_gto.wav)、[同・制御表版（0.3.53の音）](siemens_gto_table.wav)、[日立GTO・東急9000系](hitachi_gto.wav)、[三菱3レベルGTO・209系](mitsubishi_gto.wav)、[シーメンスIGBT・京急新1000形](siemens_igbt.wav)、[日立IGBT・E231系1000番台](hitachi_igbt.wav)。各30秒、44.1 kHz / 16 bit / mono。ゲームと同じ合成器から生成し、実車録音は含まない。[採用パターンと未校正部分](../railway-performance.md)、[既存エンジンの帰属・利用条件](../third-party-vvvf.md)。

実際の通勤電車に近い加減速度で、0～24.2秒は3.3 km/h/sで0→80 km/hの力行（10～12秒は低負荷）、2秒惰行、続く20秒は4 km/h/sで80→0 km/hの制動、最後の1秒は無給電（計約47秒）。切替の間隔を実車に近い速さで聞くための合成試験。速度換算・共振等はゲーム校正で、完全な実車音の再現ではない。

再生成は `./gradlew vvvfAudioCheck`。従来の汎用5音源・実機パターン9音源のほか、E235系0番台の**SC104＋MT79**選択式モデルを `build/vvvf-audio/vvvf-sic-e235-mt79.wav`、同じ運転条件の汎用SiC比較音を `vvvf-sic-e235-generic-comparison.wav` として生成します。こちらは0→72km/hを24秒、2秒惰行、72→0km/hを18秒で回生、停止2秒の46秒モデルで、Java実エンジンのPCMを使用。実車録音や試聴V4/V5のWAV波形とは一致しません。
