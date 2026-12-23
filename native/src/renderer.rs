use crate::protocol::{MAX_PIXELS, MAX_SCALE, MAX_SIDE, Request};
#[cfg(test)]
use crate::protocol::{HEIGHT, WIDTH};
use crate::images::{Images, ImageRequests};
use anyrender::ImageRenderer;
use anyrender_vello_cpu::VelloCpuImageRenderer;
use blitz_dom::{Document, DocumentConfig};
use blitz_paint::paint_scene;
use blitz_script::{FetchError, ScriptDocument, ScriptFetcher};
use blitz_traits::shell::{ColorScheme, ShellProvider, Viewport};
use serde_json::Value;
use std::collections::HashMap;
use std::sync::Arc;
use std::sync::atomic::{AtomicBool, Ordering};
use std::time::Instant;
use url::Url;

#[derive(Default)]
struct Redraw(AtomicBool);

impl ShellProvider for Redraw {
    fn request_redraw(&self) {
        self.0.store(true, Ordering::Relaxed);
    }
}

struct NoExternalScripts;

impl ScriptFetcher for NoExternalScripts {
    fn fetch(&self, url: &Url) -> Result<String, FetchError> {
        Err(FetchError::UnsupportedScheme(url.scheme().to_string()))
    }
}

struct Screen {
    document: ScriptDocument,
    redraw: Arc<Redraw>,
    painter: VelloCpuImageRenderer,
    pixels: Vec<u8>,
    previous: Vec<u8>,
    started: Instant,
    images: Images,
    width: u32,
    height: u32,
    scale: u32,
    train: Value,
    clock: Value,
    station: Value,
    facility: Value,
}

fn viewport(width: u32, height: u32, scale: u32) -> Viewport {
    Viewport::new(width * scale, height * scale, scale as f32, ColorScheme::Dark)
}

/// Largest device scale whose frame stays within MAX_PIXELS for this CSS size.
fn max_scale(width: u32, height: u32) -> u32 {
    (1..=MAX_SCALE).rev().find(|scale| width * height * scale * scale <= MAX_PIXELS).unwrap_or(1)
}

impl Screen {
    #[cfg(test)]
    fn new(html: &str, data: &Value, train: &Value, clock: &Value) -> Result<Self, String> {
        Self::open(html, data, train, clock, &Value::Null, &Value::Null, WIDTH, HEIGHT)
    }

    fn open(html: &str, data: &Value, train: &Value, clock: &Value, station: &Value, facility: &Value, width: u32, height: u32) -> Result<Self, String> {
        if !(1..=MAX_SIDE).contains(&width) || !(1..=MAX_SIDE).contains(&height) || width * height > MAX_PIXELS {
            return Err(format!("viewport must be at most {MAX_SIDE}x{MAX_SIDE} CSS px and {MAX_PIXELS} px in total"));
        }
        let scale = max_scale(width, height);
        let redraw = Arc::new(Redraw::default());
        let requests = Arc::new(ImageRequests::default());
        let config = DocumentConfig {
            viewport: Some(viewport(width, height, scale)),
            base_url: Some("https://trainlcd.invalid/".into()),
            shell_provider: Some(redraw.clone()),
            net_provider: Some(requests.clone()),
            ..DocumentConfig::default()
        };
        let mut document = ScriptDocument::from_html(html, config).with_fetcher(NoExternalScripts);
        // JSON.parse preserves data keys such as __proto__ without interpreting them as code.
        let json = serde_json::to_string(&data.to_string()).map_err(|error| error.to_string())?;
        document.eval_json(&format!(
            "globalThis.trainlcd = {{apiVersion: 1, data: JSON.parse({json}), train: null, clock: null, station: null, facility: null, width: {width}, height: {height}}}; null"
        ))?;
        Self::set_train(&mut document, train)?;
        Self::set_clock(&mut document, clock)?;
        Self::set_station(&mut document, station)?;
        Self::set_facility(&mut document, facility)?;
        document.execute_scripts();
        document.eval_json(
            "window.dispatchEvent(new CustomEvent('trainlcd:update', {detail: trainlcd.data})); null",
        )?;
        Ok(Self {
            document,
            redraw,
            painter: VelloCpuImageRenderer::new(width * scale, height * scale),
            pixels: vec![0; (width * height * scale * scale * 4) as usize],
            previous: Vec::new(),
            started: Instant::now(),
            images: Images::new(requests),
            width,
            height,
            scale,
            train: train.clone(),
            clock: clock.clone(),
            station: station.clone(),
            facility: facility.clone(),
        })
    }

