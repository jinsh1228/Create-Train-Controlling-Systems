export const SCREEN_NAMES = {
  'create_train_controlling_systems:display_list': '運行管理の盤面（表示一覧）',
  'create_train_controlling_systems:welcome': '標準車内案内', 'create_train_controlling_systems:keihin_tohoku': '京浜東北線 E233系',
  'create_train_controlling_systems:west_vision': 'JR西日本 WESTビジョン風',
  'create_train_controlling_systems:telemetry': '車両情報', 'create_train_controlling_systems:images': '画像サンプル',
  'create_train_controlling_systems:clock': '時計', 'create_train_controlling_systems:departures': '駅の発車案内',
  'create_train_controlling_systems:jre_led_departures': 'JR東日本 LED発車標風',
  'create_train_controlling_systems:jre_lcd_departures': 'JR東日本 フルカラー発車標風',
  'create_train_controlling_systems:jrw_led_departures': 'JR西日本 LED発車標風',
  'create_train_controlling_systems:jre_led_platform_departures': 'JR東日本 LED発車標風（番線入り）',
  'create_train_controlling_systems:nankai_lcd_departures': '南海 フルカラー発車標風',
  'create_train_controlling_systems:hanshin_lcd_departures': '阪神 フルカラー発車標風',
  'create_train_controlling_systems:nankai_lcd_concourse': '南海 大型発車標風（駅全体）',
  'create_train_controlling_systems:osaka_metro_lcd_departures': '大阪メトロ 中央線 LED発車標風',
};

export const PRESETS = [
  { id: 'moving', label: '走行中', group: '車内案内' },
  { id: 'stopped', label: '駅に停車', group: '車内案内' },
  { id: 'arriving', label: '駅に接近', group: '車内案内' },
  { id: 'reversing', label: '逆走', group: '車内案内' },
  { id: 'signal', label: '信号待ち', group: '車内案内' },
  { id: 'unlinked', label: '列車なし', group: '車内案内' },
  { id: 'keihin', label: '京浜東北線の走行例', group: '車内案内', screen: 'create_train_controlling_systems:keihin_tohoku' },
  { id: 'west-vision', label: 'WESTビジョン風の走行例', group: '車内案内', screen: 'create_train_controlling_systems:west_vision' },
  { id: 'departures', label: '通常・遅延・運休', group: '駅の発車案内', screen: 'create_train_controlling_systems:departures' },
  { id: 'departures-empty', label: '発車予定なし', group: '駅の発車案内', screen: 'create_train_controlling_systems:departures' },
  { id: 'departures-loading', label: '読み込み中', group: '駅の発車案内', screen: 'create_train_controlling_systems:departures' },
  { id: 'departures-missing', label: '駅が見つからない', group: '駅の発車案内', screen: 'create_train_controlling_systems:departures' },
  { id: 'departures-inactive', label: '運行情報を利用できない', group: '駅の発車案内', screen: 'create_train_controlling_systems:departures' },
  { id: 'departures-error', label: '取得エラー', group: '駅の発車案内', screen: 'create_train_controlling_systems:departures' },
  { id: 'jre-led', label: 'LED発車標風（高崎線の例）', group: '駅の発車案内', screen: 'create_train_controlling_systems:jre_led_departures' },
  { id: 'jre-lcd', label: 'フルカラー発車標風（京浜東北線 蒲田の例）', group: '駅の発車案内', screen: 'create_train_controlling_systems:jre_lcd_departures' },
  { id: 'jrw-led', label: 'JR西日本 LED発車標風（大阪環状線 大阪の例）', group: '駅の発車案内', screen: 'create_train_controlling_systems:jrw_led_departures' },
  { id: 'jrw-led-notices', label: 'JR西日本 LED発車標風（停車中・電車がまいります）', group: '駅の発車案内', screen: 'create_train_controlling_systems:jrw_led_departures' },
  { id: 'jrw-led-approach', label: 'JR西日本 LED発車標風（手前の駅が1つ）', group: '駅の発車案内', screen: 'create_train_controlling_systems:jrw_led_departures' },
  { id: 'jrw-led-leaving', label: 'JR西日本 LED発車標風（まもなく発車）', group: '駅の発車案内', screen: 'create_train_controlling_systems:jrw_led_departures' },
  { id: 'nankai-lcd', label: '南海 フルカラー発車標風（新今宮 3番線の例）', group: '駅の発車案内', screen: 'create_train_controlling_systems:nankai_lcd_departures' },
  { id: 'nankai-lcd-arriving', label: '南海 フルカラー発車標風（まもなく到着）', group: '駅の発車案内', screen: 'create_train_controlling_systems:nankai_lcd_departures' },
  { id: 'nankai-lcd-leaving', label: '南海 フルカラー発車標風（まもなく発車）', group: '駅の発車案内', screen: 'create_train_controlling_systems:nankai_lcd_departures' },
  { id: 'osaka-metro-lcd', label: '大阪メトロ 中央線風（堺筋本町の例。次の電車）', group: '駅の発車案内', screen: 'create_train_controlling_systems:osaka_metro_lcd_departures' },
  { id: 'osaka-metro-lcd-arriving', label: '大阪メトロ 中央線風（電車にごちゅうい）', group: '駅の発車案内', screen: 'create_train_controlling_systems:osaka_metro_lcd_departures' },
  { id: 'osaka-metro-lcd-leaving', label: '大阪メトロ 中央線風（電車が発車します）', group: '駅の発車案内', screen: 'create_train_controlling_systems:osaka_metro_lcd_departures' },
  { id: 'hanshin-lcd', label: '阪神 フルカラー発車標風（甲子園の例）', group: '駅の発車案内', screen: 'create_train_controlling_systems:hanshin_lcd_departures' },
  { id: 'nankai-concourse', label: '南海 大型発車標風（難波 1〜4番線の例）', group: '駅の発車案内', screen: 'create_train_controlling_systems:nankai_lcd_concourse' },
  { id: 'jre-led-platform', label: 'JR東日本 LED発車標風・番線入り（東海道線 東京の例）', group: '駅の発車案内',
    screen: 'create_train_controlling_systems:jre_led_platform_departures' },
];

