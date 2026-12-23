use blitz_dom::{
    BaseDocument,
    net::{Resource, ResourceLoadResponse},
    node::{ImageData, RasterImageData, SpecialElementData},
    util::ImageType,
};
use blitz_traits::net::{NetHandler, NetProvider, Request};
use data_url::DataUrl;
use image::{
    AnimationDecoder, ImageDecoder, ImageFormat, ImageReader, Limits, metadata::LoopCount,
};
use std::{
    collections::HashMap,
    io::Cursor,
    sync::{Arc, Mutex},
};

const MAX_BYTES: usize = 4 * 1024 * 1024;
const MAX_FONT_BYTES: usize = 4 * 1024 * 1024;
const MAX_DECODED: usize = 32 * 1024 * 1024;
const MAX_SIDE: u32 = 2048;

type Pending = (String, Box<dyn NetHandler>);

#[derive(Default)]
pub struct ImageRequests(Mutex<Vec<Pending>>);

impl NetProvider for ImageRequests {
    fn fetch(&self, _: usize, request: Request, handler: Box<dyn NetHandler>) {
        self.0
            .lock()
            .unwrap()
            .push((request.url.to_string(), handler));
    }
}

struct Frame {
    image: RasterImageData,
    end_ms: f64,
}

struct Animation {
    frames: Vec<Frame>,
    loops: LoopCount,
    started_ms: f64,
}

impl Animation {
    fn index(&self, now_ms: f64) -> usize {
        let duration = self.frames.last().unwrap().end_ms;
        let elapsed = (now_ms - self.started_ms).max(0.0);
        if let LoopCount::Finite(count) = self.loops {
            if elapsed >= duration * f64::from(count.get()) {
                return self.frames.len() - 1;
            }
        }
        let time = elapsed % duration;
        self.frames
            .iter()
            .position(|frame| frame.end_ms > time)
            .unwrap_or(self.frames.len() - 1)
    }

    fn frame(&self, now_ms: f64) -> &RasterImageData {
        &self.frames[self.index(now_ms)].image
    }
}

/// TrueType and OpenType data URLs, as `font/ttf` or the older `application/` names.
fn is_font(kind: &str, subtype: &str) -> bool {
    match kind {
        "font" => matches!(subtype, "ttf" | "otf" | "sfnt"),
        "application" => matches!(subtype, "font-sfnt" | "x-font-ttf" | "x-font-otf" | "vnd.ms-opentype"),
        _ => false,
    }
}

pub struct Images {
    pub requests: Arc<ImageRequests>,
    animations: HashMap<String, Animation>,
    decoded_bytes: usize,
    last_frame_ms: f64,
}

impl Images {
    pub fn new(requests: Arc<ImageRequests>) -> Self {
        Self {
            requests,
            animations: HashMap::new(),
            decoded_bytes: 0,
            last_frame_ms: 0.0,
        }
    }

    pub fn load(&mut self, document: &mut BaseDocument, now_ms: f64) -> Result<bool, String> {
        let pending = std::mem::take(&mut *self.requests.0.lock().unwrap());
        let loaded = !pending.is_empty();
        for (url, handler) in pending {
            let data = DataUrl::process(&url).map_err(
                |_| "Images must be bundled data URLs; external and file URLs are disabled",
            )?;
            let mime = data.mime_type();
            if is_font(&mime.type_, &mime.subtype) {
                // @font-face sources: Blitz parses and registers the bytes under the CSS family name.
                let (bytes, _) = data.decode_to_vec().map_err(|error| error.to_string())?;
                if bytes.len() > MAX_FONT_BYTES {
                    return Err("Embedded font exceeds 4 MiB".into());
                }
                handler.bytes(url, bytes.into());
                continue;
            }
            if mime.type_ != "image" {
                return Err("Only embedded image and font resources are allowed".into());
            }
            let (bytes, _) = data.decode_to_vec().map_err(|error| error.to_string())?;
            if bytes.len() > MAX_BYTES {
                return Err("Compressed image exceeds 4 MiB".into());
            }
            if mime.subtype == "svg+xml" {
                let xml = std::str::from_utf8(&bytes).map_err(|_| "SVG must contain UTF-8 XML")?;
                if !xml
                    .trim_start_matches(|c: char| c.is_whitespace() || c == '\u{feff}')
                    .starts_with('<')
                {
                    return Err("SVG must contain XML, not a bitmap or SVGZ".into());
                }
                handler.bytes(url, bytes.into());
                continue;
            }
            let format = image::guess_format(&bytes).map_err(|error| error.to_string())?;
            let mut limits = Limits::default();
            limits.max_image_width = Some(MAX_SIDE);
            limits.max_image_height = Some(MAX_SIDE);
            limits.max_alloc = Some(MAX_DECODED as u64);
            let frames = match format {
                ImageFormat::Gif => {
                    let mut decoder = image::codecs::gif::GifDecoder::new(Cursor::new(&bytes))
                        .map_err(|e| e.to_string())?;
                    decoder
                        .set_limits(limits.clone())
                        .map_err(|e| e.to_string())?;
                    let mut animation = self.animation(decoder, now_ms)?;
                    let metadata = gif::DecodeOptions::new()
                        .read_info(Cursor::new(&bytes))
                        .map_err(|e| e.to_string())?;
                    animation.loops = match metadata.repeat() {
                        gif::Repeat::Infinite => LoopCount::Infinite,
                        gif::Repeat::Finite(repeats) => LoopCount::Finite(
                            std::num::NonZeroU32::new(u32::from(repeats) + 1).unwrap(),
                        ),
                    };
                    Some(animation)
                }
                ImageFormat::WebP => {
                    let mut decoder = image::codecs::webp::WebPDecoder::new(Cursor::new(&bytes))
                        .map_err(|e| e.to_string())?;
                    decoder
                        .set_limits(limits.clone())
                        .map_err(|e| e.to_string())?;
                    if decoder.has_animation() {
                        Some(self.animation(decoder, now_ms)?)
                    } else {
                        None
                    }
                }
                ImageFormat::Png => {
                    let mut decoder = image::codecs::png::PngDecoder::new(Cursor::new(&bytes))
                        .map_err(|e| e.to_string())?;
                    decoder
                        .set_limits(limits.clone())
                        .map_err(|e| e.to_string())?;
                    if decoder.is_apng().map_err(|e| e.to_string())? {
                        Some(self.animation(decoder.apng().map_err(|e| e.to_string())?, now_ms)?)
                    } else {
                        None
                    }
                }
                _ => None,
            };
            let raster = if let Some(animation) = frames {
                let first = animation.frames[0].image.clone();
                self.animations.insert(url.clone(), animation);
                first
            } else {
                let mut reader = ImageReader::with_format(Cursor::new(&bytes), format);
                reader.limits(limits);
                let mut decoder = reader.into_decoder().map_err(|e| e.to_string())?;
                let orientation = decoder.orientation().map_err(|e| e.to_string())?;
                let mut decoded =
                    image::DynamicImage::from_decoder(decoder).map_err(|e| e.to_string())?;
                decoded.apply_orientation(orientation);
                self.reserve(decoded.width(), decoded.height())?;
                RasterImageData::new(
                    decoded.width(),
                    decoded.height(),
                    Arc::new(decoded.into_rgba8().into_raw()),
                )
            };
            document.load_resource(ResourceLoadResponse {
                request_id: usize::MAX,
                node_id: None,
                resolved_url: Some(url),
                result: Ok(Resource::Image(
                    ImageType::Image,
                    raster.width,
                    raster.height,
                    Arc::new(raster.data.data().to_vec()),
                )),
            });
        }
        Ok(loaded)
    }

