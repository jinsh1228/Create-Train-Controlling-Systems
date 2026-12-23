use anyrender::PaintScene;
use kurbo::Affine;
use peniko::{Blob, ImageAlphaType, ImageBrush, ImageData, ImageFormat};
use resvg::tiny_skia::{Pixmap, Transform};
use std::{cell::RefCell, collections::VecDeque, sync::Arc};

const MAX_CACHE: usize = 32 * 1024 * 1024;

struct Cached {
    source: String,
    image: ImageBrush,
}

thread_local! {
    static CACHE: RefCell<VecDeque<Cached>> = const { RefCell::new(VecDeque::new()) };
}

pub fn render_svg_tree(scene: &mut impl PaintScene, svg: &resvg::usvg::Tree, transform: Affine) {
    let [a, b, c, d, _, _] = transform.as_coeffs();
    let size = svg.size();
    let width = (f64::from(size.width()) * a.hypot(b))
        .ceil()
        .clamp(1.0, 2048.0) as u32;
    let height = (f64::from(size.height()) * c.hypot(d))
        .ceil()
        .clamp(1.0, 2048.0) as u32;
    let source = svg.to_string(&resvg::usvg::WriteOptions::default());
    let image = CACHE.with_borrow_mut(|cache| {
        if let Some(index) = cache.iter().position(|entry| {
            entry.source == source
                && entry.image.image.width == width
                && entry.image.image.height == height
        }) {
            let entry = cache.remove(index).unwrap();
            let image = entry.image.clone();
            cache.push_back(entry);
            return image;
        }
        let mut pixmap = Pixmap::new(width, height).unwrap();
        resvg::render(
            svg,
            Transform::from_scale(width as f32 / size.width(), height as f32 / size.height()),
            &mut pixmap.as_mut(),
        );
        let image = ImageBrush::new(ImageData {
            data: Blob::new(Arc::new(pixmap.take())),
            format: ImageFormat::Rgba8,
            alpha_type: ImageAlphaType::AlphaPremultiplied,
            width,
            height,
        });
        let bytes = width as usize * height as usize * 4 + source.len();
        let mut used: usize = cache
            .iter()
            .map(|entry| entry.image.image.data.len() + entry.source.len())
            .sum();
        while used + bytes > MAX_CACHE && !cache.is_empty() {
            let entry = cache.pop_front().unwrap();
            used -= entry.image.image.data.len() + entry.source.len();
        }
        if bytes <= MAX_CACHE {
            cache.push_back(Cached {
                source,
                image: image.clone(),
            });
        }
        image
    });
    scene.draw_image(
        image.as_ref(),
        transform.pre_scale_non_uniform(
            f64::from(size.width()) / f64::from(width),
            f64::from(size.height()) / f64::from(height),
        ),
    );
}
