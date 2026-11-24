package myau.render.font;

import com.sun.jna.Library;
import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.ptr.FloatByReference;
import com.sun.jna.ptr.IntByReference;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicBoolean;

/** HarfBuzz/FreeType renderer. Missing-glyph fallback retries whole bidi/script runs; uncovered runs remain reported. */
public final class TextEngine implements AutoCloseable {
    private static final int MAX_TEXT_CODEPOINTS = 4096;
    private static final int MAX_BITMAP_BYTES = 64 * 1024 * 1024;
    private static final int PADDING = 2;
    private static final int MAX_RASTER_ENTRIES = 256;
    private static final long MAX_RASTER_BYTES = 16L * 1024 * 1024;
    private static final int MAX_INSTANCE_ENTRIES = 32;
    private static final int MAX_FONT_BYTES = 64 * 1024 * 1024;
    private static final Object NATIVE_LOCK = new Object();

    public record Style(String font, float size, Map<String, Float> axes) {
        public Style {
            font = canonicalFont(font);
            if (!Float.isFinite(size) || size <= 0 || size > 512) throw new IllegalArgumentException("size must be finite and in (0, 512]");
            TreeMap<String, Float> canonical = new TreeMap<>();
            if (axes != null) axes.forEach((tag, value) -> {
                if (!isAxisTag(tag)) throw new IllegalArgumentException("axis tags must contain four printable ASCII bytes");
                if (value == null || !Float.isFinite(value)) throw new IllegalArgumentException("axis values must be finite");
                canonical.put(tag, value);
            });
            axes = Collections.unmodifiableMap(canonical);
        }
    }

    public record Bitmap(int width, int height, float advance, float baseline, float originX, BufferedImage image) { }
    public record Axis(float minimum, float defaultValue, float maximum) { }

    private interface Bridge extends Library {
        int tx_axis_count(String path);
        int tx_axes(String path, Pointer tags, Pointer minimum, Pointer defaults, Pointer maximum, int capacity);
        int tx_render(String path, Pointer text, int length, float size, String direction, String script,
                      Pointer tags, Pointer values, int axisCount, Pointer pixels, int capacity,
                      IntByReference width, IntByReference height, FloatByReference advance,
                      FloatByReference baseline, IntByReference left, IntByReference top,
                      IntByReference missingCount, Pointer missingCodepoints, int missingCapacity);
    }

    private record Segment(byte[] alpha, int width, int height, int left, int top, float advance,
                           float baseline, List<Integer> missing) { }
    private record NativeFile(Path path, boolean temporary) { }
    record Run(int start, int end, boolean rtl) { }
    private record ScriptRun(int start, int end, String script) { }
    private record FontData(Path path, Map<String, Axis> axes, boolean temporary) { }
    private record InstanceKey(String font, int sizeBits, Map<String, Float> axes) { }
    private record RasterKey(String text, String font, int sizeBits, int scaleBits, Map<String, Float> axes) { }
    private record ResolvedStyle(Path path, Map<String, Float> axes, int[] tags, float[] values) { }
    private record CachedRaster(Bitmap bitmap, String status, List<Integer> missingGlyphs) { }

    private final Bridge bridge;
    private final Map<String, FontData> fonts = new HashMap<>();
    private final LinkedHashMap<InstanceKey, ResolvedStyle> instances = new LinkedHashMap<>(40, .75f, true);
    private final LinkedHashMap<RasterKey, CachedRaster> rasters = new LinkedHashMap<>(300, .75f, true);
    private long rasterBytes;
    private final AtomicBoolean closed = new AtomicBoolean();
    private volatile String status = "ready; missing glyphs=0";
    private volatile List<Integer> missingGlyphs = List.of();
    private long resourceGeneration;
    private Path libraryFile;
    private boolean temporaryLibrary;