    fn reserve(&mut self, width: u32, height: u32) -> Result<(), String> {
        let bytes = width as usize * height as usize * 4;
        if width > MAX_SIDE || height > MAX_SIDE || bytes > MAX_DECODED - self.decoded_bytes {
            return Err("Images exceed 2048px per side or the 32 MiB decoded image budget".into());
        }
        self.decoded_bytes += bytes;
        Ok(())
    }

    fn animation<'a>(
        &mut self,
        decoder: impl AnimationDecoder<'a>,
        started_ms: f64,
    ) -> Result<Animation, String> {
        let loops = decoder.loop_count();
        let mut frames = Vec::new();
        let mut end_ms = 0.0;
        for frame in decoder.into_frames() {
            let frame = frame.map_err(|e| e.to_string())?;
            if frames.len() >= 512 {
                return Err("Animated image exceeds 512 frames".into());
            }
            let (numerator, denominator) = frame.delay().numer_denom_ms();
            end_ms += (f64::from(numerator) / f64::from(denominator)).max(10.0);
            let buffer = frame.into_buffer();
            self.reserve(buffer.width(), buffer.height())?;
            frames.push(Frame {
                image: RasterImageData::new(
                    buffer.width(),
                    buffer.height(),
                    Arc::new(buffer.into_raw()),
                ),
                end_ms,
            });
        }
        if frames.is_empty() {
            return Err("Animated image has no frames".into());
        }
        Ok(Animation {
            frames,
            loops,
            started_ms,
        })
    }

    pub fn active(&self, now_ms: f64) -> bool {
        self.animations
            .values()
            .any(|animation| animation.index(now_ms) != animation.index(self.last_frame_ms))
    }

    #[cfg(test)]
    pub fn decoded_bytes_for_test(&self) -> usize {
        self.decoded_bytes
    }

    pub fn update(&mut self, document: &mut BaseDocument, now_ms: f64) {
        self.last_frame_ms = now_ms;
        if self.animations.is_empty() {
            return;
        }
        let ids: Vec<_> = document.tree().iter().map(|(id, _)| id).collect();
        for id in ids {
            let Some(element) = document
                .get_node_mut(id)
                .and_then(|node| node.element_data_mut())
            else {
                continue;
            };
            if let Some(animation) = element
                .attrs
                .iter()
                .find(|attr| attr.name.local.as_ref() == "src")
                .and_then(|attr| self.animations.get(attr.value.as_ref()))
            {
                element.special_data = SpecialElementData::Image(Box::new(ImageData::Raster(
                    animation.frame(now_ms).clone(),
                )));
            }
            for layer in element
                .background_images
                .iter_mut()
                .chain(element.mask_images.iter_mut())
                .flatten()
            {
                if let Some(animation) = self.animations.get(layer.url.as_str()) {
                    layer.image = ImageData::Raster(animation.frame(now_ms).clone());
                }
            }
        }
    }
}
