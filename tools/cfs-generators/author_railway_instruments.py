"""Codex-authored pixel artwork and Minecraft-native cuboid models, using the existing CFS underfloor mounting frame."""
import base64
import json
import uuid
from pathlib import Path
from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parents[1]
ART = ROOT / 'art/claude-workspace'
WORK = ART / 'work/codex-railway'
DELIVERY = ART / 'delivery'
MOD = 'create_frontier_science'


def write(path, value):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(value, ensure_ascii=False, indent=2) + '\n')


def texture(name, kind):
    im = Image.new('RGBA', (16, 16), '#565f62')
    d = ImageDraw.Draw(im)
    if kind == 'monitor':
        d.rectangle((0, 0, 15, 15), fill='#3a4147')
        d.line((0, 0, 15, 0), fill='#b3b4a9')
        d.line((0, 1, 15, 1), fill='#727e7e')
        d.line((0, 0, 0, 15), fill='#858d89')
        d.line((15, 0, 15, 15), fill='#262e36')
        d.rectangle((2, 3, 13, 12), fill='#48575b')
        for y in (4, 7, 10):
            d.line((3, y, 12, y), fill='#303b40')
        for p in ((1, 2), (14, 2), (1, 13), (14, 13)):
            d.point(p, fill='#a4aaa0')
        d.rectangle((4, 14, 11, 14), fill='#a78b55')
    else:
        d.rectangle((0, 0, 15, 15), fill='#0c171c')
        d.line((1, 1, 14, 1), fill='#1c3038')
        d.line((1, 1, 1, 13), fill='#1c3038')
    path = DELIVERY / 'textures/block' / (name + '.png')
    path.parent.mkdir(parents=True, exist_ok=True)
    im.save(path)
    (WORK / 'textures').mkdir(parents=True, exist_ok=True)
    im.save(WORK / 'textures' / path.name)
    return name


def cube(name, start, end, texture, rotation=None):
    x,y,z = start
    X,Y,Z = end
    face_uv = {'north':[x,16-Y,X,16-y], 'south':[16-X,16-Y,16-x,16-y],
               'west':[16-Z,16-Y,16-z,16-y], 'east':[z,16-Y,Z,16-y],
               'up':[x,z,X,Z], 'down':[x,16-Z,X,16-z]}
    obj = {'name': name, 'from':start, 'to':end,
           'faces':{f:{'texture':'#'+texture,'uv':uv} for f,uv in face_uv.items()}}
    if rotation:
        obj['rotation'] = rotation
    return obj


def steel(name, start, end, tone='case'):
    # Reuse CFS's existing dark-steel palette; silhouette and depth carry the detail.
    shades = {'shadow': (15, 15), 'dark': (14, 8), 'steel': (8, 8), 'edge': (0, 8), 'highlight': (8, 0)}
    colors = {
        'case': ('dark', 'dark', 'dark', 'steel', 'edge', 'shadow'),
        'panel': ('steel', 'steel', 'dark', 'steel', 'edge', 'shadow'),
        'frame': ('edge', 'edge', 'steel', 'edge', 'highlight', 'dark'),
    }[tone]
    element = cube(name, start, end, 'frame')
    for face, color in zip(('north', 'south', 'east', 'west', 'up', 'down'), colors):
        u, v = shades[color]
        element['faces'][face]['uv'] = [u + .125, v + .125, u + .875, v + .875]
    return element


def battery_case(mounting):
    elements = list(mounting) + [
        steel('Sealed graphite battery shell', [1.5, 2.5, 2.25], [14.5, 11.5, 13.75]),
        steel('Lower impact tray', [1, 1, 1.5], [15, 2.5, 14.5], 'frame'),
        steel('Upper weather lip', [1, 11.5, 1.5], [15, 12.25, 14.5], 'frame'),
        steel('Left undertray skid', [2, 0, 3], [4, 1, 13]),
        steel('Right undertray skid', [12, 0, 3], [14, 1, 13]),
    ]
    for side in ('north', 'south'):
        def part(name, start, end, tone='panel'):
            if side == 'south':
                start, end = [start[0], start[1], 16 - end[2]], [end[0], end[1], 16 - start[2]]
            elements.append(steel(side + ' ' + name, start, end, tone))
        part('left recessed cassette hatch', [2.5, 3.5, 1.5], [7.5, 10.5, 2.25])
        part('right recessed cassette hatch', [8.5, 3.5, 1.5], [13.5, 10.5, 2.25])
        part('raised upper hatch rail', [1.5, 10.5, .75], [14.5, 11.5, 2.25], 'frame')
        part('raised lower hatch rail', [1.5, 2.5, .75], [14.5, 3.5, 2.25], 'frame')
        for x, name in ((1.5, 'left'), (7.5, 'middle'), (13.5, 'right')):
            part(name + ' hatch jamb', [x, 3.5, .75], [x + 1, 10.5, 2.25], 'frame')
        for x, name in ((4, 'left'), (10, 'right')):
            part(name + ' handle foot A', [x, 6, .5], [x + .5, 7, 1.5], 'frame')
            part(name + ' handle foot B', [x + 1.5, 6, .5], [x + 2, 7, 1.5], 'frame')
            part(name + ' solid pull handle', [x, 6.25, 0], [x + 2, 6.75, .5], 'frame')
    for x, side in ((.75, 'west'), (14.5, 'east')):
        for z in (4, 11):
            elements.append(steel(side + ' end wall stiffener ' + str(z), [x, 3.5, z], [x + .75, 10.5, z + 1], 'frame'))
    return {'parent': 'minecraft:block/block', 'textures': {
        'particle': f'{MOD}:block/underfloor_frame', 'frame': f'{MOD}:block/underfloor_frame'}, 'elements': elements}