    /// Changes the device scale while keeping the CSS layout; the next frame is always sent.
    fn set_scale(&mut self, scale: u32) -> Result<(), String> {
        let max = max_scale(self.width, self.height);
        if !(1..=max).contains(&scale) {
            return Err(format!("scale must be between 1 and {max} for this viewport"));
        }
        if scale == self.scale {
            return Ok(());
        }
        self.scale = scale;
        let (width, height) = (self.width, self.height);
        self.document.inner_mut().set_viewport(viewport(width, height, scale));
        self.painter.resize(width * scale, height * scale);
        self.pixels = vec![0; (width * height * scale * scale * 4) as usize];
        self.previous.clear();
        self.redraw.0.store(true, Ordering::Relaxed);
        Ok(())
    }

    fn set_train(document: &mut ScriptDocument, train: &Value) -> Result<(), String> {
        let json = serde_json::to_string(&train.to_string()).map_err(|error| error.to_string())?;
        document.eval_json(&format!(
            "trainlcd.train = JSON.parse({json}); window.dispatchEvent(new CustomEvent('trainlcd:train', {{detail: trainlcd.train}})); null"
        ))?;
        Ok(())
    }

    fn frame(&mut self) -> Result<Vec<u8>, String> {
        self.frame_at(self.started.elapsed().as_secs_f64())
    }

    fn set_clock(document: &mut ScriptDocument, clock: &Value) -> Result<(), String> {
        let json = serde_json::to_string(&clock.to_string()).map_err(|error| error.to_string())?;
        document.eval_json(&format!(
            "trainlcd.clock = JSON.parse({json}); window.dispatchEvent(new CustomEvent('trainlcd:clock', {{detail: trainlcd.clock}})); null"
        ))?;
        Ok(())
    }

    fn set_facility(document: &mut ScriptDocument, value: &Value) -> Result<(), String> {
        let json = serde_json::to_string(&value.to_string()).map_err(|error| error.to_string())?;
        document.eval_json(&format!("trainlcd.facility = JSON.parse({json}); window.dispatchEvent(new CustomEvent('trainlcd:facility', {{detail: trainlcd.facility}})); null"))?;
        Ok(())
    }

    fn set_station(document: &mut ScriptDocument, station: &Value) -> Result<(), String> {
        let json = serde_json::to_string(&station.to_string()).map_err(|error| error.to_string())?;
        document.eval_json(&format!(
            "trainlcd.station = JSON.parse({json}); window.dispatchEvent(new CustomEvent('trainlcd:station', {{detail: trainlcd.station}})); null"
        ))?;
        Ok(())
    }

    fn frame_at(&mut self, elapsed: f64) -> Result<Vec<u8>, String> {
        let polled = self.document.poll(None);
        let loaded = self.images.load(&mut self.document.inner_mut(), elapsed * 1000.0)?;
        if loaded { self.document.poll(None); }
        let requested = self.redraw.0.swap(false, Ordering::Relaxed);
        if !polled
            && !loaded
            && !requested
            && !self.previous.is_empty()
            && !self.document.inner().is_animating()
            && !self.images.active(elapsed * 1000.0)
        {
            return Ok(Vec::new());
        }
        self.document.inner_mut().resolve(elapsed);
        if self.images.load(&mut self.document.inner_mut(), elapsed * 1000.0)? {
            self.document.poll(None);
            self.document.inner_mut().resolve(elapsed);
        }
        let mut inner = self.document.inner_mut();
        self.images.update(&mut inner, elapsed * 1000.0);
        self.painter.reset();
        self.pixels.fill(0);
        self.painter.render(
            |scene| paint_scene(scene, &mut inner, self.scale as f64, self.width * self.scale, self.height * self.scale, 0, 0),
            &mut self.pixels,
        );
        if self.pixels == self.previous {
            return Ok(Vec::new());
        }
        self.previous.clone_from(&self.pixels);
        Ok(self.pixels.clone())
    }
}

