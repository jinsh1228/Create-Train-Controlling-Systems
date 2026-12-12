"""Temporary underfloor equipment, crafting and a compact explanatory carriage layout."""
BLOCKS = ('underfloor_diesel_engine', 'underfloor_gto_vvvf', 'underfloor_igbt_vvvf', 'underfloor_sic_vvvf', 'underfloor_fuel_tank', 'underfloor_accumulator', 'underfloor_motor', 'underfloor_ats', 'underfloor_compressor', 'underfloor_resistance_controller')

FUEL_TANK = 'underfloor_fuel_tank'
MONITOR_BLOCKS = ('train_monitor',)

def generate():
    import generate_assets as g
    for name in BLOCKS:
        if name == FUEL_TANK:
            continue
        material = g.STAINLESS if name != 'underfloor_motor' else dict(g.STAINLESS, face=('262a30', '363b42', '515861'))
        t = g.casing(material, 'plate')
        for x in range(3, 13, 2):
            t.box(x, 4, x, 11, '343d45')
        t.box(3, 12, 12, 12, 'bf8757' if 'gto' in name else 'd9b23c' if name == 'underfloor_ats' else '9aa5ad' if name == 'underfloor_compressor' else '5a5f66' if name == 'underfloor_resistance_controller' else '688b83')
        t.save('block', name)
        faces = {face: {'texture': '#body'} for face in ('up', 'down', 'north', 'south', 'east', 'west')}
        elements = [{'from': [1, 2, 1], 'to': [15, 14, 15], 'faces': faces}]
        if name == 'underfloor_motor':
            elements = [{'from': [2, 3, 2], 'to': [14, 12, 14], 'faces': faces}]
            elements += [{'from': [1, 4, z], 'to': [15, 11, z + 1], 'faces': faces} for z in (3, 6, 9, 12)]
            elements += [{'from': [5, 5, 0], 'to': [11, 10, 2], 'faces': faces}, {'from': [5, 5, 14], 'to': [11, 10, 16], 'faces': faces},
                         {'from': [1, 12, 2], 'to': [15, 14, 4], 'faces': faces}, {'from': [1, 12, 12], 'to': [15, 14, 14], 'faces': faces}]
        if name == 'underfloor_compressor':
            # Cooling-fin cylinder block along the car and a small motor at one end.
            elements += [{'from': [4, 1, z], 'to': [12, 2, z + 1], 'faces': faces} for z in (2, 4, 6)]
            elements += [{'from': [14, 5, 9], 'to': [16, 10, 14], 'faces': faces}]
        if name == 'underfloor_resistance_controller':
            # Resistor-grid fins hanging below the box and a cam drum on one side.
            elements += [{'from': [x, 0, 3], 'to': [x + 1, 2, 13], 'faces': faces} for x in (3, 5, 7, 9, 11)]
            elements += [{'from': [14, 5, 5], 'to': [16, 10, 11], 'faces': faces}]
        if name == 'underfloor_diesel_engine':
            elements += [{'from': [x, 1, 0], 'to': [x + 2, 13, 16], 'faces': faces} for x in (3, 7, 11)]
        model = {'textures': {'body': g.tex(name), 'particle': g.tex(name)}, 'elements': elements}
        g.write_json(g.ASSETS / 'models/block' / (name + '.json'), model)
        g.facing_state(name)
        floor = {'from': [0, 14, 0], 'to': [16, 16, 16], 'faces': {face: {'texture': '#floor'} for face in faces}}
        g.write_json(g.ASSETS / 'models/item' / (name + '.json'), {'parent': 'minecraft:block/block',
                     'textures': {'body': g.tex(name), 'floor': 'create:block/copycat_base'}, 'elements': elements + [floor]})
    steel = f'{g.PLANT}:stainless_steel_sheet'
    g.shaped('underfloor_diesel_engine', ['SSS', 'MEM', 'SCS'], {'S': steel, 'M': 'create:precision_mechanism',
             'E': 'createdieselgenerators:diesel_engine', 'C': 'create:copper_sheet'})
    g.shaped('underfloor_motor', [' S ', 'SMS', ' S '], {'S': steel, 'M': 'electroenergetics:red_electric_motor'})
    underfloor_fuel_tank(g)
    g.write_json(g.DATA / 'electroenergetics/tags/block/train_electric_motor.json',
                 {'replace': False, 'values': [f'{g.MOD}:underfloor_gto_vvvf', f'{g.MOD}:underfloor_igbt_vvvf', f'{g.MOD}:underfloor_sic_vvvf', f'{g.MOD}:underfloor_motor']})
    underfloor_scene(g)
    g.facing_state('train_monitor')
    g.write_json(g.ASSETS / 'models/item/train_monitor.json', {'parent': g.MOD + ':block/train_monitor'})
    g.shaped('underfloor_accumulator', ['SSS', 'CAC', 'CBC'], {'S': steel, 'C': 'create:copper_sheet',
             'A': 'electroenergetics:accumulator', 'B': g.MOD + ':electronic_control_board'})
    g.shaped('train_monitor', ['SGS', 'EBE', 'SPS'], {'S': steel, 'G': g.MOD + ':lcd_module',
             'E': g.MOD + ':electronic_control_board', 'B': g.MOD + ':basic_ic', 'P': 'create:precision_mechanism'})
    g.write_json(g.DATA / 'electroenergetics/tags/block/train_accumulator.json',
                 {'replace': False, 'values': [g.MOD + ':underfloor_accumulator']})
    g.write_json(g.DATA / g.MOD / 'loot_table/blocks/underfloor_accumulator.json', {
        'type': 'minecraft:block', 'pools': [{'rolls': 1, 'entries': [{'type': 'minecraft:item',
        'name': g.MOD + ':underfloor_accumulator', 'functions': [{'function': 'minecraft:copy_custom_data',
        'source': 'block_entity', 'ops': [{'source': 'BatteryCharge', 'target': 'BatteryCharge', 'op': 'replace'}]}]}],
        'conditions': [{'condition': 'minecraft:survives_explosion'}]}]})
    instruments(g)
    substation(g)
    railway_power(g)
    for name in ('underfloor_gto_vvvf', 'underfloor_igbt_vvvf', 'underfloor_sic_vvvf'):
        g.write_json(g.DATA / g.MOD / 'loot_table/blocks' / (name + '.json'), {
            'type': 'minecraft:block', 'pools': [{'rolls': 1, 'entries': [{'type': 'minecraft:item', 'name': g.MOD + ':' + name,
                'functions': [{'function': 'minecraft:copy_custom_data', 'source': 'block_entity',
                               'ops': [{'source': 'SoundProfile', 'target': 'SoundProfile', 'op': 'replace'}]}]}],
                'conditions': [{'condition': 'minecraft:survives_explosion'}]}]})
    high_capacity_wires(g)
    sound_profiles(g)


