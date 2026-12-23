use super::*;
use base64::{Engine, engine::general_purpose::STANDARD};

fn source(mime: &str, bytes: &[u8]) -> String {
    format!("data:image/{mime};base64,{}", STANDARD.encode(bytes))
}

fn page(body: &str) -> Screen {
    Screen::new(
        &format!("<style>body{{margin:0;background:white}}img{{display:block}}</style>{body}"),
        &serde_json::json!({}),
        &Value::Null,
        &Value::Null,
    )
    .unwrap()
}

// Takes CSS coordinates and reads the top-left device pixel of that CSS pixel.
fn pixel(pixels: &[u8], x: usize, y: usize) -> &[u8] {
    let scale = MAX_SCALE as usize;
    let index = (y * scale * (WIDTH as usize * scale) + x * scale) * 4;
    &pixels[index..index + 4]
}

fn blue(pixels: &[u8], mime: &str) {
    let value = pixel(pixels, 5, 5);
    assert!(
        value[0] < 3 && value[1] < 3 && value[2] > 252 && value[3] == 255,
        "{mime}: {value:?}"
    );
}

#[test]
fn static_formats_intrinsic_size_and_scaled_dimensions() {
    for (mime, bytes) in [
        (
            "png",
            include_bytes!("../tests/images/colors.png").as_slice(),
        ),
        (
            "webp",
            include_bytes!("../tests/images/colors.webp").as_slice(),
        ),
        (
            "jpeg",
            include_bytes!("../tests/images/colors.jpg").as_slice(),
        ),
        (
            "bmp",
            include_bytes!("../tests/images/colors.bmp").as_slice(),
        ),
        (
            "x-icon",
            include_bytes!("../tests/images/colors.ico").as_slice(),
        ),
        (
            "svg+xml",
            include_bytes!("../tests/images/colors.svg").as_slice(),
        ),
    ] {
        let url = source(mime, bytes);
        let mut screen = page(&format!("<img src='{url}' width='64' height='32'>"));
        let rgba = screen.frame_at(0.0).unwrap();
        assert!(pixel(&rgba, 4, 4)[0] > 250, "{mime}");
        assert!(
            pixel(&rgba, 48, 20)[1] > 250 && pixel(&rgba, 48, 20)[0] < 5,
            "{mime}"
        );
        assert_eq!(pixel(&rgba, 64, 32), [255, 255, 255, 255], "{mime}");
        assert!(screen.frame_at(0.0).unwrap().is_empty());
        let mut intrinsic = page(&format!("<img src='{url}'>"));
        let rgba = intrinsic.frame_at(0.0).unwrap();
        assert_eq!(pixel(&rgba, 40, 10), [255, 255, 255, 255]);
    }
}

#[test]
fn animated_gif_webp_and_apng_advance_and_stop_on_the_last_frame() {
    for (mime, bytes) in [
        (
            "gif",
            include_bytes!("../tests/images/animated.gif").as_slice(),
        ),
        (
            "webp",
            include_bytes!("../tests/images/animated.webp").as_slice(),
        ),
        (
            "png",
            include_bytes!("../tests/images/animated.png").as_slice(),
        ),
    ] {
        let url = source(mime, bytes);
        let mut screen = page(&format!("<img src='{url}' style='width:32px;height:32px'>"));
        assert_eq!(
            pixel(&screen.frame_at(0.0).unwrap(), 5, 5),
            [255, 0, 0, 255],
            "{mime}"
        );
        blue(&screen.frame_at(0.15).unwrap(), mime);
        assert_eq!(
            pixel(&screen.frame_at(0.31).unwrap(), 5, 5),
            [255, 0, 0, 255],
            "{mime}"
        );
        blue(&screen.frame_at(2.0).unwrap(), mime);
        assert!(screen.frame_at(3.0).unwrap().is_empty(), "{mime}");
    }
}

#[test]
fn background_sizing_transparency_and_object_fit() {
    let url = source("png", include_bytes!("../tests/images/colors.png"));
    let mut contain = page(&format!(
        "<img src='{url}' style='width:64px;height:64px;object-fit:contain'>"
    ));
    let rgba = contain.frame_at(0.0).unwrap();
    assert_eq!(pixel(&rgba, 10, 4), [255, 255, 255, 255]);
    assert_eq!(pixel(&rgba, 48, 30), [0, 255, 0, 255]);
    let mut background = page(&format!(
        "<div style='width:64px;height:32px;background-image:url({url});background-size:64px 32px;background-repeat:no-repeat'></div>"
    ));
    let rgba = background.frame_at(0.0).unwrap();
    assert_eq!(pixel(&rgba, 48, 20), [0, 255, 0, 255]);
    let url = source("png", include_bytes!("../tests/images/alpha.png"));
    let rgba = page(&format!("<img src='{url}'>")).frame_at(0.0).unwrap();
    assert_eq!(pixel(&rgba, 4, 4), [255, 127, 127, 255]);
}

