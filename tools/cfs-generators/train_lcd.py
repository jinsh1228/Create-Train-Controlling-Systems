"""Train LCD: the mount and bezel model, the screen item, crafting from the LCD module and the Ponder layout.
The other texts live in train_lcd_texts.py."""
from train_lcd_texts import SCHEDULE, TEXTS

BLOCKS = ('train_lcd', 'train_lcd_base')
ITEMS = ('train_lcd_screen',)
BLOCK_NAMES = {'train_lcd': ('Train LCD', '列車用LCD'), 'train_lcd_base': ('LCD Mount', 'LCD土台')}
ITEM_NAMES = {'train_lcd_screen': ('LCD Display', 'LCD画面')}
PONDER = {
    'train_lcd': [
        ('Showing HTML screens on a train LCD', '列車用LCDにHTML画面を表示する'),
        ('Place a train LCD, or an LCD mount, and right-click it with an LCD display to stick another display on where you click. Sneak and right-click with an empty hand to pull the selected display off again.',
         '列車用LCDかLCD土台を置き、LCD画面を持って右クリックすると、クリックした位置に画面を貼れます。スニークしながら素手で右クリックすると、選択中の画面を外して回収します。'),
        ('Right-click with an empty hand to open the LCD designer. Drag displays, edit their size and angles, and choose screens, station boards or presets. Done applies the draft; Cancel leaves the LCD unchanged.',
         '素手で右クリックするとLCDデザイナーを開きます。画面をドラッグし、サイズ・角度・表示画面・駅・プリセットを設定できます。「完了」で反映し、「キャンセル」なら元のLCDを維持します。'),
        ('Right-click with any block to use its texture as the casing. A clipboard copies a finished LCD and pastes it onto another; pasting costs the LCD displays it adds. Finish the layout before assembling the train.',
         'ブロックを持って右クリックすると外装になります。クリップボードで完成したLCDをコピーして別のLCDへ貼り付けられ、増える画面の枚数分のLCD画面を使います。配置は列車を組み立てる前に済ませます。'),
        ('On a train the LCD runs on that train\'s CEE auxiliaries: without catenary supply or battery charge it goes dark. To show a departure board, select a station name, or select a Navigator tag and enter its platform. A Display Link can supply the station name.',
         '列車用LCDには列車のCEE補助電源が必要です。発車標の「駅設定」では駅名か、Navigatorの駅タグと番線を指定します。駅からのディスプレイリンクでも駅名を取り込めます。'),
    ],
}
SIDES = ('north', 'south', 'east', 'west', 'up', 'down')


def cube(start, end, material):
    return {'from': start, 'to': end, 'faces': {side: {'texture': '#' + material} for side in SIDES}}


def generate():
    import generate_assets as g
    g.casing(g.STEEL).save('block', 'train_lcd_casing')
    # The frame parts are only seen on the item; in the world the renderer draws the bezel and each screen.
    for name, (base, light, dark) in {'brass': g.BRASS[1:] + g.BRASS[:1], 'bezel': ('20282a', '333e3f', '10181a'),
                                      'screen': ('0c1719', '101e1f', '091114'), 'screw': ('7e8985', 'aeb6a8', '364140')}.items():
        t = g.Texture()
        t.box(0, 0, 15, 15, base)
        t.box(0, 0, 15, 0, light)
        t.box(0, 0, 0, 15, light)
        t.box(0, 15, 15, 15, dark)
        t.box(15, 0, 15, 15, dark)
        t.save('block', 'train_lcd_' + name)
    elements = [cube([0, 3, 4], [16, 13, 8], 'casing'), cube([0.5, 4, 3.8], [15.5, 12, 4], 'bezel'), cube([1, 4.5, 3.8], [15, 11.5, 3.81], 'screen'),
                cube([0, 3, 3.75], [16, 3.5, 4.2], 'brass'), cube([0, 12.5, 3.75], [16, 13, 4.2], 'brass')]
    elements += [cube([x, y, 3.7], [x + 0.6, y + 0.6, 4], 'screw') for x in (0.2, 15.2) for y in (3.65, 11.75)]
    textures = {name: g.tex('train_lcd_' + name) for name in ('casing', 'brass', 'bezel', 'screen', 'screw')}
    g.write_json(g.ASSETS / 'models/block/train_lcd.json', {'parent': 'minecraft:block/block', 'textures': textures | {'particle': textures['casing']},
        'elements': elements, 'display': {'gui': {'rotation': [25, 225, 0], 'translation': [0, 0, 0], 'scale': [0.8, 0.8, 0.8]},
                                          'fixed': {'rotation': [0, 180, 0], 'translation': [0, 0, 0], 'scale': [1, 1, 1]}}})
    g.write_json(g.ASSETS / 'models/block/train_lcd_base.json', {'parent': g.tex('train_lcd'), 'elements': elements[:1]})
    turn = {'north': {}, 'east': {'y': 90}, 'south': {'y': 180}, 'west': {'y': 270}, 'up': {'x': 270}, 'down': {'x': 90}}
    for name in BLOCKS:
        # Mount depth is reshaped in LcdModel, so every thickness state shares one model per facing.
        g.write_json(g.ASSETS / 'blockstates' / (name + '.json'), {'variants': {
            f'facing={side}': {'model': g.tex(name), **rotation} for side, rotation in turn.items()}})
        g.block_item(name)
    t = g.Texture()
    t.box(1, 3, 14, 12, '2a3033')
    t.box(2, 4, 13, 11, '10202a')
    t.box(4, 6, 10, 6, '3f6d7a')
    t.box(4, 8, 8, 8, '2c4d57')
    t.box(6, 13, 9, 13, 'b48a57')
    t.save('item', 'train_lcd_screen')
    g.write_json(g.ASSETS / 'models/item/train_lcd_screen.json', {'parent': 'minecraft:item/generated', 'textures': {'layer0': f'{g.MOD}:item/train_lcd_screen'}})

    sheet = f'{g.PLANT}:stainless_steel_sheet'
    g.shaped('train_lcd_screen', ['SMS'], {'S': sheet, 'M': f'{g.MOD}:lcd_module'})
    g.shaped('train_lcd_base', ['SSS', 'SBS', 'SSS'], {'S': sheet, 'B': f'{g.MOD}:microcontroller'}, 2)
    g.recipe('train_lcd', {'type': 'minecraft:crafting_shapeless', 'category': 'misc',
        'ingredients': [g.item('train_lcd_base'), g.item('train_lcd_screen')], 'result': {'id': f'{g.MOD}:train_lcd', 'count': 1}})

    s = g.Structure(5, 4, 'minecraft:smooth_stone')
    for x in (1, 2, 3):
        s.block(x, 1, 2, 'create:railway_casing')
    s.block(1, 2, 2, f'{g.MOD}:train_lcd', facing='north')
    s.block(3, 2, 2, f'{g.MOD}:train_lcd_base', facing='north')
    s.save(g.ASSETS / 'ponder/train_lcd.nbt')