def underfloor_fuel_tank(g):
    """Horizontal cylinder (axis X) hung from the car floor by two steel bands."""
    from PIL import Image, ImageDraw
    shell, band, fitting = FUEL_TANK + '_shell', FUEL_TANK + '_band', FUEL_TANK + '_fitting'
    image = Image.new('RGBA', (16, 16))
    draw = ImageDraw.Draw(image)
    for y in range(16):  # shade like a curved surface lit from above
        level = 96 - abs(y - 4) * 6 if y < 9 else 66 - (y - 9) * 4
        draw.line((0, y, 15, y), fill=(level - 8, level - 4, level, 255))
    for x in (0, 15):
        draw.line((x, 0, x, 15), fill=(40, 43, 47, 255))  # weld seams at the shell joints
    image.save(g.ASSETS / 'textures/block' / (shell + '.png'))
    image = Image.new('RGBA', (16, 16), (150, 154, 158, 255))
    draw = ImageDraw.Draw(image)
    for y in range(0, 16, 4):
        draw.line((0, y, 15, y), fill=(118, 122, 127, 255))
        draw.point((7, y + 2), fill=(190, 194, 198, 255))  # bolt heads
    image.save(g.ASSETS / 'textures/block' / (band + '.png'))
    image = Image.new('RGBA', (16, 16), (200, 150, 40, 255))
    draw = ImageDraw.Draw(image)
    draw.rectangle((0, 0, 15, 15), outline=(140, 100, 25, 255))
    draw.line((4, 8, 11, 8), fill=(110, 80, 20, 255))
    image.save(g.ASSETS / 'textures/block' / (fitting + '.png'))

    def part(lo, hi, texture):
        return {'from': lo, 'to': hi, 'faces': {side: {'texture': texture} for side in ('up', 'down', 'north', 'south', 'east', 'west')}}
    # Stepped round section, centre y 8 z 8, radius 5; the tank hangs 1 below the floor.
    elements = [part([1.5, 3, 5.5], [14.5, 13, 10.5], '#body'), part([1.5, 4, 4], [14.5, 12, 12], '#body'),
                part([1.5, 5.5, 3], [14.5, 10.5, 13], '#body')]
    for x0, x1 in ((0.8, 1.5), (14.5, 15.2)):  # dished heads
        elements += [part([x0, 4.5, 5.5], [x1, 11.5, 10.5], '#body'), part([x0, 5.5, 4.5], [x1, 10.5, 11.5], '#body')]
    for x in (3.5, 11):  # bands round the shell and straps up to the floor
        elements += [part([x, 2.7, 5.2], [x + 1.5, 3, 10.8], '#band'), part([x, 3.7, 3.7], [x + 1.5, 4, 12.3], '#band'),
                     part([x, 5.2, 2.7], [x + 1.5, 10.8, 3], '#band'), part([x, 5.2, 13], [x + 1.5, 10.8, 13.3], '#band'),
                     part([x, 10.8, 2.7], [x + 1.5, 16, 3.7], '#band'), part([x, 10.8, 12.3], [x + 1.5, 16, 13.3], '#band'),
                     part([x - 0.5, 14, 2], [x + 2, 16, 14], '#band')]  # mounting rail under the floor
    elements += [part([7, 7, 13], [9, 9, 14], '#fitting'), part([6.5, 6.5, 14], [9.5, 9.5, 14.6], '#band'),  # filler neck and cap
                 part([7, 7, 2], [9, 9, 3], '#fitting'), part([6.5, 6.5, 1.4], [9.5, 9.5, 2], '#band'),
                 part([7.5, 2.2, 7.5], [8.5, 3, 8.5], '#fitting')]  # drain plug
    textures = {'particle': g.tex(shell), 'body': g.tex(shell), 'band': g.tex(band), 'fitting': g.tex(fitting)}
    g.write_json(g.ASSETS / 'models/block' / (FUEL_TANK + '.json'), {'parent': 'minecraft:block/block', 'textures': textures, 'elements': elements})
    g.write_json(g.ASSETS / 'models/item' / (FUEL_TANK + '.json'), {'parent': 'minecraft:block/block',
                 'textures': dict(textures, floor='create:block/copycat_base'), 'elements': elements + [part([0, 14, 0], [16, 16, 16], '#floor')]})
    g.facing_state(FUEL_TANK)
    g.shaped(FUEL_TANK, ['SSS', ' T ', 'SSS'],
             {'S': f'{g.PLANT}:stainless_steel_sheet', 'T': 'create:fluid_tank'})


