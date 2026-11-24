#include <ft2build.h>
#include FT_FREETYPE_H
#include FT_MULTIPLE_MASTERS_H
#include <hb.h>
#include <hb-ft.h>
#include <math.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>

static int open_face(FT_Library library, const char *path, FT_Face *face) {
    return FT_New_Face(library, path, 0, face) == 0;
}

int tx_axis_count(const char *path) {
    FT_Library library;
    if (FT_Init_FreeType(&library)) return -1;
    FT_Face face;
    if (!open_face(library, path, &face)) { FT_Done_FreeType(library); return -1; }
    FT_MM_Var *mm = NULL;
    int count = FT_Get_MM_Var(face, &mm) ? 0 : (int)mm->num_axis;
    if (mm) FT_Done_MM_Var(library, mm);
    FT_Done_Face(face);
    FT_Done_FreeType(library);
    return count;
}

int tx_axes(const char *path, uint32_t *tags, float *minimum, float *defaults, float *maximum, int capacity) {
    FT_Library library;
    if (FT_Init_FreeType(&library)) return -1;
    FT_Face face;
    if (!open_face(library, path, &face)) { FT_Done_FreeType(library); return -1; }
    FT_MM_Var *mm = NULL;
    if (FT_Get_MM_Var(face, &mm)) { FT_Done_Face(face); FT_Done_FreeType(library); return 0; }
    int count = (int)mm->num_axis;
    if (count > capacity) count = capacity;
    for (int i = 0; i < count; i++) {
        tags[i] = mm->axis[i].tag;
        minimum[i] = mm->axis[i].minimum / 65536.0f;
        defaults[i] = mm->axis[i].def / 65536.0f;
        maximum[i] = mm->axis[i].maximum / 65536.0f;
    }
    FT_Done_MM_Var(library, mm);
    FT_Done_Face(face);
    FT_Done_FreeType(library);
    return count;
}

typedef struct { hb_glyph_info_t *info; hb_glyph_position_t *pos; unsigned count; } Shaped;

static int shape(FT_Library library, FT_Face face, const char *text, int length, float size, const char *direction,
                 const char *script, const uint32_t *tags, const float *values, int axis_count,
                 Shaped *out, hb_font_t **font_out, hb_buffer_t **buffer_out) {
    if (FT_Set_Char_Size(face, 0, (FT_F26Dot6)llround(size * 64.0), 72, 72)) return 0;
    if (axis_count) {
        FT_MM_Var *mm = NULL;
        if (FT_Get_MM_Var(face, &mm)) return 0;
        FT_Fixed *coordinates = calloc(mm->num_axis, sizeof(*coordinates));
        if (!coordinates) { FT_Done_MM_Var(library, mm); return 0; }
        for (FT_UInt axis = 0; axis < mm->num_axis; axis++) {
            coordinates[axis] = mm->axis[axis].def;
            for (int i = 0; i < axis_count; i++) if (tags[i] == mm->axis[axis].tag) coordinates[axis] = (FT_Fixed)llround(values[i] * 65536.0);
        }
        FT_Error variation_error = FT_Set_Var_Design_Coordinates(face, mm->num_axis, coordinates);
        free(coordinates);
        FT_Done_MM_Var(library, mm);
        if (variation_error) return 0;
    }
    hb_font_t *font = hb_ft_font_create_referenced(face);
    if (!font) return 0;
    if (axis_count) {
        hb_variation_t *variations = calloc((size_t)axis_count, sizeof(*variations));
        if (!variations) { hb_font_destroy(font); return 0; }
        for (int i = 0; i < axis_count; i++) { variations[i].tag = tags[i]; variations[i].value = values[i]; }
        hb_font_set_variations(font, variations, (unsigned)axis_count);
        free(variations);
    }
    hb_buffer_t *buffer = hb_buffer_create();
    hb_buffer_set_cluster_level(buffer, HB_BUFFER_CLUSTER_LEVEL_MONOTONE_GRAPHEMES);
    hb_buffer_add_utf8(buffer, text, length, 0, length);
    hb_buffer_set_direction(buffer, !strcmp(direction, "rtl") ? HB_DIRECTION_RTL : HB_DIRECTION_LTR);
    if (script && *script) hb_buffer_set_script(buffer, hb_script_from_string(script, -1));
    hb_buffer_guess_segment_properties(buffer);
    hb_shape(font, buffer, NULL, 0);
    out->info = hb_buffer_get_glyph_infos(buffer, &out->count);
    out->pos = hb_buffer_get_glyph_positions(buffer, &out->count);
    *font_out = font;
    *buffer_out = buffer;
    return 1;
}

