"""Speed limit signs and the ATS unit: provisional art, crafting, texts and the two explanatory layouts."""
BLOCKS = ('speed_limit_sign',)

NAMES = {'speed_limit_sign': ('Speed limit sign', '速度制限標識'), 'underfloor_ats': ('Underfloor ATS unit', '床下ATS装置'),
         'underfloor_compressor': ('Underfloor air compressor', '床下コンプレッサー'),
         'underfloor_resistance_controller': ('Resistance controller', '抵抗制御器')}

MACHINE = {
    'speed_limit.setting': ('Speed limit', '制限速度'),
    'speed_limit.unit': ('km/h, in steps of 5', 'km/h（5刻み）'),
    'speed_limit.lifted': ('End', '解除'),
    'speed_limit.limits': ('Limit from here: %s km/h', 'ここから制限：%s km/h'),
    'speed_limit.lifts': ('Lifts the limit from here', 'ここで制限を解除'),
    'speed_limit.direction': ('Applies to trains running the way it was aimed', '設置時に向いていた方向へ進む列車に適用'),
    'speed_limit.no_track': ('Not aimed at a track', '線路を指定していません'),
    'train.compressor': ('Refills the main reservoir 780 to 880 kPa while the train has power; 11 kW', '元空気溜めを780〜880 kPaへ補給（列車に動力がある間・11 kW）'),
    'train.resistor': ('Rated traction: %s kW, efficiency %s%%, no regenerative brake', '駆動定格：%s kW・効率%s％・回生ブレーキなし'),
    'train.ats': ('ATS-P: brakes a driven train at limits and signals', 'ATS-P：手動運転を速度制限と停止信号から守る'),
}

SIGN_PONDER = [
    ('Starting and lifting a speed limit', '速度制限区間の開始と解除'),
    ('Hold the sign, face the way trains run and click the track where the limit starts. Then place the sign nearby, as you would a Create signal.',
     '標識を持ち、列車が進む方向を向いて、制限を始める位置の線路をクリックします。続けて近くへ標識を置きます。Createの信号と同じ置き方です。'),
    ('Hold right-click on the plate to open Value Settings and choose 5 to 400 km/h in steps of 5. The plate shows the figure.',
     '標識の板を右クリック長押しするとValue Settingsが開き、5～400 km/hを5刻みで選べます。選んだ値は板に表示されます。'),
    ('A train under a schedule or a TASC stop brakes ahead of the sign and passes it at the limit. No equipment is needed on the train.',
     '時刻表の自動運転とTASCの停車では、列車は標識の手前から減速し、制限速度で標識を通過します。列車側に装置は要りません。'),
    ('Where the limit ends, place a second sign and set it to End. Its plate turns black and white. The limit holds until the last carriage has passed it.',
     '制限を終える位置にもう1つ標識を置き、値を「解除」にします。板は黒と白の模様に変わります。最後尾がその標識を通過するまで制限は続きます。'),
    ('A sign speaks only to trains running the way it was aimed. On track used in both directions, place a pair for each direction.',
     '標識は、設置時に向いていた方向へ進む列車だけに働きます。両方向に使う線路では、方向ごとに1組ずつ置きます。'),
    ('A driven train is not slowed by the sign alone: its driving HUD shows the limit. Fit an ATS unit to have the train brake itself.',
     '手動運転の列車は標識だけでは減速しません。運転HUDに制限が表示されます。自動でブレーキをかけるにはATS装置を載せます。'),
]

ATS_PONDER = [
    ('ATS: braking a driven train by pattern', 'ATS：パターンで手動運転を守る'),
    ('Fit the underfloor ATS unit to any carriage, then assemble the train again. One unit covers the whole train.',
     '床下ATS装置をどれか1両に取り付け、列車を組み立て直します。1台で編成全体に働きます。'),
    ('While you drive, the unit reads the track ahead: the next lower speed limit and the next signal at stop. From the distance left it works out the speed you may still have. That is the pattern.',
     '運転中、装置は前方の線路を読みます。次の低い速度制限と、次の停止信号です。そこまでの距離から、今出してよい速度を求めます。これがパターンです。'),
    ('The limit marker on the driving HUD follows the pattern, so it falls as you near a restriction.',
     '運転HUDの速度上限の印はパターンに従い、制限へ近づくほど下がります。'),
    ('Run past the pattern and the unit cuts the power and applies the full service brake, B8. It lets go once you are 3 km/h under the pattern.',
     'パターンを超えると、装置は力行を切って常用最大ブレーキ（B8）をかけます。パターンより3 km/h下がると緩めます。'),
    ('Before a signal at stop the pattern reaches zero three blocks short of it. The train is held there until the signal clears.',
     '停止信号の手前では、パターンが信号の3ブロック手前で0になります。信号が変わるまで、列車はそこで止められます。'),
    ('The ATS lamp on the HUD is green while the unit stands by and red while it brakes. The unit works while the train has power of its own: catenary, a charged battery or a fuelled diesel.',
     'HUDのATSランプは、待機中は緑、作動中は赤です。装置は、列車に架線・充電済みの蓄電池・燃料のあるディーゼルのどれかの動力がある間だけ働きます。'),
    ('P cuts the unit out, for passing a signal at stop to couple up. The lamp turns amber and nothing brakes for you until you press P again or leave the cab.',
     'Pキー（初期設定）でATSを開放できます。連結などで停止信号を越えるときに使います。ランプは橙になり、もう一度Pを押すか運転台を離れるまで、ATSはブレーキをかけません。'),
    ('Schedules follow speed limits without the unit and obey signals as Create has them. E still applies the emergency brake at any time.',
     '時刻表の自動運転は装置がなくても速度制限に従い、信号にはCreate本来の方法で従います。Eの非常ブレーキはいつでも使えます。'),
]