    public TextEngine() {
        NativeFile nativeFile = null;
        Path snPro = null, google = null, fredoka = null, varela = null, varelaRegular = null, nintendo = null;
        try {
            nativeFile = loadNative();
            libraryFile = nativeFile.path(); temporaryLibrary = nativeFile.temporary();
            bridge = (Bridge) Native.loadLibrary(libraryFile.toAbsolutePath().toString(), Bridge.class);
            snPro = extract("/assets/myau/renderer/font/SNPro-VariableFont_wght.ttf");
            google = extract("/assets/myau/renderer/font/GoogleSansFlex.ttf");
            fredoka = extract("/assets/myau/renderer/font/Fredoka.ttf");
            varela = extract("/assets/myau/renderer/font/VarelaRound-Regular.ttf");
            varelaRegular = extract("/assets/myau/renderer/font/Varela-Regular.ttf");
            nintendo = extract("/assets/myau/renderer/font/NintendoU.ttf");
            Map<String, Axis> snAxes = readAxes("sn-pro", snPro);
            Map<String, Axis> googleAxes = readAxes("google-sans-flex", google);
            fonts.put("sn-pro", new FontData(snPro, snAxes, true));
            fonts.put("google-sans-flex", new FontData(google, googleAxes, true));
            fonts.put("fredoka", new FontData(fredoka, readAxes("fredoka", fredoka), true));
            fonts.put("varela-round", new FontData(varela, readAxes("varela-round", varela), true));
            fonts.put("varela", new FontData(varelaRegular, readAxes("varela", varelaRegular), true));
            fonts.put("nintendo-u", new FontData(nintendo, readAxes("nintendo-u", nintendo), true));
            resourceGeneration = 1;
        } catch (Exception | UnsatisfiedLinkError e) {
            deleteTemporary(snPro);
            deleteTemporary(google);
            deleteTemporary(fredoka);
            deleteTemporary(varela);
            deleteTemporary(varelaRegular);
            deleteTemporary(nintendo);
            if (nativeFile != null && nativeFile.temporary()) deleteTemporary(nativeFile.path());
            fonts.clear();
            throw new IllegalStateException("HarfBuzz/FreeType text engine could not start; check the packaged bridge and host native libraries: " + e.getMessage(), e);
        }
    }

    /** Registers or safely replaces a client-owned font from in-memory TTF/OTF bytes. */
    public synchronized void registerFont(String id, byte[] bytes) {
        ensureOpen();
        String name = canonicalFont(id);
        Objects.requireNonNull(bytes, "bytes");
        if (bytes.length == 0 || bytes.length > MAX_FONT_BYTES)
            throw new IllegalArgumentException("font bytes must be between 1 byte and 64 MiB");
        bytes = bytes.clone();
        Path candidate = null;
        try {
            candidate = Files.createTempFile("myau-text-font-", ".font");
            Files.write(candidate, bytes);
            Map<String, Axis> metadata = readAxes(name, candidate);
            FontData replacement = new FontData(candidate, metadata, true);
            FontData previous = fonts.put(name, replacement);
            candidate = null;
            resourceGeneration++;
            clearCaches();
            if (previous != null && previous.temporary()) deleteTemporary(previous.path());
        } catch (IOException | RuntimeException e) {
            deleteTemporary(candidate);
            throw new IllegalArgumentException("Could not register font '" + name + "': " + e.getMessage(), e);
        }
    }

    public synchronized long resourceGeneration() { return resourceGeneration; }

    public synchronized Map<String, Axis> axes(String font) {
        ensureOpen();
        return fontData(font).axes();
    }

    private Map<String, Axis> readAxes(String name, Path path) {
        int count;
        synchronized (NATIVE_LOCK) { count = bridge.tx_axis_count(path.toString()); }
        if (count < 0 || count > 64) throw new IllegalStateException("Cannot read variation axes for " + name);
        Memory tags = new Memory(Math.max(1, count) * 4L), mins = new Memory(Math.max(1, count) * 4L), defs = new Memory(Math.max(1, count) * 4L), maxs = new Memory(Math.max(1, count) * 4L);
        int found;
        synchronized (NATIVE_LOCK) { found = bridge.tx_axes(path.toString(), tags, mins, defs, maxs, count); }
        if (found != count) throw new IllegalStateException("Variation axis metadata changed while reading " + name);
        Map<String, Axis> result = new TreeMap<>();
        for (int i = 0; i < count; i++) result.put(tag(tags.getInt(i * 4L)), new Axis(mins.getFloat(i * 4L), defs.getFloat(i * 4L), maxs.getFloat(i * 4L)));
        return Collections.unmodifiableMap(result);
    }