def underfloor_scene(g):
    s = g.Structure(11, 5, 'minecraft:smooth_stone')
    for x, name in zip((1, 3, 5, 9, 7), BLOCKS):
        material = g.compound([g.named(8, 'Name', g.text('minecraft:oak_planks'))])
        item = g.compound([g.named(8, 'id', g.text('minecraft:oak_planks')), g.named(3, 'count', g.integer(1))])
        nbt = g.compound([g.named(8, 'id', g.text(f'{g.MOD}:underfloor_equipment')), g.named(10, 'Material', material), g.named(10, 'Item', item)])
        s.block(x, 1, 3, f'{g.MOD}:{name}', nbt=nbt)
    s.block(5, 1, 5, 'electroenergetics:red_electric_motor')
    s.block(7, 1, 5, f'{g.MOD}:underfloor_motor', nbt=nbt)
    s.save(g.ASSETS / 'ponder/underfloor_traction.nbt')


def sound_profiles(g):
    g.write_json(g.ASSETS / 'sounds.json', {
        'frontier_rift_aftershock': {'subtitle': 'subtitles.entity.generic.explode',
            'sounds': [{'name': 'minecraft:entity.generic.explode', 'type': 'event'}]},
        'frontier_rift_ringing': {'subtitle': 'subtitle.create_frontier_science.frontier_rift_ringing',
                                  'sounds': ['create_frontier_science:frontier/rift_ringing']},
        'vvvf_synth': {'subtitle': 'subtitle.create_frontier_science.vvvf', 'sounds': []},
        'brake_release': {'subtitle': 'subtitle.create_frontier_science.brake_release',
                          'sounds': ['create_frontier_science:train/brake_release']},
        'ats_bell': {'subtitle': 'subtitle.create_frontier_science.ats_bell',
                     'sounds': ['create_frontier_science:train/ats_bell']},
        # Recorded files converted by tools/import_handle_sounds.py.
        **{f'handle_{name}': {'subtitle': 'subtitle.create_frontier_science.handle',
                              'sounds': [f'create_frontier_science:train/handle/{name}']}
           for name in ('power_up', 'power_down', 'power_max', 'power_min', 'brake_apply', 'brake_release', 'brake_max', 'brake_min', 'reverser')},
    })
    for name, values, bands in (
        ('gto', (1.5, .06, .16, 100, .24, .22, .85), ((0, 480, 4, 0), (20, 480, 0, 15), (40, 480, 0, 9), (70, 480, 0, 3))),
        ('sic', (.7, .03, .08, 180, .14, .04, .6), ((0, 1200, 0, 0), (39, 1200, 0, 27))),
        ('igbt', (1, .04, .10, 140, .18, .1, 1), ((0, 1800, 9, 0), (30, 1800, 0, 27), (55, 1800, 0, 15), (85, 1800, 0, 9), (120, 1800, 0, 3))),
    ):
        slip, attack, release, slew, motor, carrier, sideband = values
        profile = dict(format=1, model='three_phase_pwm', hz_per_mps=4.266 if name == 'sic' else 3.4, slip_hz=slip, attack_seconds=attack,
                       release_seconds=release, slew_hz_per_second=slew, gain=.4 if name == 'sic' else .5, motor_gain=motor,
                       carrier_gain=carrier, sideband_gain=sideband, hysteresis_hz=.8,
                       start_hz=.65 if name == 'sic' else 0, carrier_jitter_hz={'gto': 4, 'igbt': 18, 'sic': 28}[name],
                       bands=[dict(zip(('from_hz', 'carrier_hz', 'slope', 'pulses'), band)) for band in bands])
        profile['pwm_levels'] = 3 if name == 'igbt' else 2
        g.write_json(g.ASSETS / 'vvvf_profiles' / (name + '.json'), profile)

    # Reviewed two-level IGBT control patterns. Cutovers read from the original plots have about +/-5 Hz uncertainty.
    for name, carrier, asynchronous_end, braking_end, one_pulse, brake_one_pulse, hz_per_mps, jitter in (
        ('toyo_igbt', 1050, 33.5, 33, 55, 68, 4.4, 0),
        ('mitsubishi_igbt_2level', 750, 50, 50, 57, 60, 4.49, 50),
    ):
        pulses = 9 if name.startswith('toyo') else 3
        def control_bands(end, one):
            return [dict(from_hz=0, carrier_hz=carrier, slope=0, pulses=0),
                    dict(from_hz=end, carrier_hz=carrier, slope=0, pulses=pulses, modulation=.85, modulation_slope=.02),
                    dict(from_hz=one, carrier_hz=carrier, slope=0, pulses=1)]
        g.write_json(g.ASSETS / 'vvvf_profiles' / (name + '.json'), dict(
            format=2, model='three_phase_pwm', pwm_levels=2, hz_per_mps=hz_per_mps, slip_hz=1,
            attack_seconds=.04, release_seconds=.10, slew_hz_per_second=140, gain=.45, motor_gain=.18,
            carrier_gain=.1, sideband_gain=.9, hysteresis_hz=.25, start_hz=0, carrier_jitter_hz=jitter,
            carrier_response_seconds=.003,
            bands=control_bands(asynchronous_end, one_pulse), braking_bands=control_bands(braking_end, brake_one_pulse),
            evidence=dict(source='https://vvvfdb.stars.ne.jp/vvvf_data/' + ('keikyu.html#2100' if name.startswith('toyo') else 'jre.html#E233'),
                          accuracy='Measured-pattern acoustic model; unannotated cutovers estimated +/-5 Hz. Speed conversion, modulation and resonances are game calibration.')))

    # Toyo GTO, Keikyu 1500 120 kW (RG627A/B, Y2G-3C): asynchronous 260 Hz, rising to about 375 Hz, then
    # 9P-5P-3P-wide 3P-1P. Cutovers and carrier curve read from Keikyu_600_Y_120_A_1/B_1 (+/-1.5 Hz).
    def toyo_gto(table, ramp_from, ramp_slope):
        bands = [dict(from_hz=0, carrier_hz=260, slope=0, pulses=0), dict(from_hz=ramp_from, carrier_hz=260, slope=ramp_slope, pulses=0)]
        for start, pulses, modulation, modulation_slope in table:
            band = dict(from_hz=start, carrier_hz=260, slope=0, pulses=pulses)
            if pulses > 1:
                band.update(modulation=modulation, modulation_slope=modulation_slope)
            bands.append(band)
        return bands
    g.write_json(g.ASSETS / 'vvvf_profiles' / 'toyo_gto.json', dict(
        format=2, model='three_phase_pwm', pwm_levels=2, hz_per_mps=4.5, slip_hz=1.2,
        attack_seconds=.05, release_seconds=.12, slew_hz_per_second=120, gain=.45, motor_gain=.22,
        carrier_gain=.2, sideband_gain=.9, hysteresis_hz=.25, start_hz=0, carrier_jitter_hz=6,
        carrier_response_seconds=.003,
        bands=toyo_gto(((27, 9, .5, .02), (39, 5, .74, .02), (43, 3, .82, .03), (46, 3, .95, .04), (52, 1, 0, 0)), 9.5, 6.5),
        braking_bands=toyo_gto(((23.5, 9, .45, .02), (38.5, 5, .74, .02), (45.5, 3, .87, .03), (50.5, 3, 1, .04), (55.5, 1, 0, 0)), 14, 11.8),
        evidence=dict(source='https://vvvfdb.stars.ne.jp/vvvf_data/keikyu.html#1500',
                      accuracy='Measured-pattern acoustic model from Keikyu_600_Y_120_A_1/B_1; cutovers +/-1.5 Hz, carrier ramps +/-15 Hz. '
                               'Low-speed spread, speed conversion and modulation are game calibration.')))


    # Three-level IGBT patterns. dipolar is the VVVF-Simulator carrier amplitude chosen to match the emphasised
    # harmonic the measurer annotated (E231: 2*Fc with 6*Fc, 313: 4*Fc); low-speed cutovers below the visible
    # 16 Hz fundamental are extrapolated (+/-3 Hz), the rest are read from the plots (+/-1.5 Hz).
    def band(start, carrier=0, slope=0, pulses=0, modulation=None, modulation_slope=0, dipolar=None):
        value = dict(from_hz=start, carrier_hz=carrier or 20, slope=slope, pulses=pulses)
        if modulation is not None:
            value.update(modulation=modulation, modulation_slope=modulation_slope)
        if dipolar is not None:
            value['dipolar'] = dipolar
        return value
    for name, hz_per_mps, jitter, source, plots, powering, braking in (
        ('mitsubishi_igbt_3level', 5.49, 60, 'jre.html#E231', 'JRE_E231-0_3LVIGBT_A_1/B_1',
         (band(0, 197, dipolar=.75), band(9.5, 197, 37.7, dipolar=.75), band(15.5, 423, 23.3), band(35.2, 880),
          band(38.5, pulses=3, modulation=.8, modulation_slope=.02), band(50, pulses=3, modulation=1, modulation_slope=.03),
          band(62.5, pulses=1)),
         (band(0, 372), band(14, 372, 24.4), band(40.5, 1000), band(47.5, pulses=3, modulation=.85, modulation_slope=.02),
          band(56.5, pulses=3, modulation=1, modulation_slope=.03), band(68.5, pulses=1))),
        ('toshiba_igbt', 4.83, 80, 'jrc.html#313', 'JRC_313_Type1_A_1/B_1',
         (band(0, 250, dipolar=1), band(13, 420, 18.7), band(44, 1000, 26.7), band(51.5, pulses=1)),
         (band(0, 250, dipolar=1), band(10, 420), band(58, 420, 52.7), band(69, pulses=1))),
    ):
        g.write_json(g.ASSETS / 'vvvf_profiles' / (name + '.json'), dict(
            format=2, model='three_phase_pwm', pwm_levels=3, hz_per_mps=hz_per_mps, slip_hz=1,
            attack_seconds=.04, release_seconds=.10, slew_hz_per_second=140, gain=.45, motor_gain=.18,
            carrier_gain=.1, sideband_gain=.9, hysteresis_hz=.25, start_hz=0, carrier_jitter_hz=jitter,
            carrier_response_seconds=.003, bands=list(powering), braking_bands=list(braking),
            evidence=dict(source='https://vvvfdb.stars.ne.jp/vvvf_data/' + source,
                          accuracy=f'Measured-pattern acoustic model from {plots}; annotated carriers are reference values, '
                                   'ramps +/-15%. Dipolar amplitude, spread, speed conversion and modulation are game calibration.')))


    # Patterns whose full power/brake tables come from the VvvfGeeks YAML-Files recreations (commit 2f83dc2c),
    # cross-checked against independent measurements where one exists: the Siemens scale against the Wikimedia
    # Commons recording Keikyun1000.ogg (its 2*Fc steps), the Hitachi fall-and-rise against vvvfdb's H2I-2 notes and
    # the Tobu 50050 plot. CHM/SHE pulse modes are approximated by sine-triangle PWM with the same pulse count.
    # Rows: (from_hz, carrier_hz, slope, pulses, modulation at from_hz, modulation slope); slope=None for 1P.
    def table(rows):
        result = []
        for start, carrier, slope, pulses, modulation, modulation_slope in rows:
            value = dict(from_hz=start, carrier_hz=carrier, slope=slope, pulses=pulses)
            if pulses != 1:
                value.update(modulation=round(modulation, 4), modulation_slope=round(modulation_slope, 5))
            result.append(value)
        return result
    def ramp(start, end, a, b):
        return (b - a) / (end - start)
    v8_scale = ((0, 170.6), (.93, 191.6), (1.68, 217.4), (2.4, 227.7), (3.09, 255.4), (3.96, 287.6), (4.76, 304.2),
                (5.5, 341.2), (6.84, 390))
    for name, levels, hz_per_mps, source, powering, braking in (
        # Pitch and switch points from hayabusa255's Keikyu N1000 V8 acoustic fit (PR feat/keikyu-siemens-gto-v8):
        # f = 1.95 q, q = 2.27 speed, pitch factor .975. Pulse counts are chosen so that this synthesizer's loudest
        # lines (P +- 2 and 2P +- 1 times f) land on the V8 bank orders (36f, 30f, 24f, 18f/12f, 6f).
        ('siemens_gto', 2, 4.4265, 'N1000_SIEMENS_GTO.yaml',
         [(f, c, 0, 0, .1 + .01933 * f, .01933) for f, c in v8_scale]
         + [(f, 390, 0, p, .1 + .01933 * f, .01933) for f, p in ((22.43, 17), (25.94, 15), (29.84, 11), (37.25, 9))]
         + [(52.06, 390, 0, 1, 0, 0)],
         [(0, 390, 0, 0, .1, .0135)]
         + [(f, 390, 0, p, .1 + .0135 * f, .0135) for f, p in ((21.84, 17), (25.54, 15), (29.05, 11), (41.34, 9), (51.09, 5))]
         + [(56.16, 390, 0, 1, 0, 0)]),
        ('siemens_igbt', 2, 4.54, 'N1000_SIEMENS_IGBT.yaml',
         [(0, 600, 0, 0, .1, .017), (10, 600, ramp(10, 37.156, 600, 1000), 0, .27, .017), (37.156, 1000, 0, 0, .7317, .017),
          (38.936, 1000, 0, 11, .7618, ramp(38.936, 44.519, .7618, .8567)), (44.519, 1000, 0, 9, .8567, ramp(44.519, 62.597, .8567, 1.1639)),
          (62.597, 1000, 0, 7, 1.19, ramp(62.597, 64.58, 1.19, 1.2179)), (64.58, 1000, 0, 5, 1.2179, ramp(64.58, 80, 1.2179, 1.25)),
          (80, 1000, 0, 1, 0, 0)],
         [(0, 600, 0, 0, .1, .01476), (10, 600, ramp(10, 37.156, 600, 1000), 0, .2476, .01476), (37.156, 1000, 0, 0, .6484, .01476),
          (39.961, 1000, 0, 11, .6896, ramp(39.961, 44.468, .6896, .7561)), (44.468, 1000, 0, 9, .7561, ramp(44.468, 64.453, .7561, 1.0509)),
          (64.453, 1000, 0, 7, 1.0509, ramp(64.453, 73, 1.0509, 1.177)), (73, 1000, 0, 5, 1.1777, ramp(73, 74.355, 1.1777, 1.2523)),
          (74.355, 1000, 0, 3, 1.25, 0), (80, 1000, 0, 1, 0, 0)]),
        ('hitachi_igbt', 2, 5.23, 'JRE_E231_HITACHI.yaml',
         [(0, 1045, 0, 0, 0, .02115), (23, 1045, ramp(23, 48.9, 1045, 710), 0, .4864, .02115),
          (49, 710, ramp(49, 60, 710, 1750), 0, 1.0363, .02115), (60, 1750, 0, 3, .7, ramp(60, 68, .7, 1)), (67, 1750, 0, 1, 0, 0)],
         [(0, 1045, 0, 0, 0, .01918), (29, 1045, ramp(29, 55.9, 1045, 700), 0, .5562, .01918),
          (56, 700, ramp(56, 67, 700, 1600), 0, 1.074, .01918), (67, 1600, 0, 3, .7, ramp(67, 75, .7, .85)), (73, 1600, 0, 1, 0, 0)]),
        ('mitsubishi_gto', 3, 5.23, 'JRE_209_MITSUBISHI.yaml',
         [(0, 20, 0, 57, .02, ramp(0, 59, .02, 1)), (9, 20, 0, 33, .167, ramp(9, 59, .167, 1)), (19, 20, 0, 21, 19 / 59, 1 / 59),
          (29, 20, 0, 9, .494, ramp(29, 59, .494, 1)), (45, 20, 0, 3, .695, ramp(45, 53, .695, .84)), (53, 20, 0, 1, 0, 0)],
         [(0, 20, 0, 33, 0, .34 / 19), (19, 20, 0, 21, 19 * .715 / 40, .715 / 40), (40, 20, 0, 9, .725, ramp(40, 50, .725, .805)),
          (49, 20, 0, 3, 49 / 68.5, 1 / 68.5), (60, 20, 0, 1, 0, 0)]),
        # Tokyu 9000 Hitachi GTO: async 200 Hz -> 45-27-15-9-5-3P -> wide (overmodulated) 3P -> 1P. The relative switch
        # points of the owner's WaveTone spectrograms (Tokyu_9000_A/B_1) agree with this table within about 3 %.
        # 4.49 Hz/(m/s): 4-pole motor, gear 85:14, 860 mm wheels.
        ('hitachi_gto', 2, 4.49, 'TOKYU_9000_HITACHI_GTO.yaml',
         [(0, 200, 0, 0, 0, .148 / 6), (6, 200, 0, 45, .148, ramp(6, 7, .148, .172)), (7, 200, 0, 27, .174, ramp(7, 16, .174, .397)),
          (16, 200, 0, 15, .397, ramp(16, 28, .397, .697)), (28, 200, 0, 9, .664, ramp(28, 36, .664, .853)),
          (36, 200, 0, 5, .707, ramp(36, 43, .707, .843)), (43, 200, 0, 3, .851, ramp(43, 48.5, .851, .953)),
          (48.5, 200, 0, 3, 1.05, ramp(48.5, 51, 1.05, 1.3)), (51, 200, 0, 1, 0, 0)],
         [(0, 200, 0, 0, .08, ramp(0, 6, .08, .121)), (6, 200, 0, 45, .121, ramp(6, 8, .121, .162)),
          (8, 200, 0, 27, .164, ramp(8, 16, .164, .327)), (16, 200, 0, 15, .326, ramp(16, 27, .326, .552)),
          (27, 200, 0, 9, .526, ramp(27, 42, .526, .819)), (42, 200, 0, 5, .679, ramp(42, 52, .679, .839)),
          (52, 200, 0, 3, .847, ramp(52, 56.5, .847, .915)), (56.5, 200, 0, 3, 1.05, ramp(56.5, 62, 1.05, 1.3)),
          (62, 200, 0, 1, 0, 0)]),
    ):
        v8 = name == 'siemens_gto'
        # The original ID plays the dedicated V23 synthesizer in game (JSON only as fallback); the _table ID keeps the
        # 0.3.53 sound of this same table through the shared PWM synthesizer.
        for out in (name, 'siemens_gto_table') if v8 else (name,):
          g.write_json(g.ASSETS / 'vvvf_profiles' / (out + '.json'), dict(
            format=2, model='three_phase_pwm', pwm_levels=levels, hz_per_mps=hz_per_mps, slip_hz=0 if v8 else 1,
            attack_seconds=.04, release_seconds=.10, slew_hz_per_second=140, gain=.45, motor_gain=.2 if levels == 2 else .18,
            carrier_gain=.1, sideband_gain=.9, hysteresis_hz=.25, start_hz=0, carrier_jitter_hz=0,
            carrier_response_seconds=.003, bands=table(powering), braking_bands=table(braking),
            evidence=dict(source='hayabusa255 Keikyu N1000 Siemens GTO V8 acoustic fit; pulse modes after YAML-Files ' + source
                          if v8 else 'https://github.com/VvvfGeeks/YAML-Files/blob/2f83dc2cd0466b35ce9720d5101164656064f70c/VVVF/' + source,
                          accuracy='Community recreation of the control table (not a manufacturer specification); CHM modes '
                                   'approximated by synchronous sine-triangle PWM. Speed conversion and resonances are game calibration.')))


