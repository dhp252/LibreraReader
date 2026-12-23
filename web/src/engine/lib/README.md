# The page engine

MuPDF 1.28.5 with the phone app's own changes (`Builder/jni/~mupdf-1.28.5`), built as WebAssembly,
so a page, its words and its contents list are the same as on the phone. Licence: AGPL-3.0 (`web/LICENSE`).

- `mupdf-wasm.wasm`, `mupdf-wasm.js`: the engine. `mupdf.js`: MuPDF's own JavaScript library.
- One addition in `mupdf.js`: `StructuredText.letters()`. Keep it when the engine is built again.
- WebP pictures are not drawn, unlike on the phone.
- Words are cut at line ends by MuPDF's own rules for 16 languages (English, French, German, …), not by the phone's
  tables. `hyphens.patch` takes the language from `lang`, `xml:lang` or else the book's own `dc:language`,
  leaves words of 6 letters or fewer whole and keeps at least 3 letters after a cut.

## Build it again

1. Check out tag 1.28.5 of https://github.com/ArtifexSoftware/mupdf with its submodules.
2. Apply `web/engine/fork.patch`, then `web/engine/hyphens.patch`, and `web/engine/openjpeg.patch` in `thirdparty/openjpeg`.
3. Copy `web/engine/load-webp.c` to `source/fitz/`.
4. Install emsdk 4.0.8 and run `DEFINES="-DTOFU -DTOFU_CJK_EXT -DFZ_ENABLE_HYPHEN_ALL=0" bash tools/build.sh` in
   `platform/wasm`. The files are in `platform/wasm/dist`; copy only the two `mupdf-wasm` files.