#[derive(Default)]
pub struct Renderer {
    screens: HashMap<String, Screen>,
}

impl Renderer {
    pub fn handle(&mut self, request: Request) -> Result<Vec<u8>, String> {
        match request {
            Request::Open { key, html, data, train, clock, station, facility, width, height, scale } => {
                let mut screen = Screen::open(&html, &data, &train, &clock, &station, &facility, width, height)?;
                screen.set_scale(scale)?;
                let pixels = screen.frame()?;
                self.screens.insert(key, screen);
                Ok(pixels)
            }
            Request::Update { key, train, clock, station, facility, scale } => {
                let screen = self.screens.get_mut(&key).ok_or("screen is not open")?;
                screen.set_scale(scale)?;
                if screen.train != train {
                    Screen::set_train(&mut screen.document, &train)?;
                    screen.train = train;
                    screen.redraw.0.store(true, Ordering::Relaxed);
                }
                if screen.clock != clock {
                    Screen::set_clock(&mut screen.document, &clock)?;
                    screen.clock = clock;
                }
                if screen.station != station {
                    Screen::set_station(&mut screen.document, &station)?;
                    screen.station = station;
                    screen.redraw.0.store(true, Ordering::Relaxed);
                }
                if screen.facility != facility {
                    Screen::set_facility(&mut screen.document, &facility)?;
                    screen.facility = facility;
                    screen.redraw.0.store(true, Ordering::Relaxed);
                }
                screen.frame()
            }
            Request::Frame { key, scale } => {
                let screen = self.screens.get_mut(&key).ok_or("screen is not open")?;
                screen.set_scale(scale)?;
                screen.frame()
            }
            Request::Close { key } => {
                self.screens.remove(&key);
                Ok(Vec::new())
            }
        }
    }
}