export const SAMPLE_CLOCK = { source: 'createrailwaysnavigator', hour: 8, minute: 0, second: 0,
  text: '08:00:00', navigatorTicks: 12000, timeZone: null };

/**
 * Reproduces the game's fixed viewport or opt-in panel-shaped viewport: 512x256, with either the width or the height
 * grown up to 2048 in steps of 8.
 */
export function previewViewport(html, requestedWidth = 512, requestedHeight = 256) {
  const flexible = (html.match(/<meta\s[^>]*>/gi) ?? []).some(tag =>
    /name\s*=\s*["']?trainlcd-viewport["'\s/>]/i.test(tag)
    && /content\s*=\s*["']?flexible["'\s/>]/i.test(tag));
  const width = Number(requestedWidth), height = Number(requestedHeight);
  const valid = (value, least) => Number.isInteger(value) && value >= least && value <= 2048 && value % 8 === 0;
  return flexible && valid(width, 512) && valid(height, 256) && (width === 512 || height === 256)
    ? { width, height, flexible } : { width: 512, height: 256, flexible };
}

const entry = (index, fields) => ({ trainId: `preview-${index}`, name: null, service: '普通', serviceColor: null,
  platform: '1', delayed: false, cancelled: false, line: null, carriages: null, via: [], approach: null, ...fields });

/** Departures shaped after the reference photographs of the two JR East style boards. */
const JRE_SAMPLES = {
  'jre-led': () => ({
    data: { station: { kind: 'name', value: '大宮', platform: '1' },
      line: { name: '高崎線', en: 'Takasaki Line', color: '#f68b1e' },
      direction: '大宮・東京・新宿・横浜方面', directionEn: 'for Ōmiya, Tōkyō, Shinjuku & Yokohama' },
    train: null, clock: { ...SAMPLE_CLOCK, hour: 20, minute: 0, text: '20:00:00' },
    station: { target: { key: 'n:大宮', label: '大宮' }, now: 12000, status: 'ok', entries: [
      entry(0, { destination: '熱海', service: '普通', platform: '2', scheduledTime: '20:04', departureTime: '20:04', departureTick: 12800,
        line: { name: '湘南新宿ライン', color: '#f15a22ff' }, carriages: 10 }),
      entry(1, { destination: '小田原', service: '普通', platform: '7', scheduledTime: '20:12', departureTime: '20:12', departureTick: 14400,
        line: { name: '上野東京ライン', color: '#3cb371ff' }, carriages: 10 }),
      entry(2, { destination: '平塚', service: '普通', platform: '7', scheduledTime: '20:24', departureTime: '20:24', departureTick: 16800,
        line: { name: '湘南新宿ライン', color: '#f15a22ff' }, carriages: 10 }),
    ] },
  }),
  'jrw-led': () => ({
    data: { station: { kind: 'name', value: '大阪', platform: '1' },
      line: { name: '大阪環状線（内回り）', en: 'Ōsaka Loop Line', letter: 'O', color: '#e60012' },
      through: [{ letter: 'P', color: '#1d4fa0' }, { letter: 'Q', color: '#00a050' }, { letter: 'R', color: '#f08300' },
        { letter: 'S', color: '#0075c2' }],
      direction: '西九条・新今宮・天王寺・ユニバーサルシティ・奈良・関西空港・和歌山 方面',
      directionEn: 'for Nishikujō, Shin-Imamiya, Tennōji, Universal-city, Nara, Kansai-airport, Wakayama' },
    train: null, clock: { ...SAMPLE_CLOCK, hour: 6, minute: 0, text: '06:00:00' },
    station: { target: { key: 'n:大阪', label: '大阪' }, now: 12000, status: 'ok', entries: [
      entry(0, { destination: '関西空港・海南', service: '関空/紀州路快速', serviceColor: '#f39800ff', scheduledTime: '06:06',
        departureTime: '06:06', departureTick: 12600, carriages: 8, via: ['西九条', '天王寺'],
        approach: { stations: ['天満', '桜ノ宮', '京橋'], position: 2 } }),
      entry(1, { destination: '大阪', service: '普通', serviceColor: '#ffffffff', scheduledTime: '06:09', departureTime: '06:09',
        departureTick: 13200, carriages: 8, via: ['西九条', '新今宮', '天王寺'] }),
      entry(2, { destination: '大阪', service: '普通', serviceColor: '#ffffffff', scheduledTime: '06:15', departureTime: '06:17',
        departureTick: 14400, delayed: true, carriages: 8, via: ['西九条', '新今宮', '天王寺'] }),
      entry(3, { destination: '奈良', service: '区間快速', serviceColor: '#f39800ff', scheduledTime: '06:22', departureTime: '06:22',
        departureTick: 15600, carriages: 8, via: ['天王寺'] }),
    ] },
  }),
  'jre-led-platform': () => ({
    data: { station: { kind: 'name', value: '東京', platform: '1' }, platform: '10',
      line: { name: '東海道線', en: 'Tōkaidō Line', letter: 'JT', color: '#f68b1e' },
      direction: '横浜・小田原・熱海・伊東方面／踊り子',
      directionEn: 'for Yokohama, Odawara, Atami & Itō / Limited Express Odoriko' },
    train: null, clock: { ...SAMPLE_CLOCK, hour: 12, minute: 10, text: '12:10:00' },
    station: { target: { key: 'n:東京', label: '東京' }, now: 12000, status: 'ok', entries: [
      entry(0, { name: 'ときわ64号', destination: '品川', service: '特急', serviceColor: '#e60012ff', platform: '10',
        scheduledTime: '12:14', departureTime: '12:14', departureTick: 12600, carriages: 10 }),
      entry(1, { name: 'Unnamed Train', destination: '平塚', service: '普通', serviceColor: '#ff3030ff', platform: '10',
        scheduledTime: '12:17', departureTime: '12:17', departureTick: 13600, carriages: 15 }),
    ] },
  }),
  'nankai-lcd': () => ({
    data: { station: { kind: 'name', value: '新今宮', platform: '3' }, platform: '3',
      line: { name: '南海線', en: 'Nankai Line', letter: 'NK', color: '#f08300' },
      direction: '和歌山市・関西空港方面', directionEn: 'for Wakayamashi, Kansai-Airport',
      stations: [{ name: '難波', en: 'Namba', number: '01' }, { name: '天下茶屋', en: 'Tengachaya', number: '05' }, { name: '堺', en: 'Sakai', number: '11' },
        { name: '岸和田', en: 'Kishiwada', number: '24' }, { name: '泉佐野', en: 'Izumisano', number: '30' },
        { name: 'りんくうタウン', en: 'Rinku Town', number: '31' }, { name: '関西空港', en: 'Kansai-Airport', number: '32' },
        { name: '和歌山市', en: 'Wakayamashi', number: '45' }] },
    train: null, clock: { ...SAMPLE_CLOCK, hour: 14, minute: 5, text: '14:05:00' },
    station: { target: { key: 'n:新今宮', label: '新今宮' }, now: 12000, status: 'ok', entries: [
      entry(0, { name: 'ラピートβ41号', destination: '関西空港', service: '特急', serviceColor: '#e60033ff', platform: '3',
        scheduledTime: '14:07', departureTime: '14:07', departureTick: 13000, carriages: 6,
        via: ['天下茶屋', '堺', '岸和田', '泉佐野', 'りんくうタウン'],
        approach: { stations: ['難波'], position: 0.5 } }),
      entry(1, { destination: '関西空港', service: '空港急行', serviceColor: '#f08300ff', platform: '3',
        scheduledTime: '14:10', departureTime: '14:10', departureTick: 13200, carriages: 8 }),
      entry(2, { destination: '和歌山市', service: '普通', serviceColor: '#ffffffff', platform: '3',
        scheduledTime: '14:12', departureTime: '14:14', departureTick: 13800, delayed: true, carriages: 4 }),
    ] },
  }),
  // the first train on its last stretch in, then standing at the platform
  'nankai-lcd-arriving': () => nankaiFirst({ arriving: true }),
  // two trains at the board's platforms: the first standing, the next on its last stretch in; then the first leaving
  'jrw-led-notices': () => jrwFirst({ standing: true }, { arriving: true }),
  'jrw-led-approach': () => {
    const sample = JRE_SAMPLES['jrw-led']();
    sample.station.entries[0] = { ...sample.station.entries[0], approach: { stations: ['大平台'], position: 0.5 } };
    return sample;
  },
  'jrw-led-leaving': () => jrwFirst({ standing: true, leaving: true }, {}),
  'nankai-lcd-leaving': () => nankaiFirst({ standing: true, leaving: true, approach: { stations: ['難波'], position: 0 } }),
  'osaka-metro-lcd': () => ({
    // The Create station is named with its number; the kanji entered at the station block is what the board shows.
    data: { station: { kind: 'name', value: 'C17 堺筋本町', platform: '1' },
      line: { name: '中央線', en: 'Chuo Line', letter: 'C', color: '#0a9e6d' },
      stations: [{ name: '森ノ宮', en: 'Morinomiya', number: '19' }, { name: '谷町四丁目', en: 'Tanimachi 4-chome', number: '18' },
        { name: '堺筋本町', en: 'Sakaisuji-Hommachi', number: '17' }, { name: 'コスモスクエア', en: 'Cosmosquare', number: '10' }] },
    train: null, clock: { ...SAMPLE_CLOCK, hour: 9, minute: 17, second: 20, text: '09:17:20' },
    station: { target: { key: 'n:C17 堺筋本町', label: 'C17 堺筋本町' }, now: 12000, status: 'ok',
      stationNames: { 'C17 堺筋本町': { kanji: '堺筋本町', kana: 'さかいすじほんまち', en: 'Sakaisuji-Hommachi' }, コスモスクエア: { kanji: 'コスモスクエア', kana: 'こすもすくえあ', en: 'Cosmosquare' } },
      entries: [
        entry(0, { destination: 'コスモスクエア', service: '普通', platform: '1', scheduledTime: '09:19', departureTime: '09:19',
          departureTick: 12600, carriages: 6, via: ['本町', '阿波座', '九条', '弁天町', '朝潮橋', '大阪港'],
          approach: { stations: ['谷町四丁目'], position: 1 } }),
        entry(1, { destination: 'コスモスクエア', service: '普通', platform: '1', scheduledTime: '09:23', departureTime: '09:23',
          departureTick: 13400, carriages: 6 }),
      ] },
  }),
  'osaka-metro-lcd-arriving': () => nankaiFirst({ arriving: true }, 'osaka-metro-lcd'),
  'osaka-metro-lcd-leaving': () => nankaiFirst({ standing: true, leaving: true, approach: { stations: ['谷町四丁目'], position: 0 } }, 'osaka-metro-lcd'),
  'hanshin-lcd': () => ({
    data: { station: { kind: 'name', value: '甲子園' }, platform: '1・2/3・4',
      line: { name: '本線', en: 'Main Line', letter: 'HS', color: '#1d3fd1' },
      direction: '難波・大阪(梅田)方面／神戸・姫路方面',
      stations: [{ name: '大阪梅田', en: 'Osaka-Umeda', number: '01' }, { name: '尼崎', en: 'Amagasaki', number: '09' },
        { name: '大物', en: 'Daimotsu', number: '08' }, { name: '甲子園', en: 'Koshien', number: '14' },
        { name: '西宮', en: 'Nishinomiya', number: '17' }, { name: '御影', en: 'Mikage', number: '26' },
        { name: '神戸三宮', en: 'Kobe-Sannomiya', number: '32' }, { name: '大阪難波', en: 'Osaka-Namba', number: '41' },
        { name: '山陽姫路', en: 'Sanyo-Himeji', number: 'SY43' }, { name: '東須磨', en: 'Higashisuma', number: 'SY02' }],
      services: [{ name: '直通特急', en: 'LTD.EXP.' }] },
    train: null, clock: { ...SAMPLE_CLOCK, hour: 17, minute: 38, text: '17:38:00' },
    station: { target: { key: 'n:甲子園', label: '甲子園' }, now: 12000, status: 'ok', entries: [
      entry(0, { destination: '大阪梅田', service: '急行', serviceColor: '#e39a12ff', platform: '1',
        scheduledTime: '17:40', departureTime: '17:40', departureTick: 12800, carriages: 6, via: ['尼崎', '野田'] }),
      entry(1, { destination: '山陽姫路', service: '直通特急', serviceColor: '#dd2a24ff', platform: '4',
        scheduledTime: '17:41', departureTime: '17:41', departureTick: 13000, carriages: 6, via: ['西宮', '芦屋', '御影', '神戸三宮', '元町', '明石'] }),
      entry(2, { destination: '大物', service: '普通', serviceColor: '#ffffffff', platform: '2',
        scheduledTime: '17:42', departureTime: '17:47', departureTick: 13500, delayed: true, carriages: 4 }),
      entry(3, { destination: '東須磨', service: '普通', serviceColor: '#ffffffff', platform: '3',
        scheduledTime: '17:44', departureTime: '17:44', departureTick: 13600, carriages: 4 }),
      entry(4, { destination: '大阪難波', service: '快速急行', serviceColor: '#3aa6e8ff', platform: '1',
        scheduledTime: '17:50', departureTime: '17:50', departureTick: 14200, carriages: 8 }),
      entry(5, { destination: '西宮', service: '普通', serviceColor: '#ffffffff', platform: '3',
        scheduledTime: '17:49', departureTime: '17:49', departureTick: 14000, carriages: 4 }),
    ] },
  }),
  'nankai-concourse': () => {
    const trains = [
      ['15:00', '高野山', '特急', '#e60033ff', '4', 'こうや1号', ['新今宮', '天下茶屋', '堺東', '金剛', '河内長野', '林間田園都市', '橋本', '極楽橋']],
      ['15:02', '林間田園都市', '区間急行', '#1d9f3aff', '3', null, ['新今宮', '天下茶屋', '堺東', '北野田']],
      ['15:03', '河内長野', '各停', '#ffffffff', '1', null, []],
      ['15:08', '和泉中央', '準急', '#1d3fd1ff', '2', null, ['新今宮', '天下茶屋', '堺東']],
      ['15:11', '河内長野', '各停', '#ffffffff', '1', null, []],
      ['15:16', '橋本', '快速急行', '#f08300ff', '4', null, ['新今宮', '天下茶屋', '堺東', '北野田', '金剛', '河内長野', '三日市町', '林間田園都市']],
      ['15:18', '和泉中央', '各停', '#ffffffff', '2', null, []],
      ['15:22', '林間田園都市', '急行', '#f08300ff', '3', null, ['新今宮', '天下茶屋', '堺東', '北野田', '金剛', '河内長野']],
      ['15:25', '河内長野', '各停', '#ffffffff', '1', null, []],
      ['15:30', '極楽橋', '特急', '#e60033ff', '4', 'こうや3号', ['新今宮', '天下茶屋', '堺東', '河内長野', '橋本']],
      ['15:33', '和泉中央', '準急', '#1d3fd1ff', '2', null, ['新今宮', '天下茶屋', '堺東']],
      ['15:35', '河内長野', '各停', '#ffffffff', '1', null, []],
    ];
    return {
      data: { station: { kind: 'name', value: '難波', platform: '1,2,3,4' },
        line: { name: '高野線・泉北高速線', en: 'KOYA LINE / SEMBOKU', letter: 'NK', color: '#008f4cff' },
        stations: [{ name: '新今宮', en: 'Shin-Imamiya', number: '03' }, { name: '天下茶屋', en: 'Tengachaya', number: '05' },
          { name: '堺東', en: 'Sakaihigashi', number: '56' }, { name: '北野田', en: 'Kitanoda', number: '63' },
          { name: '金剛', en: 'Kongo', number: '66' }, { name: '河内長野', en: 'Kawachinagano', number: '69' },
          { name: '三日市町', en: 'Mikkaichicho', number: '70' }, { name: '林間田園都市', en: 'Rinkan-Den-en-Toshi', number: '75' },
          { name: '橋本', en: 'Hashimoto', number: '77' }, { name: '極楽橋', en: 'Gokurakubashi', number: '86' },
          { name: '高野山', en: 'Koyasan', number: '87' }, { name: '和泉中央', en: 'Izumi-Chuo', number: 'SB06' }] },
      train: null, clock: { ...SAMPLE_CLOCK, hour: 14, minute: 58, text: '14:58:00' },
      station: { target: { key: 'N7:1,2,3,4n:難波', label: '難波' }, now: 12000, status: 'ok', entries: trains.map(([time, destination, service, color, platform, name, via], index) =>
        entry(index, { name, destination, service, serviceColor: color, platform, scheduledTime: time, departureTime: index === 4 ? '15:13' : time,
          delayed: index === 4, departureTick: 12600 + index * 600, carriages: 8, via })) },
    };
  },
  'jre-lcd': () => ({
    data: { station: { kind: 'name', value: '蒲田', platform: '1' } },
    train: null, clock: { ...SAMPLE_CLOCK, hour: 9, minute: 40, text: '09:40:00' },
    station: { target: { key: 'n:蒲田', label: '蒲田' }, now: 12000, status: 'ok', entries: [
      entry(0, { destination: '磯子', service: '各駅停車', scheduledTime: '09:43', departureTime: '09:43', departureTick: 12600,
        line: { name: '京浜東北線', color: '#00b2e5ff' }, carriages: 10, via: ['川崎', '横浜', '桜木町', '関内'],
        approach: { stations: ['大森', '大井町', '品川'], position: 1 } }),
      entry(1, { destination: '大船', service: '各駅停車', scheduledTime: '09:47', departureTime: '09:48', departureTick: 13600,
        delayed: true, line: { name: '京浜東北線', color: '#00b2e5ff' }, carriages: 10, via: ['川崎', '横浜', '桜木町', '関内'],
        approach: { stations: ['大森', '大井町', '品川'], position: 2.5 } }),
    ] },
  }),
};

function nankaiFirst(change, preset = 'nankai-lcd') {
  const sample = JRE_SAMPLES[preset]();
  sample.station.entries[0] = { ...sample.station.entries[0], ...change };
  return sample;
}

function jrwFirst(first, second) {
  const sample = JRE_SAMPLES['jrw-led']();
  const [a, b] = sample.station.entries;
  sample.station.entries[0] = { ...a, ...first, approach: { stations: ['天満', '桜ノ宮', '京橋'], position: 0 } };
  sample.station.entries[1] = { ...b, ...second };
  return sample;
}

/** Each preset starts clean, so switching modes never keeps another station's response. */
export function makeMock(initial, preset, screen = '') {
  if (JRE_SAMPLES[preset]) return JRE_SAMPLES[preset]();
  if (preset.startsWith('departures')) {
    const entries = [
      { name: '快速101', destination: '港', service: '快速', serviceColor: '#f6b85b', platform: '1',
        scheduledTime: '08:03', departureTime: '08:03', departureTick: 15600, cancelled: false, delayed: false },
      { name: '普通103', destination: '鋳造所', service: '普通', serviceColor: '#92d8e2', platform: '2',
        scheduledTime: '08:05', departureTime: '08:08', departureTick: 21600, cancelled: false, delayed: true },
      { name: '急行105', destination: '中央', service: '急行', serviceColor: '#b8c4ff', platform: '3',
        scheduledTime: '08:10', departureTime: '08:10', departureTick: 24000, cancelled: true, delayed: false },
      { name: '普通107', destination: '森', service: '普通', serviceColor: '#92d8e2', platform: null,
        scheduledTime: '08:15', departureTime: null, departureTick: 30000, cancelled: false, delayed: false },
    ].map((entry, index) => ({ trainId: `preview-${index}`, ...entry }));
    const status = preset === 'departures' || preset === 'departures-empty' ? 'ok' : preset.slice('departures-'.length);
    return { data: { station: { kind: 'name', value: '中央駅', platform: '1' } }, train: null, clock: { ...SAMPLE_CLOCK },
      station: status === 'loading' ? null : { target: { key: 'n:中央駅', label: '中央駅' }, now: 12000,
        status, entries: preset === 'departures' ? entries : [] } };
  }
  if (preset === 'unlinked') return { data: {}, train: null, station: null };
  const mock = structuredClone(initial);
  mock.station = null;
  const train = mock.train;
  const keihin = preset === 'keihin' || screen === 'create_train_controlling_systems:keihin_tohoku';
  const west = preset === 'west-vision' || screen === 'create_train_controlling_systems:west_vision';
  if (keihin || west) {
    const names = keihin ? { Central: '田町', Foundry: '浜松町', Harbour: '東京', Grove: '上野' }
      : { Central: '大阪', Foundry: '新大阪', Harbour: '高槻', Grove: '京都' };
    if (west) Object.assign(train, { destination: { name: '米原', label: '米原', platform: '5' }, line: { ...train.line, color: '#0072bcff' } });
    for (const station of [train.currentStation, train.nextStation, train.lastArrival?.station, train.lastDeparture?.station]) {
      if (!station) continue;
      station.name = names[station.name] ?? station.name;
      station.filter = names[station.filter] ?? station.filter;
    }
    for (const stop of train.schedule.stops) stop.filter = names[stop.filter] ?? stop.filter;
  }
  if (preset === 'stopped') {
    const current = train.nextStation;
    const next = train.schedule.stops.find(stop => stop.entryIndex > train.schedule.entryIndex);
    Object.assign(train, { status: 'at_station', speedKmh: 0, speedMps: 0, signedSpeedMps: 0,
      currentStation: current, nextStation: { id: null, name: next.filter, filter: next.filter, resolved: false, doors: next.doors },
      lastArrival: { sequence: (train.lastDeparture?.sequence ?? 0) + 1, gameTick: train.gameTick, station: current },
      distanceMeters: null, arrivalSeconds: null, arrivalEstimateSource: null, departureSeconds: 15 });
    train.schedule.state = 'post_transit';
    train.display.travelSide = null;
  } else if (preset === 'arriving') {
    Object.assign(train, { status: 'arriving', distanceMeters: 18, arrivalSeconds: 12,
      speedMps: 2.5, signedSpeedMps: 2.5, speedKmh: 9 });
  } else if (preset === 'reversing') {
    train.reversing = true;
    train.signedSpeedMps = -Math.abs(train.speedMps);
    train.display.travelSide = train.display.side === 'left' ? 'right' : 'left';
  } else if (preset === 'signal') {
    Object.assign(train, { status: 'waiting_signal', speedKmh: 0, speedMps: 0, signedSpeedMps: 0,
      arrivalSeconds: null, arrivalEstimateSource: null });
    train.signal = { waiting: true, distanceMeters: 12, waitSeconds: 20 };
    train.display.travelSide = null;
  }
  return mock;
}