COMPRESSOR_PONDER = [
    ('Underfloor air compressor', '床下コンプレッサー'),
    ('Fit the underfloor compressor to a carriage, then assemble the train again. It refills the main reservoir, the air supply for the brakes and doors.',
     '床下コンプレッサーを車両へ付けて、編成を組み直します。ブレーキやドアに使う空気の元空気溜めへ補給します。'),
    ('While the train has power, a compressor starts below 780 kPa and stops at 880 kPa. Power is the line, the battery or a running diesel. Each one draws 11 kW.',
     '列車に動力（架線・蓄電池・稼働中のディーゼル）がある間、780 kPaを下回ると動き、880 kPaで止まります。1台あたり11 kWを使います。'),
    ('A train without a compressor starts with a full reservoir but can never refill it, and every brake application uses air up.',
     'コンプレッサーのない編成は満タンで始まりますが、補給できず、ブレーキをかけるたびに空気が減ります。'),
    ('Below 640 kPa the traction is cut. Lower still, the air brake weakens. Fit one to every train you drive.',
     '640 kPaを下回ると力行が切れ、さらに下がると空気ブレーキが弱まります。運転する編成には必ず付けてください。'),
]

RESISTANCE_PONDER = [
    ('Resistance controller', '抵抗制御器'),
    ('The resistance controller is a cam-switched controller: 300 kW rated, 2,500 kg, and cheap enough for an early train. Pair it with traction motors and assemble again.',
     '抵抗制御器はカム式の制御器です。定格300 kW・2,500 kgで、序盤の列車向けに安く作れます。電動機と組み合わせて編成を組み直します。'),
    ('Its efficiency is 50 percent. Half the line power is burned in the starting resistors, so it draws twice the power it delivers.',
     '効率は50％です。架線電力の半分が起動抵抗で熱になるため、出力の2倍の電力を架線から取ります。'),
    ('It cannot regenerate. Its share of the train brakes with air only, and a train with inverters and resistors regenerates with the inverter share alone.',
     '回生ブレーキはありません。この装置の分は空気ブレーキだけで止め、インバータと混在する編成ではインバータの分だけが回生します。'),
    ('Replace it with a GTO, IGBT or SiC VVVF inverter for efficiency and regenerative braking.',
     '効率と回生ブレーキが必要なら、GTO・IGBT・SiCのVVVFインバータへ置き換えます。'),
]

PONDER = {'train_resistance_controller': RESISTANCE_PONDER, 'speed_limit_sign': SIGN_PONDER, 'train_ats': ATS_PONDER, 'train_compressor': COMPRESSOR_PONDER}


def sign_nbt(g, track, forward, step):
    """A sign aimed at the track block this far away, set to this many steps of 5 km/h."""
    return g.compound([g.named(8, 'id', g.text(f'{g.MOD}:speed_limit_sign')),
                       g.named(11, 'TargetTrack', g.integer(3) + b''.join(g.integer(v) for v in track)),
                       g.named(1, 'TargetDirection', bytes([1 if forward else 0])), g.named(3, 'ScrollValue', g.integer(step))])


def carriage(g, s, x, z, unit=None):
    """A three-block carriage over one bogey, heading east; an underfloor unit rides at its rear."""
    for dz in (-1, 1):
        for dx in (-1, 0, 1):
            s.block(x + dx, 2, z + dz, 'minecraft:oak_slab', type='top', waterlogged='false')
    s.block(x, 2, z, 'create:small_bogey', axis='x', waterlogged='false', upside_down='false')
    s.block(x + 1, 2, z, 'minecraft:oak_slab', type='top', waterlogged='false')
    if unit:
        material = g.compound([g.named(8, 'Name', g.text('minecraft:oak_planks'))])
        item = g.compound([g.named(8, 'id', g.text('minecraft:oak_planks')), g.named(3, 'count', g.integer(1))])
        s.block(x - 1, 2, z, f'{g.MOD}:{unit}', nbt=g.compound([g.named(8, 'id', g.text(f'{g.MOD}:underfloor_equipment')),
                g.named(10, 'Material', material), g.named(10, 'Item', item)]))
    else:
        s.block(x - 1, 2, z, 'minecraft:oak_slab', type='top', waterlogged='false')


