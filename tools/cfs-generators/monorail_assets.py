"""Feed beam models, the optional recipe and its Ponder structure."""

import json

BLOCK = 'monorail_feed'
BLOCKS = (BLOCK,)
BLOCK_NAMES = {BLOCK: ('Monorail Feed Track', '給電用モノレール線路')}
TEXTS = {
    'supply': ('Traction supply (+)', 'き電（＋）'),
    'return': ('Traction return (−)', '帰線（−）'),
}
PONDER = {BLOCK: [
    ('Monorail track power', 'モノレール線路からの給電'),
    ('Lay ordinary monorail track and put a feed track on a straight, level section.',
     '通常のモノレールを敷き、水平な直線に給電用モノレール線路を入れます。'),
    ('Connect CEE DC positive to the copper-ring contact and negative to the dark-ring contact.',
     'CEEの直流電源から、銅色の端子にプラス、濃色の端子にマイナスをつないでください。'),
    ('The same pair is available below the beam. Choose the side that clears the train.',
     '同じ役割の端子が線路の下面にもあります。車両と干渉しにくい側から配線します。'),
    ('Electric bogeys pick up power along the connected monorail. The line loses voltage with distance and load.',
     '電動の編成は、つながったモノレールに載る台車の位置から集電します。距離と負荷が増えると電圧が下がります。'),
    ('Touching the powered beam or an exposed live wire causes a shock. Cut the power before working on the line.',
     '通電中の線路や露出した電線に触れると感電します。線路や配線を作業するときは、先に電源を切ってください。'),
]}


def generate(g):
    g.write_json(g.DATA / g.MOD / 'damage_type/electrical_contact.json',
        {'message_id': 'cfs_electrical_contact', 'scaling': 'never', 'exhaustion': .1})
    armor = g.DATA / 'minecraft/tags/damage_type/bypasses_armor.json'
    tag = json.loads(armor.read_text())
    tag['values'].append(f'{g.MOD}:electrical_contact')
    g.write_json(armor, tag)

    condition = [{'type': 'neoforge:mod_loaded', 'modid': 'railways'}]
    g.recipe(BLOCK, {'neoforge:conditions': condition, 'type': 'minecraft:crafting_shaped', 'pattern': [' C ', 'IRI', ' C '],
        'key': {'R': g.item('track_monorail', 'railways'), 'C': g.item('copper_ingot', 'minecraft'),
                'I': g.item('white_terracotta', 'minecraft')}, 'result': g.out(BLOCK, 1)})
    loot_path = g.DATA / g.MOD / 'loot_table/blocks' / (BLOCK + '.json')
    loot = json.loads(loot_path.read_text())
    loot['neoforge:conditions'] = condition
    g.write_json(loot_path, loot)

    def cube(lower, upper, material):
        return {'from': lower, 'to': upper,
                'faces': {face: {'texture': '#' + material} for face in ('north', 'south', 'west', 'east', 'up', 'down')}}

    elements = []
    for center, material in ((5, 'positive'), (11, 'negative')):
        elements.extend([
            cube([0, 15.9, center - 1.5], [3, 16.25, center + 1.5], 'insulator'),
            cube([.6, 16.25, center - .9], [2.4, 16.4, center + .9], material),
            cube([0, -.25, center - 1.5], [3, .1, center + 1.5], 'insulator'),
            cube([.6, -.4, center - .9], [2.4, -.25, center + .9], material),
        ])
    texture = {'particle': 'minecraft:block/iron_block', 'insulator': 'minecraft:block/white_terracotta',
               'positive': 'minecraft:block/copper_block', 'negative': 'minecraft:block/polished_deepslate'}
    g.write_json(g.ASSETS / f'models/block/{BLOCK}.json', {'textures': texture, 'elements': elements})
    beam = 'railways:block/monorail/monorail/static_blocks/'
    shapes = {
        'xo': ('x_ortho', 0), 'zo': ('z_ortho', 0), 'nd': ('diag_2', 0), 'pd': ('diag', 0),
        'ae': ('ascending', 270), 'aw': ('ascending', 90), 'as': ('ascending', 0), 'an': ('ascending', 180),
        'cr_o': ('cross_ortho', 0), 'cr_d': ('cross_diag', 0), 'cr_ndx': ('cross_d2_xo', 0),
        'cr_ndz': ('cross_d2_zo', 0), 'cr_pdx': ('cross_d1_xo', 0), 'cr_pdz': ('cross_d1_zo', 0),
        'te': ('teleport', 270), 'tw': ('teleport', 90), 'tn': ('teleport', 180), 'ts': ('teleport', 0),
    }
    parts = [{'when': {'shape': shape}, 'apply': {'model': beam + model, 'y': angle}}
             for shape, (model, angle) in shapes.items()]
    parts.append({'when': {'shape': 'none'}, 'apply': {'model': 'minecraft:block/air'}})
    for shape, angle in (('zo', 0), ('xo', 90)):
        parts.append({'when': {'shape': shape}, 'apply': {'model': f'{g.MOD}:block/{BLOCK}', 'y': angle}})
    g.write_json(g.ASSETS / 'blockstates' / (BLOCK + '.json'), {'multipart': parts})
    # Render the two faces of the terminal strip together with a simplified rail beam in the inventory.
    g.write_json(g.ASSETS / f'models/item/{BLOCK}.json', {'parent': 'minecraft:block/block',
        'textures': texture | {'beam': 'minecraft:block/smooth_stone', 'flange': 'minecraft:block/iron_block'},
        'elements': [cube([2, 3, 0], [14, 13, 16], 'beam'), cube([0, 0, 0], [16, 3, 16], 'flange'),
                     cube([0, 13, 0], [16, 16, 16], 'flange'), *elements]})
    g.write_json(g.DATA / 'create/tags/block/tracks.json', {'replace': False, 'values': [
        {'id': f'{g.MOD}:{BLOCK}', 'required': False}]})
    for tag in ('mineable/pickaxe', 'needs_iron_tool'):
        path = g.DATA / 'minecraft/tags/block' / (tag + '.json')
        contents = json.loads(path.read_text())
        entry = {'id': f'{g.MOD}:{BLOCK}', 'required': False}
        if entry not in contents['values']:
            contents['values'].append(entry)
            g.write_json(path, contents)
    scene = g.Structure(7, 5, 'minecraft:smooth_stone')
    for x in range(1, 6):
        scene.block(x, 2, 3, f'{g.MOD}:{BLOCK}' if x == 2 else 'railways:track_monorail',
                    shape='xo', turn='false', waterlogged='false')
    scene.block(3, 1, 1, 'electroenergetics:creative_battery', facing='up', ac='false')
    scene.save(g.ASSETS / 'ponder' / (BLOCK + '.nbt'))
    g.Structure(26, 5, 'minecraft:smooth_stone').save(g.DATA / g.MOD / 'structure/test_monorail.nbt')