#[cfg(test)]
#[path = "image_tests.rs"]
mod image_tests;

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    #[test]
    fn javascript_updates_dom_css_pixels_and_static_frames_are_reused() {
        let mut screen = Screen::new(r#"<style>body {margin:0;background:#ff0000}</style>
            <body><script>document.body.style.backgroundColor = trainlcd.data.color;</script></body>"#,
            &json!({"color": "#00ff00"}), &Value::Null, &Value::Null).unwrap();
        let pixels = screen.frame().unwrap();
        assert_eq!(pixels.len(), (WIDTH * HEIGHT * MAX_SCALE * MAX_SCALE * 4) as usize);
        assert_eq!(&pixels[0..4], &[0, 255, 0, 255]);
        assert!(screen.frame().unwrap().is_empty());
        screen
            .document
            .eval("document.body.style.backgroundColor = '#0000ff'");
        assert_eq!(&screen.frame().unwrap()[0..4], &[0, 0, 255, 255]);
    }

    /// A printed display shows the mount wherever its screen draws nothing, so an unpainted page must stay transparent.
    #[test]
    fn unpainted_pixels_stay_transparent() {
        let mut screen = Screen::new(r#"<style>body{margin:0;background:transparent}
            i{display:block;width:1px;height:1px;background:#fff}</style><body><i></i></body>"#,
            &json!({}), &Value::Null, &Value::Null).unwrap();
        let pixels = screen.frame().unwrap();
        assert_eq!(&pixels[0..4], &[255, 255, 255, 255]);
        assert_eq!(pixels[(WIDTH * MAX_SCALE * 4 * 10 + 40 * 4 + 3) as usize], 0);
    }

    #[test]
    fn css_pixels_are_painted_at_each_device_scale() {
        let mut screen = Screen::new(r#"<style>body{margin:0;background:#000}
            i{display:block;width:1px;height:1px;background:#fff}</style><body><i></i></body>"#,
            &json!({}), &Value::Null, &Value::Null).unwrap();
        for scale in [MAX_SCALE, 1, 2] {
            screen.set_scale(scale).unwrap();
            let pixels = screen.frame().unwrap();
            assert_eq!(pixels.len(), (WIDTH * HEIGHT * scale * scale * 4) as usize);
            let at = |x: u32, y: u32| pixels[((y * WIDTH * scale + x) * 4) as usize];
            let last = scale - 1;
            assert_eq!((at(0, 0), at(last, last)), (255, 255), "scale {scale}");
            assert_eq!((at(scale, 0), at(0, scale)), (0, 0), "scale {scale}");
            assert!(screen.frame().unwrap().is_empty());
        }
        assert!(screen.set_scale(0).is_err());
        assert!(screen.set_scale(MAX_SCALE + 1).is_err());
    }

    #[test]
    fn flexible_viewports_set_the_css_size_and_cap_the_device_scale() {
        let html = r#"<style>body{margin:0;background:#000}i{display:block;height:1px;background:#fff}</style>
            <body><i></i><script>document.querySelector('i').style.width = trainlcd.width + 'px'</script></body>"#;
        let mut wide = Screen::open(html, &json!({}), &Value::Null, &Value::Null, &Value::Null, &Value::Null, 2048, 256).unwrap();
        assert_eq!(wide.scale, 1);
        let pixels = wide.frame().unwrap();
        assert_eq!(pixels.len(), 2048 * 256 * 4);
        assert_eq!((pixels[0], pixels[2047 * 4], pixels[2048 * 4]), (255, 255, 0));
        assert!(wide.set_scale(2).is_err());
        let mut medium = Screen::open(html, &json!({}), &Value::Null, &Value::Null, &Value::Null, &Value::Null, 1024, 256).unwrap();
        assert_eq!(medium.scale, 2);
        assert_eq!(medium.frame().unwrap().len(), 2048 * 512 * 4);
        assert_eq!(Screen::open(html, &json!({}), &Value::Null, &Value::Null, &Value::Null, &Value::Null, 64, 256).unwrap().scale, MAX_SCALE);
        for (width, height) in [(0, 256), (MAX_SIDE + 1, 256), (2048, 2048)] {
            assert!(Screen::open(html, &json!({}), &Value::Null, &Value::Null, &Value::Null, &Value::Null, width, height).is_err());
        }
    }

    #[test]
    fn external_scripts_are_rejected() {
        for value in [
            "file:///C:/secret.js",
            "https://example.org/track.js",
            "data:text/javascript,1",
        ] {
            assert!(
                NoExternalScripts
                    .fetch(&Url::parse(value).unwrap())
                    .is_err()
            );
        }
    }

    #[test]
    fn embedded_fonts_load_through_font_face() {
        use base64::Engine;
        let font = include_bytes!("../../web/screens/shared/fonts/jrw-logo.ttf");
        let url = format!("data:font/ttf;base64,{}", base64::engine::general_purpose::STANDARD.encode(font));
        let lit = |face: &str| {
            let html = format!(r#"<style>{face} body{{margin:0;background:#000}}
                p{{margin:0;font-family:"L",sans-serif;font-size:100px;color:#fff}}</style><body><p>②</p></body>"#);
            let mut screen = Screen::new(&html, &json!({}), &Value::Null, &Value::Null).unwrap();
            let mut pixels = screen.frame().unwrap();
            for step in 1..10 {
                let next = screen.frame_at(f64::from(step) * 0.1).unwrap();
                if !next.is_empty() {
                    pixels = next;
                }
            }
            pixels.chunks(4).filter(|pixel| pixel[0] > 128).count()
        };
        let fallback = lit("");
        // Blitz only fetches a data URL font with the keyword form of format(); the quoted string is skipped.
        assert_ne!(lit(&format!(r#"@font-face{{font-family:"L";src:url("{url}") format(truetype)}}"#)), fallback);
        assert_eq!(lit(&format!(r#"@font-face{{font-family:"L";src:url("{url}") format("truetype")}}"#)), fallback);
    }
}
