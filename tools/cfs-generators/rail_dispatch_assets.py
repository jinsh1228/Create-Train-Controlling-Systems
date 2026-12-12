"""Art, recipe and Ponder blueprint for the rail dispatch computer."""

BLOCK = 'rail_dispatch_computer'
BLOCKS = (BLOCK,)
BLOCK_NAMES = {BLOCK: ('Rail Dispatch Computer', '運行管理コンピュータ')}
TEXTS = {
    'power': ('CEE 120 V / 40 W, rear terminals', 'CEE 120 V・40 W、背面端子'),
    'system': ('Rail Dispatch System', '運行管理システム'),
    'service_setup': ('Services', '運行設定'),
    'view': ('Display', '表示'),
    'view.monitor': ('Line monitor', '在線モニタ'),
    'view.operation': ('Control panel', '操作盤'),
    'too_small': ('Needs an LCD board of at least %s × %s panels', '横%s枚×縦%s枚以上の液晶ボードが必要です'),
    'board_size': ('This board: %s × %s', 'このボード：横%s枚×縦%s枚'),
    'choose': ('Select a line', '路線を選択'),
    'anchor_missing': ('Face the direction of travel and aim at a straight Create track.', '進行方向を向き、Createの直線線路に照準を合わせてください。'),
    'config_disconnected': ('Pattern %s has a leg with unresolved or disconnected sections.', '運行パターン%sに、未確定または接続しない線路区間があります。'),
    'single_config_check': ('Check single track %s: reverse paths must share one Create signal block.', '単線%sを要確認。両方向の線路が一致し、Createの同じ閉そくに収まるようにしてください。'),
    'single_track': ('Single track', '単線区間'),
    'single_wait': ('Waiting for single track', '単線の空き待ち'),
    'single_red': ('Signal held red on single-track route', '単線方面の停止信号'),
    'single_check': ('Check single-track block', '単線閉そくを要確認'),
    'unset': ('No line', '路線未選択'),
    'choose_hint': ('Choose a line in Line Control', '運行制御の矢印で路線を選びます'),
    'no_lines': ('No Railways Navigator line exists', 'Navigatorの路線がありません'),
    'offline': ('Computer has no usable CEE power', 'コンピュータの給電不足'),
    'permission': ('Only the computer owner or an operator can change this line.', '運行設定を変更できるのは設置者または管理者です。'),
    'block_closed': ('Signal block closed to entry.', '閉塞区間を進入禁止にしました。'),
    'block_reopened': ('Signal block reopened.', '閉塞区間の進入禁止を解除しました。'),
    'block_closed_elsewhere': ('This block is closed by another line controller.', 'この閉塞区間は別の運行管理コンピュータで進入禁止に設定されています。'),
    'block_inactive': ('Enable dispatch before closing a block.', '閉塞区間を進入禁止にするには運行制御を有効にしてください。'),
    'block_limit': ('This line already has 256 block closures.', 'この路線では閉塞区間の進入禁止を256件まで登録できます。'),
    'duplicate': ('This line already has an active computer here.', 'このディメンションでは同じ路線を別のコンピュータが管理しています。'),
    'monitor': ('Monitoring', '監視中'),
    'running': ('Running', '運行中'),
    'held': ('Held at station', '駅で抑止中'),
    'stopping': ('Stop requested', '停止処理中'),
    'outside': ('Not controlled', '制御対象外'),
    'station': ('At station', '停車中'),
    'waiting': ('Departure held', '発車待機中'),
    'priority_wait': ('Yielding to an express', '優等列車を待避中'),
    'priority_release': ('Overtaking wait expired', '待避の上限で解除'),
    'signal': ('Waiting for signal', '信号待ち'),
    'stalled': ('Stalled', '走行不能'),
    'unknown': ('Position unknown', '位置未確認'),
    'trains': ('%s trains', '%s編成'),
    'pattern': ('Pattern %s/%s', '停車パターン %s/%s'),
    'off_map': ('Not on map', '路線図の外'),
    'no_trains': ('No trains on this line', 'この路線に編成がありません'),
    'no_pattern': ('No train has a readable stopping pattern', '停車順を確認できる編成がありません'),
    'panel_alerts': ('Alerts', 'アラート情報'),
    'alert_none': ('No alerts', '異常はありません'),
    'alert_offline': ('Computer has no usable CEE power', 'コンピュータの給電不足'),
    'alert_line_stopped': ('Whole line stopped', '全線停止中'),
    'alert_interval_long': ('Intervals stay longer than the target: add trains or shorten stops', '目標より到着間隔が長いままです（編成数・停車時間を確認）'),
    'alert_delay': ('%s late', '遅れ %s'),
    'alert_more': ('%s more', 'ほか%s件'),
    'near_at': ('at %s', '%s駅'),
    'near_next': ('before %s', '%s手前'),
    'panel_interval': ('Arrival Intervals', '到着間隔の監視'),
    'chart_target': ('Target %s s', '目標 %s秒'),
    'chart_axis': ('Last arrival interval per stop (s)', '停車ごとの直前の到着間隔（秒）'),
    'panel_stations': ('Stations', '駅の状況'),
    'col_station': ('Station', '駅'),
    'col_platform': ('At platform', '在線'),
    'col_next': ('Next arrival', '次の到着'),
    'panel_operation': ('Line Control · targets', '運行制御 ― 目標'),
    'interval': ('Arrival interval  %s s', '到着間隔  %s 秒'),
    'line_dwell': ('Stop time  %s s', '停車時間  %s 秒'),
    'disable': ('Disable control', '制御解除'),
    'enable': ('Enable control', '制御開始'),
    'resume': ('Resume line', '全線再開'),
    'confirm': ('Confirm stop', '停止を確定'),
    'stop': ('Stop line', '全線停止'),
    'panel_train': ('Train Details', '列車情報詳細'),
    'panel_station': ('Station Details', '駅情報'),
    'selected_none': ('Nothing selected', '選択なし'),
    'hint_train': ('Right-click a train on the line monitor: control only that train', '在線モニタで列車を右クリック：その列車だけを操作'),
    'hint_station': ('Right-click a station on the monitor or below: set its stop time', '在線モニタか駅の状況で駅を右クリック：停車時間を設定'),
    'bound_for': ('For %s', '%s行'),
    'bound_unknown': ('No destination', '行先なし'),
    'now_at': ('Now at %s', '現在：%s駅'),
    'now_before': ('Now before %s', '現在：%s駅手前'),
    'train_hold': ('Hold train', '編成を抑止'),
    'train_resume': ('Release train', '編成を再開'),
    'held_mark': ('H', '抑'),
    'speed_limit': ('Limit %s', '制限%s'),
    'next_limit': ('Next %s', '次は%s'),
    'next_limit_end': ('Limit ends ahead', '先で制限解除'),
    'ats_absent': ('No ATS', 'ATS未装備'),
    'ats_off': ('ATS unpowered', 'ATS無給電'),
    'ats_ready': ('ATS ready', 'ATS待機'),
    'ats_braking': ('ATS braking', 'ATS制動中'),
    'ats_cut_out': ('ATS cut out', 'ATS開放中'),
    'signal_aspect.1': ('Green signal', '信号・進行'),
    'signal_aspect.2': ('Yellow signal', '信号・注意'),
    'signal_aspect.3': ('Red signal', '信号・停止'),
    'signal_aspect.4': ('Invalid signal', '信号・無効'),
    'signal_distance': ('%s %s blocks', '%s %sブロック先'),
    'deselect': ('Deselect', '選択解除'),
    'direction': ('towards %s', '%s方面'),
    'gap': ('Last arrival interval  %s s', '直前の到着間隔  %s 秒'),
    'gap_unknown': ('No arrival interval yet', '到着間隔は未計測'),
    'dwell': ('Stop  %s s', '停車  %s 秒'),
    'dwell_own': ('This station has its own stop time', 'この駅独自の停車時間'),
    'dwell_line': ('Follows the line: %s s', '路線の設定どおり（%s秒）'),
    'dwell_reset': ('Use line', '路線の設定'),
    'seconds': ('%s s', '%s秒'),
    'section_count': ('%s/%s in %s s', '%s/%s本・%s秒'),
    'section_unresolved': ('Check track', '線路を要確認'),
    'destination_queue': ('Queue %s', '%sを予約'),
    'destination_pending': ('Queued: %s', '切替予約 %s'),
    'destination_queued': ('Queued destination pattern: %s', '行先変更を予約しました　%s'),
    'config_resolved': ('Resolved track sections: %s', '照合済みの線路区間 %s件'),
    'config_reloaded': ('Saved %s routes, %s/%s track sections resolved', '路線%s件を保存、線路区間%s/%s件を照合'),
    'config_validated': ('Checked %s routes, %s/%s track sections resolved', '路線%s件を検証、線路区間%s/%s件を照合'),
    'config_unresolved': ('Check track anchors: %s', '基準点を要確認　%s'),
    'config_error': ('Could not read %s (%s)', '%s を読み込めません　%s'),
    'template_invalid': ('The source train schedule does not match the pattern', '元の列車の時刻表が運行パターンに一致しません'),
    'template_saved': ('Destination schedule template saved', '行先変更用の時刻表を保存しました'),
    'minutes_seconds': ('%s min %s s', '%s分%s秒'),
}
PONDER = {BLOCK: [
    ('Managing a railway line from a board', '液晶ボードで路線を管理する'),
    ('Create the line and group the platforms into station tags in Railways Navigator. Then select the line on the control panel.',
     'Navigatorで路線を作り、同じ駅のホームを駅タグでまとめます。操作盤の上段でその路線を選びます。'),
    ('Wire the computer at the rear. On each LCD board, wire the bottom-left panel as seen from behind. At 120 V the computer uses 40 W and each panel uses 20 W.',
     'コンピュータの背面端子と、各液晶ボードを背面から見て左下の端子にCEEを配線します。120 Vでコンピュータは40 W、液晶は1枚20 Wです。'),
    ("Use two LCD boards: a line monitor of at least 6 × 2 panels and a control panel of at least 5 × 2. Link each board to a control computer and open the line monitor or control panel app on it. An LCD no longer accepts this computer directly.",
     '液晶ボードを2つ使います。在線モニタは横6枚×縦2枚以上、操作盤は横5枚×縦2枚以上です。それぞれを共通制御コンピュータに接続し、在線モニタか運行操作盤のアプリを開きます。液晶はこのコンピュータを直接は受け付けません。'),
    ('The line monitor draws the track, its platforms and signals, and each train with its name, service and destination. The control panel chooses the line and sets the target arrival interval, the stop time at every station, control and Stop line.',
     '在線モニタには線路・ホーム・信号と、列車（列車名・種別・行先の札）を表示します。操作盤で路線を選び、到着間隔の目標・全駅の停車時間・制御の開始・全線停止を設定します。'),
    ('Right-click a train on the monitor to hold only that train from the control panel. Right-click a station to give it its own stop time. The computer holds trains at stations and slows them between stations to keep the target.',
     '在線モニタで列車を右クリックすると、操作盤からその列車だけを抑止できます。駅を右クリックすると、その駅独自の停車時間を設定できます。コンピュータは目標に合わせて、駅での停車を延ばし、駅間で速度を落とします。'),
    ('A selected train shows its active speed limit, the next signal and the state of its ATS. Railway protection takes priority over interval control.',
     '列車を選ぶと、現在の速度制限、前方信号、ATSの状態を確認できます。運行間隔の調整より鉄道の保安を優先します。'),
    ('A held or stopped train continues to its next scheduled stop. The normal signals and braking rules always apply.',
     '抑止や全線停止をかけた列車は、次の停車駅まで進んでから止まります。通常の信号と制動規則は常に適用されます。'),
    ('Open Services on the control panel. Add stops and mark both turnback stations. The next turnback is the destination. On the Trains tab, assign the service and check the assigned trains. Give each train a Create schedule with Follow dispatch control.',
     '操作盤の「運行設定」で停車駅を追加し、両端の駅を折返しにします。進行方向の折返し駅が行先になります。「編成」で割り当てを確認し、各列車の時刻表に「運行管理システムに任せる」を指定します。'),
    ('In the stop order, mark a signal cabin as Technical. Trains still stop there to meet or reverse. Passenger screens skip the stop and the automatic doors remain closed.',
     '停車順で信号場を「客扱いなし」にします。行き違いや折返しの停車は行います。発車標と車内LCDには案内せず、自動でドアを開けません。'),
    ('Use Short turn to copy a service, shorten its stop order and mark both termini. On the Trains tab, assign the full route or the short turn to each train.',
     '「折返便を追加」で種別の停車順を複製し、運転する区間に絞って両端を折返しにします。「編成」で全区間運転と途中折返しを割り当てます。'),
    ('To use a reversing platform, give its Create station its own platform in the same Navigator tag. In the short turn, select that platform. It needs a route in and a route back out, signals, and a cab at each end.',
     '折返し専用線にはCreate駅を置き、Navigatorで同じ駅タグの別番線にします。折返し便ではその番線を選びます。進入・逆向きの発車ができる配線、信号、前後の運転台が必要です。'),
    ("For a turnback siding, add the arrival platform, the siding's Create station, then the departure platform. Mark only the siding as Reverse and Technical. To reverse on the main, mark the passenger platform as Reverse and provide a crossover to the return track.",
     '引上げ線を使うときは、到着ホーム、引上げ線のCreate駅、出発ホームの順に登録し、引上げ線だけを「逆出発」「客扱いなし」にします。本線ホームで折り返すときは、そのホームを「逆出発」にし、復路へ渡れる分岐を用意します。'),
    ('In Track sections, select the ends and check the intermediate stations. A double arrow marks a reversal. Put that platform in the train\'s stop order. Use a waypoint to choose a branch, or Next section to change the track type.',
     '「線路区間」で両端を選ぶと途中駅が出ます。↔の番線は列車の停車順にも入れます。分岐では経由点で線路を指定でき、種類が変わる駅では「次の区間」を使います。'),
    ('Group platforms at each end in one Navigator station tag. In Track sections, use Add start or Add end for each connected platform. At a terminus, give the tracks separate signal blocks so trains can wait and depart in priority order.',
     '始点側・終点側の番線をそれぞれ同じ駅タグに入れます。「線路区間」で、つながる番線ごとに「始点に追加」または「終点に追加」を押します。終着駅は番線を別々の閉そくにし、優先度に応じて列車が待てるようにします。'),
    ('For four tracks, register each track separately in Track sections. Give a bypass track its own Create station and choose Pass only under Platforms. The diagram shows that track and its signals without a platform.',
     '複々線は「線路区間」で1線ずつ登録します。通過線にもCreate駅を置き、「番線」で「通過専用」にします。配線図には線路と信号を表示し、ホームは表示しません。'),
    ('Set which doors open in each Create station. The line monitor draws a platform on each opening side. Facing platforms with enough overlap and no track between them appear as one island.',
     'Createの駅でドアを開く向きを設定すると、その側にホーム帯が付きます。向かい合うホーム帯が十分に重なり、間に線路がなければ、一枚の島式ホームになります。'),
    ('For through running, use Next line in the stop order to choose which computer controls the leg after that stop. Assign the train once. The receiving line controls the departure from the junction.',
     '直通では停車順の「発車路線」で、この駅から次の駅までの担当を選びます。編成の割り当ては1回です。接続駅からの発車は直通先の路線が管理します。'),
    ('For a single-track meet, group the two platforms in Railways Navigator and give them separate Create signal blocks. In Track sections, choose the alternate platform at the intermediate station. Use the corresponding platforms in each train\'s stop order.',
     '行き違い駅の番線をNavigatorで同じ駅グループに入れ、Create信号で別の閉そくにします。「線路区間」の途中駅で相手の番線を選び、列車の停車順にそれぞれの番線を指定します。'),
    ('Sneak and right-click a signalled block to restrict trains on this dispatch line. Administrator-controlled lines can close it to all trains. Trains inside can leave. Click the same way to reopen it.',
     '配線図の信号のある線路をスニークしながら右クリックすると、担当列車の進入を止めます。管理者運用の路線では全列車を対象にします。在線中の列車は退出でき、同じ操作で解除できます。'),
    ("Set platform ranks in Platforms and service priority in Stops. The controller compares journeys to the next refuge, including intermediate stops. If a priority train falls far enough behind, a waiting train can leave.",
     '「番線」で番線の順位を、「停車順」で種別の優先度を設定します。途中の停車時間を含め、次の待避駅までの走行を比較します。優等列車が遅れ、そこまで先行できる場合は待避中でも発車できます。'),
]}