    public synchronized Bitmap rasterize(String text, Style style, float pixelScale) {
        ensureOpen(); Objects.requireNonNull(text, "text"); Objects.requireNonNull(style, "style");
        if (!Float.isFinite(pixelScale) || pixelScale <= 0 || pixelScale > 16) throw new IllegalArgumentException("pixelScale must be finite and in (0, 16]");
        if (text.codePointCount(0, text.length()) > MAX_TEXT_CODEPOINTS) throw new IllegalArgumentException("text exceeds 4096 code points");
        ResolvedStyle instance = resolve(style);
        RasterKey key = new RasterKey(text, style.font(), Float.floatToIntBits(style.size()), Float.floatToIntBits(pixelScale), instance.axes());
        CachedRaster cached = rasters.get(key);
        if (cached != null) { status = cached.status(); missingGlyphs = cached.missingGlyphs(); return cached.bitmap(); }
        int count = instance.tags().length;
        Memory tags = new Memory(Math.max(1, count) * 4L), values = new Memory(Math.max(1, count) * 4L);
        for (int i = 0; i < count; i++) { tags.setInt(i * 4L, instance.tags()[i]); values.setFloat(i * 4L, instance.values()[i]); }
        float physicalSize = style.size() * pixelScale;
        List<byte[]> lines = new ArrayList<>();
        List<Integer> widths = new ArrayList<>();
        List<Integer> heights = new ArrayList<>();
        List<Float> baselines = new ArrayList<>();
        List<Float> origins = new ArrayList<>();
        List<Integer> missing = new ArrayList<>();
        float maxAdvance = 0;
        int bidiRunCount = 0, scriptRunCount = 0, fallbackRunCount = 0;
        String[] paragraphs = text.split("\\n", -1);
        for (String paragraph : paragraphs) {
            List<Segment> segments = new ArrayList<>();
            List<Run> bidiRuns = bidiRuns(paragraph);
            bidiRunCount += bidiRuns.size();
            for (Run run : bidiRuns) {
                List<ScriptRun> scripts = scriptRuns(paragraph, run.start(), run.end());
                scriptRunCount += scripts.size();
                if (run.rtl()) Collections.reverse(scripts);
                for (ScriptRun script : scripts) {
                    String runText = paragraph.substring(script.start(), script.end());
                    Segment segment = renderSegment(runText, physicalSize, run.rtl() ? "rtl" : "ltr",
                            script.script(), instance.path(), tags, values, count);
                    if (!segment.missing().isEmpty()) {
                        // shortcut: retrying a complete script+bidi run preserves joining and ligatures without grapheme surgery.
                        String fallbackName = style.font().equals("sn-pro") ? "google-sans-flex" : "sn-pro";
                        ResolvedStyle fallback = resolveFallback(style, instance, fallbackName);
                        Memory fallbackTags = new Memory(Math.max(1, fallback.tags().length) * 4L);
                        Memory fallbackValues = new Memory(Math.max(1, fallback.values().length) * 4L);
                        for (int i = 0; i < fallback.tags().length; i++) {
                            fallbackTags.setInt(i * 4L, fallback.tags()[i]);
                            fallbackValues.setFloat(i * 4L, fallback.values()[i]);
                        }
                        Segment candidate = renderSegment(runText, physicalSize, run.rtl() ? "rtl" : "ltr",
                                script.script(), fallback.path(), fallbackTags, fallbackValues, fallback.tags().length);
                        if (candidate.missing().isEmpty()) {
                            segment = candidate;
                            fallbackRunCount++;
                        }
                    }
                    segments.add(segment); missing.addAll(segment.missing());
                }
            }
            int minY = 0, maxY = 0; float minX = 0, maxX = 0, x = 0;
            for (Segment segment : segments) {
                minY = Math.min(minY, segment.top());
                maxY = Math.max(maxY, segment.top() + segment.height() - 2 * PADDING);
                minX = Math.min(minX, x + segment.left());
                maxX = Math.max(maxX, x + segment.left() + segment.width() - 2 * PADDING);
                x += Math.max(0, segment.advance());
            }
            minX = Math.min(0, minX); maxX = Math.max(x, maxX);
            int lineLeft = (int)Math.floor(minX) - PADDING;
            int lineW = Math.max(4, (int)Math.ceil(maxX) - lineLeft + PADDING), lineH = Math.max(1, maxY - minY + PADDING * 2);
            if ((long)lineW * lineH > MAX_BITMAP_BYTES) throw new IllegalArgumentException("raster exceeds 64 MiB");
            byte[] line = new byte[lineW * lineH]; x = 0;
            for (Segment segment : segments) {
                int dx = (int)Math.floor(x) + segment.left() - lineLeft - PADDING;
                int dy = segment.top() - minY;
                blitMax(line, lineW, lineH, segment.alpha(), segment.width(), segment.height(), dx, dy);
                x += Math.max(0, segment.advance());
            }
            lines.add(line); widths.add(lineW); heights.add(lineH); baselines.add((float)(PADDING - minY)); origins.add((float)-lineLeft);
            maxAdvance = Math.max(maxAdvance, x);
        }
        float commonOrigin = (float)origins.stream().mapToDouble(Float::doubleValue).max().orElse(PADDING);
        int outW = 4;
        for (int line = 0; line < widths.size(); line++) {
            int dx = Math.round(commonOrigin - origins.get(line));
            outW = Math.max(outW, widths.get(line) + dx);
        }
        int lineHeight = Math.max(1, (int)Math.ceil(physicalSize * 1.25f));
        int outH = Math.max(4, heights.stream().mapToInt(height -> Math.max(lineHeight, height)).sum());
        if ((long)outW * outH > MAX_BITMAP_BYTES) throw new IllegalArgumentException("raster exceeds 64 MiB");
        byte[] alpha = new byte[outW * outH];
        int lineTop = 0;
        for (int line = 0; line < lines.size(); line++) {
            int dx = Math.round(commonOrigin - origins.get(line));
            blitMax(alpha, outW, outH, lines.get(line), widths.get(line), heights.get(line), dx, lineTop);
            lineTop += Math.max(lineHeight, heights.get(line));
        }
        BufferedImage image = new BufferedImage(outW, outH, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0, at = 0; y < outH; y++) for (int x = 0; x < outW; x++, at++) image.setRGB(x, y, (alpha[at] & 255) << 24 | 0x00ffffff);
        float baseline = baselines.isEmpty() ? PADDING : baselines.get(0);
        String missingText = missing.isEmpty() ? "none" : missing.stream().distinct().limit(24).map(cp -> String.format(Locale.ROOT, "U+%04X", cp)).reduce((a, b) -> a + "," + b).orElse("unknown");
        status = "ready; missing glyphs=" + missing.size() + " [" + missingText + "]; bidi runs=" + bidiRunCount
                + "; script runs=" + scriptRunCount + "; fallback runs=" + fallbackRunCount
                + "; opsz=" + (instance.axes().containsKey("opsz") ? instance.axes().get("opsz") : "n/a");
        missingGlyphs = missing.stream().distinct().toList();
        float originX = origins.isEmpty() ? PADDING : commonOrigin;
        Bitmap bitmap = new Bitmap(outW, outH, maxAdvance, baseline, originX, image);
        cache(key, new CachedRaster(bitmap, status, missingGlyphs));
        return bitmap;
    }

