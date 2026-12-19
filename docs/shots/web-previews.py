# Re-renders the departure-board previews with the web renderer: node web/tools/dev.mjs, then
# python3 docs/shots/web-previews.py  (Playwright + Chromium; writes docs/train-lcd/images/*.png at 2x; name shots as arguments to render only those)
import sys
from playwright.sync_api import sync_playwright
P = 'create_train_controlling_systems:'
SHOTS = [  # file, preset, screen
 ('hanshin-lcd', 'hanshin-lcd', 'hanshin_lcd_departures'), ('jre-led', 'jre-led', 'jre_led_departures'),
 ('jre-lcd', 'jre-lcd', 'jre_lcd_departures'), ('jrw-led', 'jrw-led', 'jrw_led_departures'),
 ('jrw-led-notices', 'jrw-led-notices', 'jrw_led_departures'), ('jrw-led-leaving', 'jrw-led-leaving', 'jrw_led_departures'), ('jrw-approach', 'jrw-led-approach', 'jrw_led_departures'),
 ('nankai-lcd', 'nankai-lcd', 'nankai_lcd_departures'), ('nankai-lcd-arriving', 'nankai-lcd-arriving', 'nankai_lcd_departures'), ('nankai-lcd-leaving', 'nankai-lcd-leaving', 'nankai_lcd_departures'),
 ('nankai-concourse', 'nankai-concourse', 'nankai_lcd_concourse', '640x256'),
 ('osaka-metro-lcd', 'osaka-metro-lcd', 'osaka_metro_lcd_departures'), ('osaka-metro-lcd-arriving', 'osaka-metro-lcd-arriving', 'osaka_metro_lcd_departures'), ('osaka-metro-lcd-leaving', 'osaka-metro-lcd-leaving', 'osaka_metro_lcd_departures'),
 ('jre-led-platform', 'jre-led-platform', 'jre_led_platform_departures', '1024x256'), ('west-vision', 'west-vision', 'west_vision'),
 ('west-vision-moving', 'moving', 'west_vision'), ('image-demo', 'moving', 'images')]
with sync_playwright() as p:
    b = p.chromium.launch(); pg = b.new_page(viewport={'width': 1600, 'height': 1200}, device_scale_factor=2)
    pg.goto('http://127.0.0.1:8450/'); pg.wait_for_timeout(2000)
    for name, preset, screen, *vp in SHOTS:
        if sys.argv[1:] and name not in sys.argv[1:]: continue
        pg.evaluate("v=>{const s=document.getElementById('viewport');if(![...s.options].some(o=>o.value===v)) s.append(new Option(v,v));s.value=v;s.dispatchEvent(new Event('change'))}", vp[0] if vp else '512x256')
        pg.select_option('#scenario', preset)
        pg.select_option('#screen', P + screen); pg.wait_for_timeout(1500)
        pg.click('#apply'); pg.wait_for_timeout(1500)
        pg.locator('#preview').screenshot(path=f'docs/train-lcd/images/{name}.png', animations='disabled'); from PIL import Image; f=f'docs/train-lcd/images/{name}.png'; i=Image.open(f); i.crop((0,1,i.width,513)).save(f); print(name)
    b.close()