def substation(g):
    """A passive, wired CEE transformer station; no source or artificial voltage boost."""
    import struct
    s = g.Structure(9, 5)
    for x in range(9):
        for z in range(9):
            s.block(x, 0, z, 'minecraft:dirt' if (x, z) == (7, 6) else 'minecraft:smooth_stone')
    for z, facing, turns in ((4, 'south', 40), (5, 'north', 10)):
        nbt = g.compound([g.named(8, 'id', g.text('electroenergetics:transformer_core')),
                          g.named(3, 'ScrollValue', g.integer(turns))])
        s.block(4, 1, z, 'electroenergetics:transformer_core', nbt=nbt, facing=facing, logged_state='oillogged')
    for x in (2, 3, 5, 6):
        for z in range(3, 7):
            for y in (1, 2):
                s.block(x, y, z, 'electroenergetics:radiator_panel', facing='west' if x < 4 else 'east',
                        roll='false', logged_state='dry')
    for z in (3, 6):
        s.block(4, 1, z, 'electroenergetics:radiator_panel', facing='north' if z == 3 else 'south',
                roll='false', logged_state='dry')
    s.block(7, 1, 6, 'electroenergetics:ground_rod')
    s.block(7, 2, 2, 'electroenergetics:catenary_holder', style='standard', waterlogged='false')
    wires = []
    for source, target in (((0, 4, 1, 5), (0, 7, 2, 2)), ((1, 4, 1, 5), (0, 7, 1, 6))):
        # InWorldNode.CODEC is [terminal, x, y, z], encoded as an NBT int array.
        def node(name, values):
            return g.named(11, name, g.integer(4) + b''.join(g.integer(v) for v in values))
        length = sum((a - b) ** 2 for a, b in zip(source[1:], target[1:])) ** .5 + 1
        wires.append(g.compound([node('Node1', source), node('Node2', target),
            g.named(8, 'WireType', g.text('electroenergetics:iron_bus')), g.named(6, 'Length', struct.pack('>d', length)),
            g.named(5, 'Temperature', struct.pack('>f', 0)), g.compounds('Attachments', [])]))
    extra = [g.named(10, 'electroenergetics_data', g.compound([g.compounds('Connections', wires)]))]
    s.save(g.ASSETS / 'ponder/traction_substation.nbt', extra)
    s.save(g.DATA / g.MOD / 'structure/traction_substation.nbt', extra)
    s.save(g.ROOT / 'docs/schematics/traction_substation.nbt', extra)
    g.Structure(25, 9).save(g.DATA / g.MOD / 'structure/test_substations.nbt')