int tx_render(const char *path, const char *text, int length, float size, const char *direction,
              const char *script, const uint32_t *tags, const float *values, int axis_count,
              uint8_t *pixels, int capacity, int *width, int *height, float *advance,
              float *baseline, int *left, int *top, int *missing_count,
              uint32_t *missing_codepoints, int missing_capacity) {
    FT_Library library;
    if (FT_Init_FreeType(&library)) return -1;
    FT_Face face;
    if (!open_face(library, path, &face)) { FT_Done_FreeType(library); return -1; }
    Shaped shaped = {0}; hb_font_t *font = NULL; hb_buffer_t *buffer = NULL;
    if (!shape(library, face, text, length, size, direction, script, tags, values, axis_count, &shaped, &font, &buffer)) {
        FT_Done_Face(face); FT_Done_FreeType(library); return -2;
    }
    double pen_x = 0, pen_y = 0;
    int min_x = 0, max_x = 0, min_y = 0, max_y = 0, has_bounds = 0, missing = 0;
    for (unsigned i = 0; i < shaped.count; i++) {
        uint32_t gid = shaped.info[i].codepoint;
        if (gid == 0) {
            if (missing < missing_capacity) {
                unsigned byte = shaped.info[i].cluster;
                const unsigned char *s = (const unsigned char *)text + byte;
                uint32_t cp = *s;
                if ((*s & 0xe0) == 0xc0) cp = ((*s & 0x1f) << 6) | (s[1] & 0x3f);
                else if ((*s & 0xf0) == 0xe0) cp = ((*s & 0x0f) << 12) | ((s[1] & 0x3f) << 6) | (s[2] & 0x3f);
                else if ((*s & 0xf8) == 0xf0) cp = ((*s & 7) << 18) | ((s[1] & 0x3f) << 12) | ((s[2] & 0x3f) << 6) | (s[3] & 0x3f);
                missing_codepoints[missing] = cp;
            }
            missing++;
        }
        if (!FT_Load_Glyph(face, gid, FT_LOAD_DEFAULT) && !FT_Render_Glyph(face->glyph, FT_RENDER_MODE_NORMAL)) {
            FT_Bitmap *bm = &face->glyph->bitmap;
            int gx = (int)floor((pen_x + shaped.pos[i].x_offset) / 64.0) + face->glyph->bitmap_left;
            int gy = (int)floor(-(pen_y + shaped.pos[i].y_offset) / 64.0) - face->glyph->bitmap_top;
            if (bm->width && bm->rows) {
                if (!has_bounds) { min_x = gx; max_x = gx + (int)bm->width; min_y = gy; max_y = gy + (int)bm->rows; has_bounds = 1; }
                else { if (gx < min_x) min_x = gx; if (gx + (int)bm->width > max_x) max_x = gx + (int)bm->width; if (gy < min_y) min_y = gy; if (gy + (int)bm->rows > max_y) max_y = gy + (int)bm->rows; }
            }
        }
        pen_x += shaped.pos[i].x_advance;
        pen_y += shaped.pos[i].y_advance;
    }
    *advance = (float)(pen_x / 64.0);
    *left = has_bounds ? min_x : 0; *top = has_bounds ? min_y : 0;
    int content_w = has_bounds ? max_x - min_x : 0, content_h = has_bounds ? max_y - min_y : 0;
    *width = content_w + 4; *height = content_h + 4; *missing_count = missing;
    *baseline = 2.0f - (float)*top;
    if (pixels) {
        size_t needed = (size_t)*width * (size_t)*height;
        if (needed > (size_t)capacity) { hb_buffer_destroy(buffer); hb_font_destroy(font); FT_Done_Face(face); FT_Done_FreeType(library); return -3; }
        memset(pixels, 0, needed);
        pen_x = pen_y = 0;
        for (unsigned i = 0; i < shaped.count; i++) {
            if (!FT_Load_Glyph(face, shaped.info[i].codepoint, FT_LOAD_DEFAULT) && !FT_Render_Glyph(face->glyph, FT_RENDER_MODE_NORMAL)) {
                FT_Bitmap *bm = &face->glyph->bitmap;
                int gx = (int)floor((pen_x + shaped.pos[i].x_offset) / 64.0) + face->glyph->bitmap_left - min_x + 2;
                int gy = (int)floor(-(pen_y + shaped.pos[i].y_offset) / 64.0) - face->glyph->bitmap_top - min_y + 2;
                for (unsigned y = 0; y < bm->rows; y++) {
                    const unsigned char *row = bm->buffer + (bm->pitch >= 0 ? y * bm->pitch : (bm->rows - 1 - y) * -bm->pitch);
                    for (unsigned x = 0; x < bm->width; x++) {
                        unsigned char a = bm->pixel_mode == FT_PIXEL_MODE_MONO ? ((row[x >> 3] & (0x80 >> (x & 7))) ? 255 : 0) : row[x];
                        size_t at = (size_t)(gy + (int)y) * *width + gx + x;
                        if (a > pixels[at]) pixels[at] = a;
                    }
                }
            }
            pen_x += shaped.pos[i].x_advance; pen_y += shaped.pos[i].y_advance;
        }
    }
    hb_buffer_destroy(buffer); hb_font_destroy(font); FT_Done_Face(face); FT_Done_FreeType(library);
    return 0;
}