    /** Returns the same shaped advance used by rasterize; warm calls do no native work. */
    public synchronized float measure(String text, Style style, float pixelScale) {
        return rasterize(text, style, pixelScale).advance();
    }

    public String status() { return status; }

    /** Missing code points from the most recent rasterized or cached text. */
    public synchronized List<Integer> missingGlyphs() { return missingGlyphs; }

    @Override public synchronized void close() {
        if (!closed.compareAndSet(false, true)) return;
        for (FontData font : fonts.values()) if (font.temporary()) deleteTemporary(font.path());
        fonts.clear();
        clearCaches();
        missingGlyphs = List.of();
        status = "closed";
        if (temporaryLibrary && libraryFile != null) try { Files.deleteIfExists(libraryFile); } catch (IOException ignored) { }
    }

    synchronized int cachedRasterCount() { return rasters.size(); }
    synchronized long cachedRasterBytes() { return rasterBytes; }
    synchronized int cachedInstanceCount() { return instances.size(); }

    private ResolvedStyle resolve(Style style) {
        FontData font = fontData(style.font());
        TreeMap<String, Float> resolved = new TreeMap<>();
        for (Map.Entry<String, Axis> entry : font.axes().entrySet()) resolved.put(entry.getKey(), entry.getValue().defaultValue());
        for (Map.Entry<String, Float> entry : style.axes().entrySet()) {
            Axis axis = font.axes().get(entry.getKey());
            if (axis == null) throw new IllegalArgumentException("Unsupported " + style.font() + " axis: " + entry.getKey());
            resolved.put(entry.getKey(), Math.max(axis.minimum(), Math.min(axis.maximum(), entry.getValue())));
        }
        Axis optical = font.axes().get("opsz");
        if (optical != null && !style.axes().containsKey("opsz")) resolved.put("opsz", Math.max(optical.minimum(), Math.min(optical.maximum(), style.size())));
        Map<String, Float> axes = Collections.unmodifiableMap(resolved);
        InstanceKey key = new InstanceKey(style.font(), Float.floatToIntBits(style.size()), axes);
        ResolvedStyle found = instances.get(key);
        if (found != null) return found;
        int[] tags = new int[axes.size()]; float[] values = new float[axes.size()]; int i = 0;
        for (Map.Entry<String, Float> entry : axes.entrySet()) { tags[i] = packTag(entry.getKey()); values[i] = entry.getValue(); i++; }
        ResolvedStyle created = new ResolvedStyle(font.path(), axes, tags, values);
        instances.put(key, created);
        while (instances.size() > MAX_INSTANCE_ENTRIES) instances.remove(instances.keySet().iterator().next());
        return created;
    }