def railway_power(g):
    """CEE schematic metadata carries actual feed wiring and two catenary spans."""
    import struct
    s = g.Structure(15, 9)
    for x in range(15):
        for z in range(15):
            s.block(x, 0, z, 'minecraft:dirt' if (x, z) in ((1, 6), (14, 13)) else 'minecraft:smooth_stone')
    for z in (7, 11):
        for x in range(3, 14):
            s.block(x, 1, z, 'create:track', shape='xo', waterlogged='false', has_be='false')
        for x in range(5, 10):
            for depth in (z - 1, z, z + 1):
                if depth == z:
                    if x in (5, 9):
                        s.block(x, 2, depth, 'create:small_bogey', axis='x', waterlogged='false', upside_down='false')
                    elif x == 6:
                        material = g.compound([g.named(8, 'Name', g.text('minecraft:oak_planks'))])
                        item = g.compound([g.named(8, 'id', g.text('minecraft:oak_planks')), g.named(3, 'count', g.integer(1))])
                        nbt = g.compound([g.named(8, 'id', g.text(g.MOD + ':underfloor_equipment')), g.named(10, 'Material', material), g.named(10, 'Item', item)])
                        s.block(x, 2, depth, g.MOD + ':underfloor_gto_vvvf', nbt=nbt)
                    else:
                        s.block(x, 2, depth, 'electroenergetics:red_electric_motor', facing='east', logged_state='dry', roll='false')
                else:
                    s.block(x, 2, depth, 'minecraft:oak_slab', type='top', waterlogged='false')
        s.block(7, 3, z, 'electroenergetics:pantograph', facing='east', double='false')
        for x in (4, 12):
            back = 5 if z == 7 else 13
            for y in range(1, 6):
                s.block(x, y, back, 'create:metal_girder', axis='y', waterlogged='false')
            for depth in range(min(z, back) + 1, max(z, back)):
                if depth != z:
                    s.block(x, 6, depth, 'create:metal_girder', axis='z', waterlogged='false')
            s.block(x, 6, back, 'create:metal_girder', axis='z', waterlogged='false')
            s.block(x, 6, z, 'electroenergetics:catenary_holder', style='standard', waterlogged='false')
    s.block(1, 1, 4, 'electroenergetics:creative_battery', facing='up', ac='false')
    s.block(1, 1, 6, 'electroenergetics:ground_rod')
    s.block(13, 1, 13, 'electroenergetics:creative_battery', facing='up', ac='false')
    s.block(14, 1, 13, 'electroenergetics:ground_rod')
    def array(name, values):
        return g.named(11, name, g.integer(len(values)) + b''.join(g.integer(v) for v in values))
    connections = []
    for a, b in (((1, 1, 1, 4), (0, 4, 6, 7)), ((0, 1, 1, 4), (0, 1, 1, 6)),
                 ((0, 4, 6, 7), (0, 4, 6, 11)), ((1, 13, 1, 13), (0, 12, 6, 11)),
                 ((0, 13, 1, 13), (0, 14, 1, 13))):
        length = sum((a[i] - b[i]) ** 2 for i in range(1, 4)) ** .5 + 1
        connections.append(g.compound([array('Node1', a), array('Node2', b),
            g.named(8, 'WireType', g.text('electroenergetics:iron_bus')),
            g.named(6, 'Length', struct.pack('>d', length)), g.named(5, 'Temperature', struct.pack('>f', 0)), g.compounds('Attachments', [])]))
    catenary = [g.compound([array('Pos1', (4, 6, z)), array('Pos2', (12, 6, z))]) for z in (7, 11)]
    extra = [g.named(10, 'electroenergetics_data', g.compound([g.compounds('Connections', connections), g.compounds('Catenary', catenary)]))]
    for scene in ('train_power_flow', 'train_power_budget', 'train_grid_sag', 'train_dynamics', 'train_high_capacity'):
        s.save(g.ASSETS / 'ponder' / (scene + '.nbt'), extra)