def generate():
    import generate_assets as g
    # After Japanese lineside signs: a square white plate with a black edge for the figure the game writes on it, and
    # for the end of a limit a plate quartered by its diagonals, black above and below, white at the sides.
    # Each plate is the 12 x 12 corner of its texture; the post and the back of the plate share a plain steel one.
    white, black = 'f1f1ec', '17191b'
    limit = g.Texture()
    limit.box(0, 0, 15, 15, white)
    for x0, y0, x1, y1 in ((0, 0, 11, 0), (0, 11, 11, 11), (0, 0, 0, 11), (11, 0, 11, 11)):
        limit.box(x0, y0, x1, y1, black)
    limit.save('block', 'speed_limit_sign')
    end = g.Texture()
    end.box(0, 0, 15, 15, white)
    for y in range(12):
        for x in range(12):
            if y <= x and y <= 11 - x or y >= x and y >= 11 - x:
                end.set(x, y, black)
    end.save('block', 'speed_limit_sign_end')
    post = g.Texture()
    post.box(0, 0, 15, 15, '8a8f94')
    for x in (0, 2, 7, 14):
        post.box(x, 0, x, 15, '9da2a7')
    for x in (1, 8, 13, 15):
        post.box(x, 0, x, 15, '74797e')
    post.save('block', 'speed_limit_sign_post')
    steel_faces = {face: {'texture': '#post'} for face in ('up', 'down', 'north', 'south', 'east', 'west')}
    plate_faces = dict(steel_faces, north={'texture': '#plate', 'uv': [0, 0, 12, 12]})
    for name in ('speed_limit_sign', 'speed_limit_sign_end'):
        g.write_json(g.ASSETS / 'models/block' / (name + '.json'), {'parent': 'minecraft:block/block',
            'textures': {'plate': g.tex(name), 'post': g.tex('speed_limit_sign_post'), 'particle': g.tex('speed_limit_sign_post')},
            'elements': [{'from': [7, 0, 7], 'to': [9, 4, 9], 'faces': steel_faces}, {'from': [2, 4, 6], 'to': [14, 16, 8], 'faces': plate_faces}]})
    turn = {'north': 0, 'east': 90, 'south': 180, 'west': 270}
    g.write_json(g.ASSETS / 'blockstates/speed_limit_sign.json', {'variants': {
        f'end={str(ends).lower()},facing={side}': {'model': g.tex('speed_limit_sign_end' if ends else 'speed_limit_sign'), **({'y': angle} if angle else {})}
        for ends in (False, True) for side, angle in turn.items()}})
    g.block_item('speed_limit_sign')
    steel = f'{g.PLANT}:stainless_steel_sheet'
    g.shaped('speed_limit_sign', ['S', 'I', 'A'], {'S': steel, 'I': f'{g.MOD}:basic_ic', 'A': 'create:andesite_alloy'}, 2)
    g.shaped('underfloor_ats', ['SCS', 'EIE', 'SPS'], {'S': steel, 'C': 'create:copper_sheet', 'E': f'{g.MOD}:electronic_control_board',
             'I': f'{g.MOD}:basic_ic', 'P': 'create:precision_mechanism'})

    g.shaped('underfloor_compressor', ['SCS', 'FMF', 'SPS'], {'S': steel, 'C': 'create:copper_sheet', 'F': 'create:fluid_pipe',
             'M': 'electroenergetics:red_electric_motor', 'P': 'create:mechanical_pump'})
    g.shaped('underfloor_resistance_controller', ['SIS', 'WGW', 'SCS'], {'S': steel, 'I': 'create:iron_sheet', 'W': 'electroenergetics:copper_wire',
             'G': 'create:cogwheel', 'C': 'create:copper_sheet'})
    for scene, unit in (('speed_limit_sign', None), ('train_ats', 'underfloor_ats'), ('train_compressor', 'underfloor_compressor'),
                        ('train_resistance_controller', 'underfloor_resistance_controller')):
        s = g.Structure(13, 6, 'minecraft:smooth_stone')
        for x in range(13):
            s.block(x, 1, 6, 'create:track', shape='xo', waterlogged='false', has_be='false')
        carriage(g, s, 1, 6, unit)
        # Eastbound trains meet the 45 km/h sign first. The plates face them, and the Ponder camera in the south-west.
        s.block(4, 1, 4, f'{g.MOD}:speed_limit_sign', nbt=sign_nbt(g, (0, 0, 2), False, 9), facing='west', end='false')
        if unit:
            s.block(9, 1, 4, 'create:track_signal', type='entry_signal', powered='false')
        else:
            s.block(9, 1, 4, f'{g.MOD}:speed_limit_sign', nbt=sign_nbt(g, (0, 0, 2), False, 0), facing='west', end='true')
        s.save(g.ASSETS / 'ponder' / (scene + '.nbt'))
