package myau.argentum.render.blockentity;

import myau.argentum.ext.TextRendererExtension;
import myau.argentum.render.gui.TextBatcher;
import myau.argentum.render.gui.font.FontSet;
import myau.argentum.render.gui.font.Glyph;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.GuiUtilRenderComponents;
import net.minecraft.util.IChatComponent;
import net.minecraft.util.ResourceLocation;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import it.unimi.dsi.fastutil.floats.FloatArrayList;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.bytes.ByteArrayList;
import myau.chat.ChatFormatting;

/** CPU layout for sign glyph quads; it does not retain atlas pins or a mesh. */
public final class SignText {
    private static final String FORMATTING = "0123456789abcdefklmnor";
    private final String[] formattedLines;
    private final ResourceLocation font;
    private final BakedTextureRegion region;
    private final boolean unicode;
    private final boolean bidi, blending;
    private final int generation;
    private final List<SlotSheet.Entry> pages;
    private final float[] vertices;
    private final int[] colors;
    private final byte[] textures;

    private SignText(String[] lines, ResourceLocation font, BakedTextureRegion region, boolean unicode,
                     int generation, boolean bidi, boolean blending, List<SlotSheet.Entry> pages, float[] vertices, int[] colors, byte[] textures) {
        this.formattedLines = lines;
        this.font = font;
        this.region = region;
        this.unicode = unicode;
        this.bidi = bidi;
        this.blending = blending;
        this.generation = generation;
        this.pages = List.copyOf(pages);
        this.vertices = vertices;
        this.colors = colors;
        this.textures = textures;
    }

    public static SignText of(IChatComponent[] lines, FontRenderer renderer, BakedTextureRegion region, SlotSheet pages) {
        Objects.requireNonNull(lines, "lines");
        Objects.requireNonNull(renderer, "renderer");
        if (lines.length != 4) throw new IllegalArgumentException("Signs require four text lines");
        String[] snapshot = new String[lines.length];
        for (int i = 0; i < lines.length; i++) snapshot[i] = lines[i] == null ? "" : lines[i].getFormattedText();
        TextBatcher batcher = ((TextRendererExtension) renderer).argentum$getBatcher();
        ResourceLocation font = ((TextRendererExtension) renderer).argentum$getFontLocation();
        boolean unicode = renderer.getUnicodeFlag();
        boolean bidi = renderer.getBidiFlag(), blending = batcher.isBlending();
        int generation = batcher.generation();
        if (region == null || font == null || bidi || blending)
            return failed(snapshot, font, region, unicode, generation, bidi, blending);
        Layout layout = new Layout(renderer, batcher.fonts(), font, region, pages, unicode);
        for (int row = 0; row < lines.length; row++) {
            if (lines[row] == null) continue;
            List<IChatComponent> wrapped = GuiUtilRenderComponents.splitText(lines[row], 90, renderer, false, true);
            String text = wrapped.isEmpty() ? "" : wrapped.get(0).getFormattedText();
            if (!layout.line(ChatFormatting.normalize(text), -renderer.getStringWidth(text) / 2, row * 10 - lines.length * 5))
                return failed(snapshot, font, region, unicode, generation, bidi, blending);
        }
        return new SignText(snapshot, font, region, unicode, batcher.generation(), bidi, blending, layout.pages,
                layout.floats(), layout.ints(), layout.bytes());
    }

    private static SignText failed(String[] lines, ResourceLocation font, BakedTextureRegion region, boolean unicode, int generation, boolean bidi, boolean blending) {
        return new SignText(lines, font, region, unicode, generation, bidi, blending, List.of(), null, null, null);
    }

    public boolean bakeable() { return this.vertices != null; }
    public float[] vertices() { return this.vertices == null ? null : this.vertices.clone(); }
    public int[] colors() { return this.colors == null ? null : this.colors.clone(); }
    public byte[] textures() { return this.textures == null ? null : this.textures.clone(); }
    public int pageCount() { return this.pages.size(); }

    List<SlotSheet.Entry> pages() { return this.pages; }

    public BakedTextureRegion texture(int glyph) {
        if (!this.bakeable() || glyph < 0 || glyph >= this.textures.length) throw new IndexOutOfBoundsException(glyph);
        int page = this.textures[glyph] & 0xff;
        return page == 0 ? this.region : this.pages.get(page - 1).region();
    }