def instruments(g):
    s = g.Structure(9, 9, 'minecraft:smooth_stone')
    for x in range(1, 8):
        s.block(x, 1, 4, 'create:track', shape='xo', waterlogged='false', has_be='false')
    for x in (2, 6):
        s.block(x, 2, 4, 'create:small_bogey', axis='x', waterlogged='false', upside_down='false')
    for x, name in ((3, 'underfloor_gto_vvvf'), (4, 'underfloor_accumulator')):
        material = g.compound([g.named(8, 'Name', g.text('minecraft:oak_planks'))])
        item = g.compound([g.named(8, 'id', g.text('minecraft:oak_planks')), g.named(3, 'count', g.integer(1))])
        nbt = g.compound([g.named(8, 'id', g.text(g.MOD + ':underfloor_equipment')), g.named(10, 'Material', material), g.named(10, 'Item', item)])
        s.block(x, 2, 4, g.MOD + ':' + name, nbt=nbt)
    s.block(5, 2, 4, 'electroenergetics:red_electric_motor', facing='east', roll='false', logged_state='dry')
    s.block(4, 3, 4, 'electroenergetics:pantograph', facing='east', double='false')
    s.block(5, 2, 3, 'minecraft:oak_planks')
    s.block(5, 3, 3, g.MOD + ':train_monitor', facing='north')
    s.block(3, 3, 4, 'create:controls', facing='west')
    s.block(2, 3, 4, 'create:blaze_burner', blaze='smouldering')
    for x in (1, 7):
        for y in range(1, 6):
            s.block(x, y, 2, 'create:metal_girder', x='false', z='false', waterlogged='false')
        for z in (2, 3):
            s.block(x, 6, z, 'create:metal_girder', x='false', z='true', waterlogged='false')
        s.block(x, 6, 4, 'electroenergetics:catenary_holder', style='standard', waterlogged='false')
    for name in ('train_accumulator', 'train_monitor'):
        s.save(g.ASSETS / 'ponder' / (name + '.nbt'))


def high_capacity_wires(g):
    g.shaped('high_capacity_wire', ['CCC', 'CSC', 'CCC'], {'C': 'electroenergetics:copper_wire',
             'S': g.PLANT + ':stainless_steel_sheet'}, 4)
    g.shaped('high_capacity_wire_spool', [' W ', 'WSW', ' W '], {'W': g.MOD + ':high_capacity_wire',
             'S': 'electroenergetics:empty_spool'})
    g.write_json(g.ASSETS / 'models/item/high_capacity_wire.json', {'parent': 'electroenergetics:item/copper_wire'})
    g.write_json(g.ASSETS / 'models/item/high_capacity_wire_spool.json', {'parent': 'electroenergetics:item/copper_wire_spool'})
