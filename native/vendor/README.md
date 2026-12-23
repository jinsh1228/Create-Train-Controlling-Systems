# Native dependency patches

The directories here contain upstream source and license files. They are built through `native/Cargo.toml`; the user's Cargo registry is never edited.

| Directory | Upstream archive | Local changes |
| --- | --- | --- |
| `usvg` | [ps-usvg 0.48.1](https://crates.io/api/v1/crates/ps-usvg/0.48.1/download) | Use available compatible fontdb 0.23 and imagesize 0.14; disable SVGZ by default; deny file resolution for SVG images; bound embedded bitmap dimensions and decoded bytes. |
| `resvg` | [resvg 0.48.0](https://crates.io/api/v1/crates/resvg/0.48.0/download) | Point the `usvg` dependency at ps-usvg so Blitz and resvg use the same SVG tree type. Rendering code is unchanged. |
| `blitz-paint` | [ps-blitz-paint 0.4.12](https://crates.io/api/v1/crates/ps-blitz-paint/0.4.12/download) | In `ElementCx::draw_svg`, honor computed `object-fit` instead of always using `contain`. In `text.rs`, negate the synthetic italic shear so fake italics lean right, not left. |

Only `src/`, `Cargo.toml`, README and license files are copied from the archives. Upstream examples and tests are not part of the build. These dependencies are MIT/Apache-2.0; the MPL dependencies remain unchanged.

`../svg-painter/` is original TrainLCD code under the project's MIT license. It replaces the `ps-anyrender-svg` painter entry point with resvg rasterization because the upstream painter omits SVG masks, filters and patterns. It caches rasterized SVGs by serialized tree and paint size, within a fixed memory budget. The package name/version preserve Blitz's dependency interface; it is not the upstream implementation.

When upgrading these dependencies, compare the listed patches against the new upstream source, run the native image pixel tests, and regenerate notices with `python tools/generate_notices.py`.