    private ResolvedStyle resolveFallback(Style style, ResolvedStyle primary, String fallbackName) {
        FontData target = fontData(fallbackName);
        TreeMap<String, Float> coordinates = new TreeMap<>();
        for (Map.Entry<String, Axis> entry : target.axes().entrySet()) coordinates.put(entry.getKey(), entry.getValue().defaultValue());
        for (Map.Entry<String, Float> entry : primary.axes().entrySet()) {
            if (!entry.getKey().equals("opsz") && target.axes().containsKey(entry.getKey())) {
                Axis axis = target.axes().get(entry.getKey());
                coordinates.put(entry.getKey(), Math.max(axis.minimum(), Math.min(axis.maximum(), entry.getValue())));
            }
        }
        Axis optical = target.axes().get("opsz");
        if (optical != null) {
            float value = style.axes().getOrDefault("opsz", style.size());
            coordinates.put("opsz", Math.max(optical.minimum(), Math.min(optical.maximum(), value)));
        }
        Map<String, Float> axes = Collections.unmodifiableMap(coordinates);
        InstanceKey key = new InstanceKey(fallbackName, Float.floatToIntBits(style.size()), axes);
        ResolvedStyle found = instances.get(key);
        if (found != null) return found;
        int[] tags = new int[axes.size()]; float[] values = new float[axes.size()]; int i = 0;
        for (Map.Entry<String, Float> entry : axes.entrySet()) { tags[i] = packTag(entry.getKey()); values[i] = entry.getValue(); i++; }
        ResolvedStyle created = new ResolvedStyle(target.path(), axes, tags, values);
        instances.put(key, created);
        while (instances.size() > MAX_INSTANCE_ENTRIES) instances.remove(instances.keySet().iterator().next());
        return created;
    }

    private FontData fontData(String font) {
        String name = canonicalFont(font);
        FontData data = fonts.get(name);
        if (data == null) throw new IllegalArgumentException("Font is unavailable: " + name);
        return data;
    }

    private void cache(RasterKey key, CachedRaster value) {
        long bytes = (long)value.bitmap().width() * value.bitmap().height() * 4;
        if (bytes > MAX_RASTER_BYTES) return;
        CachedRaster previous = rasters.put(key, value);
        if (previous != null) rasterBytes -= rasterBytes(previous);
        rasterBytes += bytes;
        while (rasters.size() > MAX_RASTER_ENTRIES || rasterBytes > MAX_RASTER_BYTES) {
            RasterKey eldest = rasters.keySet().iterator().next();
            rasterBytes -= rasterBytes(rasters.remove(eldest));
        }
    }