def generate():
    import generate_assets as g

    def cuboid(start, end, body, front=None):
        faces = {side: {'texture': '#' + (front if side == 'north' and front else body)}
                 for side in ('north', 'south', 'east', 'west', 'up', 'down')}
        return {'from': start, 'to': end, 'faces': faces}

    def texture(name, base, edge, shade, details):
        image = g.Texture()
        image.box(0, 0, 15, 15, base)
        image.box(0, 0, 15, 0, edge)
        image.box(0, 0, 0, 15, edge)
        image.box(0, 15, 15, 15, shade)
        image.box(15, 0, 15, 15, shade)
        for rectangle, color in details:
            image.box(*rectangle, color)
        image.save('block', BLOCK + '_' + name)

    texture('case', '43494a', '626966', '292d30',
            [((2, 4 + row * 2, 13, 4 + row * 2), '282f31') for row in range(5)])
    texture('front', '263235', '58625f', '181f20', [
        ((3, 3, 12, 8), '101c20'), ((4, 5, 10, 5), '65998f'),
        ((4, 6, 8, 6), '406f67'), ((3, 12, 4, 13), '90b980'),
        ((6, 12, 7, 13), 'c59e60'), ((10, 11, 13, 13), '39484b')])
    texture('terminal', '8f7145', 'c8aa70', '4c3b2c', [((6, 6, 9, 9), '332d25')])
    model = {
        'parent': 'minecraft:block/block',
        'textures': {name: g.tex(BLOCK + '_' + name) for name in ('case', 'front', 'terminal')},
        'elements': [cuboid([0, 0, 0], [16, 16, 15], 'case', 'front'),
                     cuboid([3, 7, 15], [6, 11, 16], 'terminal'),
                     cuboid([10, 7, 15], [13, 11, 16], 'terminal')],
        'display': {'gui': {'rotation': [25, 225, 0], 'translation': [0, 0, 0], 'scale': [.8, .8, .8]}}
    }
    model['textures']['particle'] = model['textures']['case']
    g.write_json(g.ASSETS / ('models/block/' + BLOCK + '.json'), model)
    g.facing_state(BLOCK)
    g.block_item(BLOCK)
    g.shaped(BLOCK, ['SLS', 'RMR', 'SCS'], {
        'S': f'{g.PLANT}:stainless_steel_sheet', 'L': f'{g.MOD}:lcd_module', 'R': 'minecraft:redstone',
        'M': f'{g.MOD}:microprocessor', 'C': 'minecraft:copper_ingot'})

    # Two boards with a gap between them: the line monitor (6 x 2) and the control panel (5 x 2), each with its own link.
    scene = g.Structure(13, 5, 'minecraft:smooth_stone')
    for y in (2, 3):
        for x in range(1, 7):
            scene.block(x, y, 6, f'{g.MOD}:lcd_display_board', facing='north', terminals=str((x, y) == (1, 2)).lower())
        for x in range(8, 13):
            scene.block(x, y, 6, f'{g.MOD}:lcd_display_board', facing='north', terminals=str((x, y) == (8, 2)).lower())
    scene.block(6, 1, 3, f'{g.MOD}:{BLOCK}', facing='north')
    scene.block(6, 2, 3, 'create:display_link', facing='up', powered='false')
    scene.block(7, 1, 3, 'create:display_link', facing='east', powered='false')
    scene.block(7, 1, 9, 'electroenergetics:creative_battery', facing='up', ac='false')
    scene.save(g.ASSETS / ('ponder/' + BLOCK + '.nbt'))