    public boolean current(IChatComponent[] lines, FontRenderer renderer, BakedTextureRegion currentRegion) {
        Objects.requireNonNull(lines, "lines");
        Objects.requireNonNull(renderer, "renderer");
        if (lines.length != this.formattedLines.length) return false;
        if (this.region != currentRegion || renderer.getUnicodeFlag() != this.unicode
                || renderer.getBidiFlag() != this.bidi || ((TextRendererExtension) renderer).argentum$getBatcher().isBlending() != this.blending
                || ((TextRendererExtension) renderer).argentum$getBatcher().generation() != this.generation
                || !Objects.equals(this.font, ((TextRendererExtension) renderer).argentum$getFontLocation())) return false;
        for (int i = 0; i < lines.length; i++)
            if (!Objects.equals(this.formattedLines[i], lines[i] == null ? "" : lines[i].getFormattedText())) return false;
        if (this.pages.stream().anyMatch(page -> !page.use())) return false;
        return true;
    }

    private static final class Layout {
        final FontRenderer renderer;
        final FontSet fonts;
        final ResourceLocation font;
        final BakedTextureRegion region;
        final SlotSheet sheet;
        final boolean unicode;
        final List<SlotSheet.Entry> pages = new ArrayList<>();
        final FloatArrayList vertices = new FloatArrayList();
        final IntArrayList colors = new IntArrayList();
        final ByteArrayList textures = new ByteArrayList();
        Layout(FontRenderer renderer, FontSet fonts, ResourceLocation font, BakedTextureRegion region, SlotSheet sheet, boolean unicode) {
            this.renderer=renderer; this.fonts=fonts; this.font=font; this.region=region; this.sheet=sheet; this.unicode=unicode;
        }
        boolean line(String text, float x, float y) {
            int color = 0; boolean bold=false, italic=false;
            for (int i=0; i<text.length();) {
                char c=text.charAt(i);
                if (c=='§' && i+1<text.length()) {
                    if (ChatFormatting.rgb(text,i)>=0) return false;
                    int code=FORMATTING.indexOf(Character.toLowerCase(text.charAt(i+1)));
                    if (code < 0) return false;
                    if (code<16) { bold=false; italic=false; color=this.renderer.getColorCode(FORMATTING.charAt(code)); }
                    else if (code==17) bold=true;
                    else if (code==20) italic=true;
                    else if (code==21) { bold=false; italic=false; color=0; }
                    else return false;
                    i+=2; continue;
                }
                int cp=text.codePointAt(i); i+=Character.charCount(cp);
                Glyph glyph=fonts.glyph(cp, unicode);
                if (glyph.visible()) {
                    if (!quad(glyph,italic,x,y,color)) return false;
                    if (bold && !quad(glyph,italic,x+(unicode?0.5F:1.0F),y,color)) return false;
                }
                x += (int)(bold ? glyph.advance + 1.0F : glyph.advance);
            }
            return true;
        }
        boolean quad(Glyph glyph, boolean italic, float x, float y, int color) {
            float[] texels;
            try { texels=glyph.texels(); } catch (RuntimeException unavailable) { return false; }
            if (texels==null) return false;
            int texture=0;
            if (!glyph.texture().equals(font)) {
                if (sheet==null) return false;
                SlotSheet.Entry entry;
                try { entry=sheet.upload(glyph.texture()); } catch (RuntimeException unavailable) { return false; }
                if (entry==null) return false;
                int found=pages.indexOf(entry);
                if (found<0) { found=pages.size(); pages.add(entry); }
                if (found>=255) return false;
                texture=found+1;
            }
            BakedTextureRegion target=texture==0?region:pages.get(texture-1).region();
            float top=y+glyph.top, bottom=top+glyph.height-0.01F, right=x+glyph.width;
            float ts=italic?1.0F-0.25F*glyph.top:0.0F, bs=italic?1.0F-0.25F*(glyph.top+glyph.height):0.0F;
            float u0=texels[0]/target.texelWidth(), v0=texels[1]/target.texelHeight();
            float u1=texels[2]/target.texelWidth(), v1=texels[3]/target.texelHeight();
            vertex(x+ts,top,u0,v0); vertex(x+bs,bottom,u0,v1); vertex(right+bs,bottom,u1,v1); vertex(right+ts,top,u1,v0);
            colors.add(color); textures.add((byte)texture); return true;
        }
        void vertex(float x,float y,float u,float v) { vertices.add(x); vertices.add(y); vertices.add(u); vertices.add(v); }
        float[] floats() { return vertices.toFloatArray(); }
        int[] ints() { return colors.toIntArray(); }
        byte[] bytes() { return textures.toByteArray(); }
    }

}