    private static long rasterBytes(CachedRaster cached) {
        return (long)cached.bitmap().width() * cached.bitmap().height() * 4;
    }

    private Segment renderSegment(String text, float size, String direction, String script, Path font, Memory tags, Memory values, int axisCount) {
        byte[] utf8 = text.getBytes(StandardCharsets.UTF_8);
        Memory input = new Memory(Math.max(1, utf8.length)); if (utf8.length > 0) input.write(0, utf8, 0, utf8.length);
        IntByReference width = new IntByReference(), height = new IntByReference(), left = new IntByReference(), top = new IntByReference(), missingCount = new IntByReference();
        FloatByReference advance = new FloatByReference(), baseline = new FloatByReference();
        int rc;
        synchronized (NATIVE_LOCK) {
            rc = bridge.tx_render(font.toString(), input, utf8.length, size, direction, script, tags, values, axisCount, null, 0,
                    width, height, advance, baseline, left, top, missingCount, null, 0);
        }
        if (rc != 0) throw new IllegalStateException("Native text measurement failed: " + rc);
        long bytes = (long)width.getValue() * height.getValue();
        if (bytes > MAX_BITMAP_BYTES) throw new IllegalArgumentException("text segment exceeds 64 MiB");
        Memory output = new Memory(Math.max(1, bytes));
        int missingCapacity = Math.min(4096, Math.max(1, missingCount.getValue()));
        Memory cps = new Memory(missingCapacity * 4L);
        synchronized (NATIVE_LOCK) {
            rc = bridge.tx_render(font.toString(), input, utf8.length, size, direction, script, tags, values, axisCount, output, (int)bytes,
                    width, height, advance, baseline, left, top, missingCount, cps, missingCapacity);
        }
        if (rc != 0) throw new IllegalStateException("Native text rasterization failed: " + rc);
        List<Integer> missing = new ArrayList<>();
        int reportCount = Math.min(missingCount.getValue(), missingCapacity);
        for (int n = 0; n < reportCount; n++) missing.add(cps.getInt(n * 4L));
        return new Segment(output.getByteArray(0, (int)bytes), width.getValue(), height.getValue(), left.getValue(), top.getValue(), advance.getValue(), baseline.getValue(), missing);
    }

    static List<Run> bidiRuns(String text) {
        if (text.isEmpty()) return List.of();
        java.text.Bidi bidi = new java.text.Bidi(text, java.text.Bidi.DIRECTION_DEFAULT_LEFT_TO_RIGHT);
        int count = bidi.getRunCount();
        byte[] levels = new byte[count]; Object[] visual = new Object[count];
        for (int i = 0; i < count; i++) {
            levels[i] = (byte)bidi.getRunLevel(i);
            visual[i] = new Run(bidi.getRunStart(i), bidi.getRunLimit(i), (levels[i] & 1) != 0);
        }
        java.text.Bidi.reorderVisually(levels, 0, visual, 0, count);
        List<Run> runs = new ArrayList<>(count);
        for (Object run : visual) runs.add((Run)run);
        return runs;
    }

    private List<ScriptRun> scriptRuns(String text, int start, int end) {
        List<ScriptRun> runs = new ArrayList<>();
        int at = start, runStart = start; String current = "";
        while (at < end) {
            int cp = text.codePointAt(at); int next = at + Character.charCount(cp);
            Character.UnicodeScript us = Character.UnicodeScript.of(cp);
            String script = us == Character.UnicodeScript.COMMON || us == Character.UnicodeScript.INHERITED ? current : hbScript(us);
            if (script.isEmpty()) script = hbScript(us);
            if (!current.isEmpty() && !script.isEmpty() && !current.equals(script)) { runs.add(new ScriptRun(runStart, at, current)); runStart = at; }
            if (!script.isEmpty()) current = script;
            at = next;
        }
        if (runStart < end) runs.add(new ScriptRun(runStart, end, current));
        return runs;
    }