#[test]
fn inline_svg_and_javascript_mutation() {
    let mut screen = page(
        "<svg xmlns='http://www.w3.org/2000/svg' width='32' height='32'><rect id='shape' width='32' height='32' fill='red'/></svg>",
    );
    assert_eq!(
        pixel(&screen.frame_at(0.0).unwrap(), 5, 5),
        [255, 0, 0, 255]
    );
    screen
        .document
        .eval("document.getElementById('shape').setAttribute('fill', 'blue')");
    assert_eq!(
        pixel(&screen.frame_at(0.1).unwrap(), 5, 5),
        [0, 0, 255, 255]
    );
}

#[test]
fn css_animation_moves_and_fades_an_image() {
    let url = source("png", include_bytes!("../tests/images/colors.png"));
    let mut screen = page(&format!(
        "<style>@keyframes slide{{from{{transform:translateX(0);opacity:1}}to{{transform:translateX(100px);opacity:0.5}}}}img{{animation:slide 1s linear infinite}}</style><img src='{url}'>"
    ));
    let first = screen.frame_at(0.0).unwrap();
    let next = screen.frame_at(0.5).unwrap();
    assert!(!next.is_empty());
    assert_ne!(first, next);
    assert_eq!(pixel(&next, 0, 0), [255, 255, 255, 255]);
}

#[test]
fn rejects_external_images_and_invalid_data() {
    for source in [
        "file:///C:/secret.png",
        "https://example.org/a.png",
        "data:image/png;base64,AAAA",
    ] {
        assert!(
            page(&format!("<img src='{source}'>"))
                .frame_at(0.0)
                .is_err()
        );
    }
    let oversized = source("png", include_bytes!("../tests/images/oversized.png"));
    let mislabeled = source("svg+xml", include_bytes!("../tests/images/oversized.png"));
    assert!(
        page(&format!("<img src='{mislabeled}'>"))
            .frame_at(0.0)
            .is_err()
    );
    assert!(
        page(&format!("<img src='{oversized}'>"))
            .frame_at(0.0)
            .is_err()
    );
}

#[test]
fn photo_orientation_is_applied_before_layout() {
    let url = source("jpeg", include_bytes!("../tests/images/rotated.jpg"));
    let rgba = page(&format!("<img src='{url}'>")).frame_at(0.0).unwrap();
    assert!(pixel(&rgba, 5, 24)[1] > 250 && pixel(&rgba, 5, 24)[0] < 5);
    assert_eq!(pixel(&rgba, 20, 5), [255, 255, 255, 255]);
}

#[test]
fn gif_repeat_metadata_counts_repeats_and_missing_metadata_plays_once() {
    let url = source("gif", include_bytes!("../tests/images/once.gif"));
    let mut once = page(&format!("<img src='{url}'>"));
    once.frame_at(0.0).unwrap();
    blue(&once.frame_at(0.31).unwrap(), "GIF without loop extension");
    assert!(once.frame_at(0.61).unwrap().is_empty());
    let url = source("gif", include_bytes!("../tests/images/animated.gif"));
    let mut repeated = page(&format!("<img src='{url}'>"));
    repeated.frame_at(0.0).unwrap();
    blue(&repeated.frame_at(0.5).unwrap(), "GIF second play");
    assert_eq!(
        pixel(&repeated.frame_at(0.61).unwrap(), 5, 5),
        [255, 0, 0, 255]
    );
    blue(&repeated.frame_at(0.91).unwrap(), "GIF final frame");
}

