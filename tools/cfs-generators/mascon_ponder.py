"""ZUIKI setup documentation; GLFW axis numbers must be discovered on each actual device."""
PONDER = [
    ('Connecting and calibrating a ZUIKI controller', 'ZUIKIマスコンの接続と校正'),
    ('Put the handle in Neutral before connecting USB. Check that the operating system recognises a game controller, then start Minecraft. CFS reads GLFW joystick axes directly.', 'ハンドルをNにしてUSB接続し、OSでゲームコントローラーとして認識されたことを確認してからMinecraftを起動します。CFSはGLFWのジョイスティック軸を直接読み取ります。'),
    ('Outside the cab, run /cfsmascon devices. Move the handle and run it again: note the device ID and the axis whose raw value changes. Recheck after reconnecting USB.', '運転台の外で /cfsmascon devices を実行します。ハンドルを動かして再実行し、機器IDと値が変わる軸番号を調べます。USBをつなぎ直した場合は再確認します。'),
    ('If no device appears, first check the USB connection and OS recognition. A device that exposes buttons but no joystick axis cannot use this axis calibration.', '一覧に出なければUSB接続とOSの認識を確認します。ボタンだけでジョイスティック軸のない機器は、この軸校正には対応しません。'),
    ('For example, /cfsmascon axis 0 1 selects device 0, axis 1. Those numbers are examples, not universal ZUIKI settings. /cfsmascon auto restores automatic name-based selection.', '例として /cfsmascon axis 0 1 は機器0・軸1を選択します。番号は機器ごとに異なります。/cfsmascon auto で名前による自動選択へ戻せます。'),
    ('Assemble a powered train, pause its schedule and stop. Right-click the Create train controls. Commands must be entered outside the cab because normal GUI keys are captured while driving.', '動力のある列車を組み立て、時刻表を一時停止して停車させ、Createの運転装置を右クリックします。運転中は通常のGUIキーを抑止するため、コマンド設定は運転台の外で行います。'),
    ('Press the calibration key, F8 by default, once to start. Move the physical handle to EB and press it again to record the first sample. The starting press does not record EB.', '校正キー（初期設定F8）を1回押して開始します。実機をEBにして、もう1回押すと最初の測定値が記録されます。開始の1回はEBの記録にはなりません。'),
    ('Record fifteen positions in this order: EB, B8 through B1, N, then P1 through P5. Move the handle fully to each detent, wait for it to settle and press the calibration key once.', 'EB→B8→B7→B6→B5→B4→B3→B2→B1→N→P1→P2→P3→P4→P5の15位置を順に記録します。各位置へ動かして安定してから校正キーを1回押します。'),
    ('Calibration validates distinct ordered centres and handles either axis direction. It is stored on this client. A failed calibration keeps the previous valid settings; correct the axis and retry.', '校正は各位置の値と順序を検証し、軸の反転にも対応します。設定はこのクライアントに保存されます。失敗時は以前の有効な設定を維持するため、軸選択を確認してやり直してください。'),
    ('Return the handle to N to arm control. Check the HUD before trying P1 and B1 at low speed. Disconnection or invalid hardware input requests B8 rather than leaving power applied.', '校正後は実機をNに戻して操作を有効にし、HUDを確認してから低速でP1とB1を試します。切断や無効な入力では、力行を維持せずB8を要求します。'),
    ('EB stays latched while moving. After a complete stop, explicitly select N to reset it. On the keyboard, Z first requests N after stopping; a second press can select P1.', '走行中のEBは保持されます。完全停止後、明示的にNを選んで解除します。キーボードなら停止後のZでNを要求し、次のZでP1を選べます。'),
    ('Default keys are Q for braking, Z for power, E for EB and Escape to leave. All bindings, including calibration and exit, can be changed in the normal Controls menu.', '初期設定はQで制動側、Zで力行側、EでEB、ESCで離脱です。校正と離脱を含め、すべて標準の操作設定から変更できます。'),
    ('While driving, CFS captures ordinary keyboard hotkeys so inventory and other gameplay actions do not compete with the handle. Leave the cab to use them again. T toggles TASC; hold the Create jump key for assisted stopping.', '運転中は通常のキーボード操作を運転用に捕捉し、インベントリなどとの競合を抑えます。離脱後は元へ戻ります。TでTASCを切り替え、Createのジャンプキー長押しで停止支援を使います。'),
]


def generate():
    import generate_assets as g
    s = g.Structure(9, 6, 'minecraft:smooth_stone')
    for x in range(1, 8):
        s.block(x, 1, 4, 'create:track', shape='xo', waterlogged='false', has_be='false')
        for z in (3, 5):
            s.block(x, 2, z, 'minecraft:oak_planks')
    s.block(3, 2, 4, f'{g.MOD}:underfloor_igbt_vvvf', facing='north')
    s.block(4, 2, 4, f'{g.MOD}:underfloor_accumulator', facing='north')
    s.block(5, 2, 4, f'{g.MOD}:train_monitor', facing='west')
    s.block(6, 2, 4, 'minecraft:oak_planks')
    s.block(6, 3, 4, 'create:controls', facing='east')
    s.save(g.ASSETS / 'ponder/zuiki_mascon.nbt')