    private String hbScript(Character.UnicodeScript script) {
        return switch (script) {
            case LATIN -> "Latn"; case ARABIC -> "Arab"; case HEBREW -> "Hebr"; case CYRILLIC -> "Cyrl";
            case GREEK -> "Grek"; case DEVANAGARI -> "Deva"; case BENGALI -> "Beng"; case THAI -> "Thai";
            case HAN -> "Hani"; case HIRAGANA -> "Hira"; case KATAKANA -> "Kana"; case HANGUL -> "Hang";
            case ARMENIAN -> "Armn"; case GEORGIAN -> "Geor"; case ETHIOPIC -> "Ethi"; case TAMIL -> "Taml";
            case TELUGU -> "Telu"; case GUJARATI -> "Gujr"; case GURMUKHI -> "Guru"; case KANNADA -> "Knda";
            case MALAYALAM -> "Mlym"; case SINHALA -> "Sinh"; case LAO -> "Laoo"; default -> "";
        };
    }

    private void ensureOpen() { if (closed.get()) throw new IllegalStateException("TextEngine is closed"); }
    private static String canonicalFont(String font) {
        if (font == null) throw new IllegalArgumentException("font is required");
        String name = font.trim().toLowerCase(Locale.ROOT);
        if (!name.matches("[a-z0-9][a-z0-9._-]{0,63}")) throw new IllegalArgumentException("Font id must be 1-64 lowercase ASCII letters, digits, dot, underscore, or hyphen: " + font);
        return name;
    }

    private void clearCaches() { instances.clear(); rasters.clear(); rasterBytes = 0; }

    private static void deleteTemporary(Path path) {
        if (path != null) try { Files.deleteIfExists(path); } catch (IOException ignored) { }
    }
    private static boolean isAxisTag(String tag) {
        if (tag == null || tag.length() != 4) return false;
        for (int i = 0; i < 4; i++) if (tag.charAt(i) < 0x20 || tag.charAt(i) > 0x7e) return false;
        return true;
    }
    private static int packTag(String tag) { return tag.charAt(0) << 24 | tag.charAt(1) << 16 | tag.charAt(2) << 8 | tag.charAt(3); }
    private static String tag(int value) { return new String(new char[]{(char)(value >>> 24), (char)(value >>> 16 & 255), (char)(value >>> 8 & 255), (char)(value & 255)}); }
    private static void blitMax(byte[] dst, int dw, int dh, byte[] src, int sw, int sh, int dx, int dy) {
        for (int y = 0; y < sh; y++) for (int x = 0; x < sw; x++) {
            int tx = dx + x, ty = dy + y;
            if (tx >= 0 && ty >= 0 && tx < dw && ty < dh) { int at = ty * dw + tx; if ((src[y * sw + x] & 255) > (dst[at] & 255)) dst[at] = src[y * sw + x]; }
        }
    }

    private static Path extract(String resource) throws IOException {
        try (InputStream in = TextEngine.class.getResourceAsStream(resource)) {
            if (in == null) throw new IOException("Missing bundled resource " + resource);
            String suffix = resource.substring(resource.lastIndexOf('/') + 1);
            Path file = Files.createTempFile("myau-text-", suffix);
            try {
                Files.copy(in, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                file.toFile().deleteOnExit();
                return file;
            } catch (IOException e) {
                deleteTemporary(file);
                throw e;
            }
        }
    }

    private static NativeFile loadNative() throws IOException {
        String override = System.getProperty("myau.text.native.path");
        if (override != null && !override.isBlank()) return new NativeFile(Path.of(override), false);
        String resource = "/assets/myau/renderer/font/native/linux-x86_64/libmyau_text.so";
        try (InputStream in = TextEngine.class.getResourceAsStream(resource)) {
            if (in == null) throw new IOException("Native bridge is not packaged; run scripts/build-text-native.sh");
            Path file = Files.createTempFile("myau-text-", ".so");
            try {
                Files.copy(in, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                file.toFile().deleteOnExit();
                return new NativeFile(file, true);
            } catch (IOException e) {
                deleteTemporary(file);
                throw e;
            }
        }
    }
}