def author():
    WORK.mkdir(parents=True, exist_ok=True)
    texture('train_monitor', 'monitor')
    texture('train_monitor_screen', 'screen')
    # Shared mounting frame follows the delivered CFS IGBT mounting points.
    existing = json.loads((DELIVERY / 'models/block/underfloor_igbt_vvvf.json').read_text())
    mounting = existing['elements'][:5]
    battery = battery_case(mounting)
    rot = {'origin':[8,4,9], 'axis':'x', 'angle':22.5}
    monitor = {'parent':'minecraft:block/block','textures':{'particle':f'{MOD}:block/train_monitor',
        'body':f'{MOD}:block/train_monitor','screen':f'{MOD}:block/train_monitor_screen'},'elements':[
        cube('Desk foot', [1,0,4], [15,2,15], 'body'),
        cube('Instrument support', [6,2,11], [10,7,14], 'body'),
        cube('Tilted metal bezel', [0,4,9], [16,16,11], 'body',rot),
        cube('Recessed glass', [1,5,8.98], [15,15,9.02], 'screen',rot),
        cube('Bottom instrument rail', [0,3,8], [16,4,12], 'body'),
        cube('Left mounting bolt', [2,2,5], [3,3,7], 'body'),
        cube('Right mounting bolt', [13,2,5], [14,3,7], 'body')]}
    files = json.loads((DELIVERY / 'files.json').read_text())
    progress = json.loads((ART / 'progress.json').read_text())
    for name, model, ja in [('underfloor_accumulator',battery,'床下蓄電池'),('train_monitor',monitor,'列車情報モニター')]:
        write(DELIVERY / 'models/block' / (name+'.json'),model)
        write(WORK / (name+'.json'),model)
        textures=[]
        texture_ids={}
        texture_locations={}
        for key, loc in model['textures'].items():
            png=DELIVERY / 'textures/block' / (loc.split('/')[-1]+'.png')
            if key == 'particle' or key in texture_ids: continue
            if loc in texture_locations:
                texture_ids[key]=texture_locations[loc]
                continue
            texture_ids[key]=str(len(textures))
            texture_locations[loc]=texture_ids[key]
            textures.append({'path':png.name,'name':png.name,'id':str(len(textures)),'width':16,'height':16,
                'uv_width':16, 'uv_height':16, 'uuid':str(uuid.uuid5(uuid.NAMESPACE_URL,loc)), 'source':'data:image/png;base64,'+base64.b64encode(png.read_bytes()).decode()})
        elements=[]
        for el in model['elements']:
            c=dict(el); c['type']='cube';c['uuid']=str(uuid.uuid5(uuid.NAMESPACE_URL,name+el['name']))
            if 'rotation' in c:
                c['origin']=c['rotation']['origin']; c['rotation']=[22.5,0,0]
            c['faces']={f:({'uv':el['faces'][f]['uv'],'texture':int(texture_ids[el['faces'][f]['texture'][1:]])} if f in el['faces'] else {'uv':[0,0,0,0],'texture':None}) for f in ('north','south','east','west','up','down')}
            elements.append(c)
        write(WORK / (name+'.bbmodel'), {'meta':{'format_version':'4.10','model_format':'java_block','box_uv':False},
            'name':name,'resolution':{'width':16,'height':16},'elements':elements,'textures':textures,'outliner':[e['uuid'] for e in elements]})
        rel='models/block/'+name+'.json'
        for entry in files['models']:
            if entry['path'] == rel:
                entry['elements'] = len(model['elements'])
        if not any(e['path']==rel for e in files['models']):
            files['models'].append({'path':rel,'block_id':name,'equipment':'codex_railway','role':'static_block_model','new_file':True,'elements':len(model['elements']),'authored_by':'Codex'})
        if not any(e['id']==name for e in progress['blocks']):
            progress['blocks'].append({'id':name,'name_ja':ja,'group':'codex_railway','model_status':'review','texture_status':'review',
                'integration_status':'in_progress','model_files':['work/codex-railway/'+name+'.bbmodel'],
                'texture_files':['work/codex-railway/textures/'+name+'.png'],'preview_files':[],
                'updated_by':'Codex','updated_at':'2026-11-13','notes':'ユーザー指定によりCodex自身が制作。GPU確認待ち。ClaudeCodeへの制作依頼ではありません。'})
    for name in ('train_monitor','train_monitor_screen'):
        rel='textures/block/'+name+'.png'
        if not any(e['path']==rel for e in files['textures']):files['textures'].append({'path':rel,'equipment':'codex_railway','role':'block_texture','authored_by':'Codex'})
    write(DELIVERY / 'files.json',files)
    progress['block_count'] = len(progress['blocks'])
    write(ART / 'progress.json',progress)
    if not (WORK / 'README.md').exists():
        (WORK / 'README.md').write_text('''# Codex制作：床下蓄電池・列車モニター

ユーザー指定によりCodexがモデルと16px PNGを制作しています。ClaudeCodeの制作待ちではありません。
JSONと画像埋込みのbbmodelを同梱し、正本の納品先は delivery/models/block と delivery/textures/block です。
床下蓄電池は既存IGBTの取付枠を基準に、VVVF共通の暗い鋼材を使用。40キューブで両側の凹んだ整備蓋・U字取っ手・補強リブ・上下の保護枠を表現。天板Y=14～16は実行時Copycat専用で、本体に焼き込みません。
モニターは16×16×16以内。画面の傾斜22.5度、支点[8,4,9]、表示領域[1,5,8.98]～[15,15,9.02]。
文字、目盛、針、残量バーはゲームが測定値から描画します。PNGへ固定速度や架空の警報値を描きません。
''')

if __name__ == '__main__':
    author()