#[test]
fn svg_masks_filters_patterns_and_external_file_isolation() {
    let svg = r##"<svg xmlns="http://www.w3.org/2000/svg" width="64" height="32">
      <defs><mask id="m"><rect width="16" height="32" fill="white"/></mask>
      <pattern id="p" width="8" height="8" patternUnits="userSpaceOnUse"><rect width="4" height="8" fill="lime"/></pattern>
      <filter id="f" x="0" y="0" width="100%" height="100%"><feFlood flood-color="blue"/></filter></defs>
      <rect width="32" height="32" fill="red" mask="url(#m)"/>
      <rect x="32" width="16" height="32" fill="url(#p)"/>
      <rect x="48" width="16" height="32" filter="url(#f)"/>
    </svg>"##;
    for body in [
        svg.to_string(),
        format!(
            "<img src='{}'>",
            source("svg+xml;charset=utf-8", svg.as_bytes())
        ),
    ] {
        let rgba = page(&body).frame_at(0.0).unwrap();
        assert_eq!(pixel(&rgba, 4, 4), [255, 0, 0, 255]);
        assert_eq!(pixel(&rgba, 20, 4), [255, 255, 255, 255]);
        assert_eq!(pixel(&rgba, 34, 4), [0, 255, 0, 255]);
        assert_eq!(pixel(&rgba, 54, 4), [0, 0, 255, 255]);
    }
    let file = std::path::Path::new(env!("CARGO_MANIFEST_DIR")).join("tests/images/colors.png");
    let rgba = page(&format!("<svg xmlns='http://www.w3.org/2000/svg' width='32' height='16'><image href='{}' width='32' height='16'/></svg>", file.display())).frame_at(0.0).unwrap();
    assert_eq!(pixel(&rgba, 4, 4), [255, 255, 255, 255]);
}

#[test]
fn responsive_size_cover_position_and_animated_background() {
    for (mime, bytes) in [
        (
            "png",
            include_bytes!("../tests/images/colors.png").as_slice(),
        ),
        (
            "svg+xml",
            include_bytes!("../tests/images/colors.svg").as_slice(),
        ),
    ] {
        let url = source(mime, bytes);
        let rgba = page(&format!("<div style='width:128px'><img src='{url}' style='width:50%;height:auto;max-width:48px'></div>"))
            .frame_at(0.0).unwrap();
        assert_eq!(pixel(&rgba, 36, 12), [0, 255, 0, 255], "{mime}");
        assert_eq!(pixel(&rgba, 50, 12), [255, 255, 255, 255], "{mime}");
        let rgba = page(&format!("<img src='{url}' style='width:32px;height:32px;object-fit:cover;object-position:right'>"))
            .frame_at(0.0).unwrap();
        assert_eq!(pixel(&rgba, 8, 8), [0, 255, 0, 255], "{mime}");
    }
    let url = source("gif", include_bytes!("../tests/images/animated.gif"));
    let mut screen = page(&format!(
        "<div style='width:32px;height:32px;background:url({url}) center/cover'></div>"
    ));
    assert_eq!(
        pixel(&screen.frame_at(0.0).unwrap(), 5, 5),
        [255, 0, 0, 255]
    );
    blue(&screen.frame_at(0.15).unwrap(), "background GIF");
}

#[test]
fn changing_image_source_updates_and_preserves_shared_decode() {
    let red = source("png", include_bytes!("../tests/images/colors.png"));
    let blue = source("webp", include_bytes!("../tests/images/colors.webp"));
    let mut screen = page(&format!("<img id='target' src='{red}'><img src='{red}'>"));
    screen.frame_at(0.0).unwrap();
    screen.document.eval(&format!("document.getElementById('target').setAttribute('src', '{blue}'); document.getElementById('target').style.width = '64px';"));
    let rgba = screen.frame_at(0.1).unwrap();
    assert_eq!(pixel(&rgba, 48, 12), [0, 255, 0, 255]);
    assert_eq!(screen.images.decoded_bytes_for_test(), 32 * 16 * 4 * 2);
}

#[test]
fn synthetic_italic_leans_right() {
    // Noto Sans JP has no italic face, so font-style:italic is synthesized by shearing the upright glyph.
    let font = STANDARD.encode(include_bytes!("../../web/screens/shared/fonts/noto-sans-jp-bold.ttf"));
    let mut screen = page(&format!(
        "<style>@font-face{{font-family:J;font-weight:700;src:url(data:font/ttf;base64,{font}) format(truetype)}}</style>\
         <div style='font-family:J;font-weight:700;font-style:italic;font-size:200px;line-height:1;padding-left:200px'>I</div>"
    ));
    let rgba = screen.frame_at(0.0).unwrap();
    // Mean x of the dark (ink) pixels in a band of rows, in CSS px.
    let centre = |rows: std::ops::Range<usize>| {
        let (mut sum, mut count) = (0, 0);
        for y in rows {
            for x in 0..WIDTH as usize {
                if pixel(&rgba, x, y)[0] < 128 {
                    sum += x;
                    count += 1;
                }
            }
        }
        sum as f64 / count.max(1) as f64
    };
    let (top, bottom) = (centre(40..90), centre(130..180));
    assert!(top > bottom + 5.0, "top {top}, bottom {bottom}");
}
