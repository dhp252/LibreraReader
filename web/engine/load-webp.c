#include "mupdf/fitz.h"
#include "image-imp.h"
#include "pixmap-imp.h"
/* Stands in for the phone app's load-webp.c, which needs libwebp: WebP pictures are left out in the browser. */
fz_pixmap *fz_load_webp(fz_context *ctx, const unsigned char *p, size_t total){ fz_throw(ctx, FZ_ERROR_UNSUPPORTED, "webp stub"); return NULL; }
void fz_load_webp_info(fz_context *ctx, const unsigned char *p, size_t total, int *wp, int *hp, int *xresp, int *yresp, fz_colorspace **cspacep){ fz_throw(ctx, FZ_ERROR_UNSUPPORTED, "webp stub"); }
