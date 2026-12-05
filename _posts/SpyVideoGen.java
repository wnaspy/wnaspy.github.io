import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.Clip;
import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.*;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.AffineTransform;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.awt.image.ConvolveOp;
import java.awt.image.DataBufferByte;
import java.awt.image.Kernel;
import java.io.*;
import java.nio.file.Files;
import java.util.*;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class SpyVideoGen {

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            try { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()); }
            catch (Exception ignored) {}
            new MainFrame().setVisible(true);
        });
    }

    // =====================================================================
    //  ENUMS
    // =====================================================================

    enum Platform {
        TIKTOK("TikTok  (1080x1920, 9:16)", 1080, 1920, 50, 30, 50, 50, 62, 7),
        FACEBOOK("Facebook  (1080x1350, 4:5)", 1080, 1350, 50, 33, 50, 50, 74, 8),
        YOUTUBE("YouTube  (1920x1080, 16:9)", 1920, 1080, 25, 50, 42, 68, 44, 12);

        final String label;
        final int w, h;
        final double imgX, imgY, imgSize, textX, textY, textStep;

        Platform(String label, int w, int h, double imgX, double imgY, double imgSize,
                 double textX, double textY, double textStep) {
            this.label = label; this.w = w; this.h = h;
            this.imgX = imgX; this.imgY = imgY; this.imgSize = imgSize;
            this.textX = textX; this.textY = textY; this.textStep = textStep;
        }
        @Override public String toString() { return label; }
    }

    enum WaveStyle {
        SIDE_BARS("Thanh 2 bên (kinh điển)"),
        MIRROR_BARS("Đối xứng trên-dưới"),
        CIRCULAR("Vòng tròn quanh ảnh"),
        RADIAL_PULSE("Hào quang giật theo bass"),
        NEON_RINGS("Vòng neon đồng tâm");

        final String label;
        WaveStyle(String label) { this.label = label; }
        @Override public String toString() { return label; }
    }

    enum BgEffect {
        NONE("Không"),
        BLUR_PULSE("Nền mờ phồng theo bass"),
        ZOOM_SLOW("Zoom chậm (Ken Burns)"),
        PARTICLE_STARS("Hạt sao bay"),
        BOKEH("Bokeh tròn"),
        VIGNETTE_PULSE("Viền tối phồng");

        final String label;
        BgEffect(String label) { this.label = label; }
        @Override public String toString() { return label; }
    }

    enum BgAnimation {
        NONE("Không"),
        BEAT_ZOOM("Zoom theo beat"),
        BEAT_FLASH("Nháy sáng theo beat"),
        BEAT_SHAKE("Rung theo beat"),
        COLOR_CYCLE("Chuyển màu chậm"),
        HUE_SHIFT_BEAT("Đổi hue mỗi beat");

        final String label;
        BgAnimation(String label) { this.label = label; }
        @Override public String toString() { return label; }
    }

    enum LyricAnim {
        FADE("Fade in/out"),
        SLIDE_UP("Trượt lên"),
        SLIDE_LEFT("Trượt từ trái"),
        SLIDE_RIGHT("Trượt từ phải"),
        TYPEWRITER("Đánh máy"),
        ZOOM_IN("Zoom vào"),
        BOUNCE("Bật nảy");

        final String label;
        LyricAnim(String label) { this.label = label; }
        @Override public String toString() { return label; }
    }

    // =====================================================================
    //  TEXT LAYER (mở rộng: outline, gradient, karaoke, animation)
    // =====================================================================

    static class TextLayer {
        String text = "Văn bản";
        String font;
        int size = 64;
        boolean bold = true;
        Color color = Color.WHITE;
        Color shadowColor = Color.BLACK;
        int shadowDist = 4;
        int shadowBlur = 5;
        double x = 50, y = 50;

        // Outline
        boolean outline = false;
        Color outlineColor = Color.BLACK;
        int outlineWidth = 4;

        // Gradient
        boolean gradient = false;
        Color gradientColor2 = new Color(255, 100, 200);

        // Timing
        double startTime = -1;
        double endTime = -1;
        double fadeIn = 0.2;
        double fadeOut = 0.2;

        // Lyric animation
        LyricAnim animation = LyricAnim.FADE;

        // Karaoke
        boolean karaoke = false;
        Color karaokeColor = new Color(255, 220, 0);
        Color karaokePassedColor = Color.WHITE;

        TextLayer copy() {
            TextLayer t = new TextLayer();
            t.text = text; t.font = font; t.size = size; t.bold = bold;
            t.color = color; t.shadowColor = shadowColor;
            t.shadowDist = shadowDist; t.shadowBlur = shadowBlur;
            t.x = x; t.y = y;
            t.outline = outline; t.outlineColor = outlineColor; t.outlineWidth = outlineWidth;
            t.gradient = gradient; t.gradientColor2 = gradientColor2;
            t.startTime = startTime; t.endTime = endTime;
            t.fadeIn = fadeIn; t.fadeOut = fadeOut;
            t.animation = animation;
            t.karaoke = karaoke; t.karaokeColor = karaokeColor; t.karaokePassedColor = karaokePassedColor;
            return t;
        }

        double alphaAt(double tSec) {
            if (startTime < 0) return 1.0;
            if (tSec < startTime || tSec > endTime) return 0.0;
            double local = tSec - startTime;
            double remain = endTime - tSec;
            double a = 1.0;
            if (fadeIn > 0 && local < fadeIn) a = local / fadeIn;
            if (fadeOut > 0 && remain < fadeOut) a = Math.min(a, remain / fadeOut);
            return Math.max(0, Math.min(1, a));
        }

        @Override
        public String toString() {
            String t = text.replace("\n", "  ⏎  ");
            if (t.isBlank()) t = "(trống)";
            if (startTime < 0) return t + "  [∞]";
            return t + String.format("  [%.1fs → %.1fs]", startTime, endTime);
        }
    }

    // =====================================================================
    //  TYPOGRAPHY PRESETS
    // =====================================================================

    static class TypographyPreset {
        String name;
        String fontFamily;
        int size;
        boolean bold;
        Color color;
        Color shadowColor;
        int shadowDist;
        int shadowBlur;
        boolean outline;
        Color outlineColor;
        int outlineWidth;
        boolean gradient;
        Color gradientColor2;

        void applyTo(TextLayer t) {
            if (fontFamily != null) t.font = fontFamily;
            t.size = size;
            t.bold = bold;
            t.color = color;
            t.shadowColor = shadowColor;
            t.shadowDist = shadowDist;
            t.shadowBlur = shadowBlur;
            t.outline = outline;
            t.outlineColor = outlineColor;
            t.outlineWidth = outlineWidth;
            t.gradient = gradient;
            t.gradientColor2 = gradientColor2;
        }
    }

    static TypographyPreset makePreset(String name, String font, int size, boolean bold,
                                      Color color, Color shadow, int shadowDist, int shadowBlur) {
        TypographyPreset p = new TypographyPreset();
        p.name = name; p.fontFamily = font; p.size = size; p.bold = bold;
        p.color = color; p.shadowColor = shadow;
        p.shadowDist = shadowDist; p.shadowBlur = shadowBlur;
        p.outline = false; p.outlineColor = Color.BLACK; p.outlineWidth = 4;
        p.gradient = false; p.gradientColor2 = Color.WHITE;
        return p;
    }

    static final List<TypographyPreset> TYPO_PRESETS = List.of(
        makePreset("Bold Impact", "SansSerif", 120, true, Color.WHITE, Color.BLACK, 8, 0),
        makePreset("Neon Glow", "SansSerif", 90, true, new Color(0, 255, 255), new Color(0, 200, 255), 0, 20),
        makePreset("Elegant Serif", "Serif", 80, false, new Color(255, 215, 0), Color.BLACK, 4, 8),
        makePreset("Karaoke Pop", "SansSerif", 72, true, new Color(255, 80, 180), Color.WHITE, 3, 0),
        makePreset("Minimal White", "SansSerif", 64, false, Color.WHITE, new Color(0, 0, 0, 0), 0, 0),
        makePreset("Cinematic", "Serif", 88, false, new Color(245, 235, 210), Color.BLACK, 6, 15),
        makePreset("Outline Only", "SansSerif", 100, true, Color.WHITE, Color.BLACK, 0, 0),
        makePreset("Gradient Gold", "Serif", 110, true, new Color(255, 215, 0), Color.BLACK, 5, 10)
    );

    static {
        // Preset outline & gradient đặc biệt
        TYPO_PRESETS.get(6).outline = true;
        TYPO_PRESETS.get(6).outlineColor = Color.BLACK;
        TYPO_PRESETS.get(6).outlineWidth = 6;
        TYPO_PRESETS.get(7).gradient = true;
        TYPO_PRESETS.get(7).gradientColor2 = new Color(255, 100, 50);
    }

    // =====================================================================
    //  SETTINGS
    // =====================================================================

    static class Settings {
        Platform platform = Platform.YOUTUBE;
        File cover, image, audio;
        Color waveColor = new Color(0, 229, 255);
        boolean rainbow = false;
        WaveStyle waveStyle = WaveStyle.SIDE_BARS;
        int barsPerSide = 12;
        double barThickness = 0.4;
        double barMaxLen = 0.22;
        boolean imagePulse = true;
        double pulseAmount = 0.03;
        double imgRotation = 0;
        boolean lightStreak = true;
        double lightStreakInterval = 3.0;
        double lightStreakOpacity = 0.35;
        double imgX = 25, imgY = 50, imgSize = 42;
        int corner = 12;
        int dim = 35;
        int fps = 30;
        int maxSeconds = 0;

        // Background effects
        BgEffect bgEffect = BgEffect.NONE;
        double bgIntensity = 0.5;

        // Background animation
        BgAnimation bgAnimation = BgAnimation.NONE;

        List<TextLayer> layers = new ArrayList<>();

        Settings copy() {
            Settings s = new Settings();
            s.platform = platform; s.cover = cover; s.image = image; s.audio = audio;
            s.waveColor = waveColor; s.rainbow = rainbow; s.waveStyle = waveStyle;
            s.barsPerSide = barsPerSide; s.barThickness = barThickness; s.barMaxLen = barMaxLen;
            s.imagePulse = imagePulse; s.pulseAmount = pulseAmount;
            s.imgRotation = imgRotation;
            s.lightStreak = lightStreak; s.lightStreakInterval = lightStreakInterval;
            s.lightStreakOpacity = lightStreakOpacity;
            s.imgX = imgX; s.imgY = imgY; s.imgSize = imgSize;
            s.corner = corner; s.dim = dim; s.fps = fps; s.maxSeconds = maxSeconds;
            s.bgEffect = bgEffect; s.bgIntensity = bgIntensity;
            s.bgAnimation = bgAnimation;
            s.layers = new ArrayList<>();
            for (TextLayer t : layers) s.layers.add(t.copy());
            return s;
        }
    }

    // =====================================================================
    //  CFG, FONTS, IMAGE
    // =====================================================================

    static class Cfg {
        static final File F = new File(System.getProperty("user.home"), ".music_video_maker.properties");
        static final Properties P = new Properties();
        static {
            try (InputStream in = new FileInputStream(F)) { P.load(in); } catch (IOException ignored) {}
        }
        static String get(String k, String d) { return P.getProperty(k, d); }
        static void set(String k, String v) {
            if (v == null) P.remove(k); else P.setProperty(k, v);
            try (OutputStream o = new FileOutputStream(F)) { P.store(o, "Music Video Maker"); }
            catch (IOException ignored) {}
        }
    }

    static class Fonts {
        static final Map<String, Font> custom = new LinkedHashMap<>();
        static final String[] SYSTEM = {"SansSerif", "Serif", "Monospaced"};

        static void load() {
            File dir = new File("fonts");
            File[] files = dir.listFiles((d, n) -> {
                String l = n.toLowerCase();
                return l.endsWith(".ttf") || l.endsWith(".otf");
            });
            if (files == null) return;
            Arrays.sort(files);
            for (File f : files) {
                Font ft = null;
                try { ft = Font.createFont(Font.TRUETYPE_FONT, f); }
                catch (Exception e1) {
                    try { ft = Font.createFont(Font.TYPE1_FONT, f); } catch (Exception ignored) {}
                }
                if (ft != null) custom.put(f.getName().replaceFirst("\\.[^.]+$", ""), ft);
            }
        }

        static List<String> names() {
            List<String> l = new ArrayList<>(custom.keySet());
            l.addAll(Arrays.asList(SYSTEM));
            return l;
        }

        static Font get(String name, boolean bold, float size) {
            int style = bold ? Font.BOLD : Font.PLAIN;
            Font base = custom.get(name);
            if (base != null) return base.deriveFont(style, size);
            String n = (name == null || name.isEmpty()) ? "SansSerif" : name;
            // Fallback: nếu không có font custom, dùng font hệ thống gần nhất
            if (custom.isEmpty() || !custom.containsKey(n)) {
                if (n.toLowerCase().contains("serif")) n = "Serif";
                else if (n.toLowerCase().contains("mono")) n = "Monospaced";
                else n = "SansSerif";
            }
            return new Font(n, style, 1).deriveFont(size);
        }
    }

    static class ImageUtil {
        private static final Map<String, BufferedImage> CACHE = new HashMap<>();
        private static final Map<String, GifData> GIF_CACHE = new HashMap<>();

        static class GifData {
            BufferedImage[] frames;
            int[] delays;
            int totalMs;
        }

        static synchronized BufferedImage load(File f) {
            if (f == null || !f.isFile()) return null;
            String key = f.getAbsolutePath() + "|" + f.lastModified();
            if (CACHE.containsKey(key)) return CACHE.get(key);
            try {
                BufferedImage img = ImageIO.read(f);
                if (img != null) { if (CACHE.size() > 6) CACHE.clear(); CACHE.put(key, img); }
                return img;
            } catch (IOException e) { return null; }
        }

        static synchronized GifData loadGif(File f) {
            if (f == null || !f.isFile()) return null;
            String key = f.getAbsolutePath() + "|" + f.lastModified();
            if (GIF_CACHE.containsKey(key)) return GIF_CACHE.get(key);
            try (ImageInputStream iis = ImageIO.createImageInputStream(f)) {
                Iterator<ImageReader> it = ImageIO.getImageReaders(iis);
                if (!it.hasNext()) return null;
                ImageReader reader = it.next();
                reader.setInput(iis, false);
                int n = reader.getNumImages(true);
                if (n <= 1) {
                    BufferedImage single = reader.read(0);
                    GifData g = new GifData();
                    g.frames = new BufferedImage[]{single};
                    g.delays = new int[]{100}; g.totalMs = 100;
                    if (GIF_CACHE.size() > 4) GIF_CACHE.clear();
                    GIF_CACHE.put(key, g);
                    return g;
                }
                BufferedImage[] frames = new BufferedImage[n];
                int[] delays = new int[n];
                int total = 0;
                for (int i = 0; i < n; i++) { frames[i] = reader.read(i); delays[i] = 100; total += 100; }
                reader.dispose();
                GifData g = new GifData();
                g.frames = frames; g.delays = delays; g.totalMs = Math.max(1, total);
                if (GIF_CACHE.size() > 4) GIF_CACHE.clear();
                GIF_CACHE.put(key, g);
                return g;
            } catch (Exception e) { return null; }
        }

        static BufferedImage gifFrameAt(GifData g, double tSec) {
            if (g == null || g.frames.length == 0) return null;
            if (g.frames.length == 1) return g.frames[0];
            long ms = (long) ((tSec * 1000) % g.totalMs);
            long acc = 0;
            for (int i = 0; i < g.frames.length; i++) { acc += g.delays[i]; if (ms < acc) return g.frames[i]; }
            return g.frames[g.frames.length - 1];
        }

        static BufferedImage scale(BufferedImage src, int w, int h) {
            w = Math.max(1, w); h = Math.max(1, h);
            BufferedImage cur = src;
            while (cur.getWidth() / 2 >= w && cur.getHeight() / 2 >= h)
                cur = step(cur, cur.getWidth() / 2, cur.getHeight() / 2);
            return step(cur, w, h);
        }

        private static BufferedImage step(BufferedImage src, int w, int h) {
            BufferedImage o = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = o.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.drawImage(src, 0, 0, w, h, null);
            g.dispose();
            return o;
        }

        static BufferedImage blur(BufferedImage img, int r) {
            img = box(img, r);
            return box(img, Math.max(1, r / 2));
        }

        private static BufferedImage box(BufferedImage img, int r) {
            int n = 2 * r + 1;
            float[] d = new float[n];
            Arrays.fill(d, 1f / n);
            BufferedImage t = new ConvolveOp(new Kernel(n, 1, d), ConvolveOp.EDGE_NO_OP, null).filter(img, null);
            return new ConvolveOp(new Kernel(1, n, d), ConvolveOp.EDGE_NO_OP, null).filter(t, null);
        }

        static void hints(Graphics2D g) {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        }
    }

    // =====================================================================
    //  AUDIO + ANALYZER + BEAT DETECTOR
    // =====================================================================

    static class Audio {
        static final int RATE = 22050;
        final float[] pcm;
        Audio(float[] pcm) { this.pcm = pcm; }
        double duration() { return pcm.length / (double) RATE; }

        static Audio load(String ffmpeg, File f) throws Exception {
            if (f == null || !f.isFile())
                throw new IOException("File nhạc không tồn tại: " + (f == null ? "(null)" : f.getAbsolutePath()));
            Process p = new ProcessBuilder(ffmpeg, "-v", "error", "-i", f.getAbsolutePath(),
                    "-vn", "-ac", "1", "-ar", String.valueOf(RATE), "-f", "s16le", "-")
                    .redirectError(ProcessBuilder.Redirect.DISCARD).start();
            byte[] b;
            try (InputStream is = p.getInputStream()) { b = is.readAllBytes(); }
            int code = p.waitFor();
            if (b.length < 4)
                throw new IOException("Không giải mã được âm thanh (mã " + code + ").");
            float[] pcm = new float[b.length / 2];
            for (int i = 0; i < pcm.length; i++) {
                short v = (short) ((b[2 * i + 1] << 8) | (b[2 * i] & 0xff));
                pcm[i] = v / 32768f;
            }
            return new Audio(pcm);
        }
    }

    static class Analyzer {
        static final int N = 2048;
        static final int NB = 64;
        final float[] pcm;
        final int rate;
        final double[] win = new double[N], re = new double[N], im = new double[N];
        final int[] lo = new int[NB], hi = new int[NB];
        final double[] tilt = new double[NB];
        final float[] prev = new float[NB];

        Analyzer(float[] pcm, int rate) {
            this.pcm = pcm; this.rate = rate;
            for (int i = 0; i < N; i++) win[i] = 0.5 - 0.5 * Math.cos(2 * Math.PI * i / (N - 1));
            double fmin = 50, fmax = Math.min(10000, rate / 2.0 - 100);
            for (int b = 0; b < NB; b++) {
                double f0 = fmin * Math.pow(fmax / fmin, b / (double) NB);
                double f1 = fmin * Math.pow(fmax / fmin, (b + 1) / (double) NB);
                lo[b] = Math.max(1, (int) Math.floor(f0 * N / rate));
                hi[b] = Math.min(N / 2 - 1, Math.max(lo[b], (int) Math.ceil(f1 * N / rate) - 1));
                double fc = Math.sqrt(f0 * f1);
                tilt[b] = 2.5 * (Math.log(fc / fmin) / Math.log(2));
            }
        }

        float[] analyze(double t, boolean smooth) {
            int start = (int) Math.round(t * rate) - N / 2;
            for (int i = 0; i < N; i++) {
                int idx = start + i;
                re[i] = (idx >= 0 && idx < pcm.length) ? pcm[idx] * win[i] : 0;
                im[i] = 0;
            }
            fft(re, im);
            float[] out = new float[NB];
            for (int b = 0; b < NB; b++) {
                double m = 0;
                for (int k = lo[b]; k <= hi[b]; k++) m = Math.max(m, Math.hypot(re[k], im[k]));
                double amp = m / (N / 4.0);
                double db = 20 * Math.log10(amp + 1e-9) + tilt[b];
                double v = Math.max(0, Math.min(1, (db + 62) / 50));
                v = Math.pow(v, 1.5);
                if (smooth) { v = Math.max(v, prev[b] * 0.85); prev[b] = (float) v; }
                out[b] = (float) v;
            }
            return out;
        }

        static float[] demo() {
            float[] s = new float[NB];
            for (int i = 0; i < NB; i++)
                s[i] = (float) (0.2 + 0.6 * Math.abs(Math.sin(i * 0.37)) * Math.exp(-i / 90.0));
            return s;
        }

        static void fft(double[] re, double[] im) {
            int n = re.length;
            for (int i = 1, j = 0; i < n; i++) {
                int bit = n >> 1;
                for (; (j & bit) != 0; bit >>= 1) j ^= bit;
                j ^= bit;
                if (i < j) {
                    double t = re[i]; re[i] = re[j]; re[j] = t;
                    t = im[i]; im[i] = im[j]; im[j] = t;
                }
            }
            for (int len = 2; len <= n; len <<= 1) {
                double ang = -2 * Math.PI / len, wr = Math.cos(ang), wi = Math.sin(ang);
                for (int i = 0; i < n; i += len) {
                    double cr = 1, ci = 0;
                    for (int j = 0; j < len / 2; j++) {
                        int u = i + j, v = i + j + len / 2;
                        double xr = re[v] * cr - im[v] * ci, xi = re[v] * ci + im[v] * cr;
                        re[v] = re[u] - xr; im[v] = im[u] - xi;
                        re[u] += xr; im[u] += xi;
                        double ncr = cr * wr - ci * wi;
                        ci = cr * wi + ci * wr;
                        cr = ncr;
                    }
                }
            }
        }
    }

    static class BeatDetector {
        double[] history = new double[43];
        int idx = 0;
        double lastBeatTime = -10;

        boolean detect(float[] spec, double tSec) {
            double energy = 0;
            for (int i = 0; i < Math.min(8, spec.length); i++) energy += spec[i];
            energy /= 8;
            history[idx] = energy;
            idx = (idx + 1) % history.length;
            double avg = 0;
            for (double h : history) avg += h;
            avg /= history.length;
            boolean beat = energy > avg * 1.4 && energy > 0.35 && (tSec - lastBeatTime) > 0.18;
            if (beat) lastBeatTime = tSec;
            return beat;
        }
    }

    // =====================================================================
    //  LRC PARSER
    // =====================================================================

    static List<TextLayer> parseLRC(String content, double defaultDur) {
        List<TextLayer> out = new ArrayList<>();
        String[] lines = content.split("\n");
        Pattern p = Pattern.compile("\\[(\\d+):(\\d+)\\.(\\d+)\\](.*)");
        List<double[]> times = new ArrayList<>();
        List<String> texts = new ArrayList<>();
        for (String line : lines) {
            Matcher m = p.matcher(line.trim());
            if (m.find()) {
                int min = Integer.parseInt(m.group(1));
                int sec = Integer.parseInt(m.group(2));
                int cs = Integer.parseInt(m.group(3));
                double t = min * 60 + sec + cs / 100.0;
                times.add(new double[]{t});
                texts.add(m.group(4).trim());
            }
        }
        for (int i = 0; i < times.size(); i++) {
            TextLayer layer = new TextLayer();
            layer.text = texts.get(i);
            layer.startTime = times.get(i)[0];
            layer.endTime = (i + 1 < times.size()) ? times.get(i + 1)[0] : layer.startTime + defaultDur;
            layer.fadeIn = 0.15;
            layer.fadeOut = 0.15;
            out.add(layer);
        }
        return out;
    }

    static String serializeLRC(List<TextLayer> layers) {
        List<TextLayer> sorted = new ArrayList<>();
        for (TextLayer t : layers) if (t.startTime >= 0) sorted.add(t);
        sorted.sort(Comparator.comparingDouble(t -> t.startTime));
        StringBuilder sb = new StringBuilder();
        for (TextLayer t : sorted) {
            int min = (int) (t.startTime / 60);
            double sec = t.startTime % 60;
            sb.append(String.format("[%02d:%05.2f]%s%n", min, sec, t.text.replace("\n", " ")));
        }
        return sb.toString();
    }

    // Easing helpers
    static double easeOut(double t) { return 1 - Math.pow(1 - t, 3); }
    static double easeIn(double t) { return t * t * t; }
    static double easeInOut(double t) { return t < 0.5 ? 4*t*t*t : 1 - Math.pow(-2*t + 2, 3) / 2; }

    // =====================================================================
    //  RENDERER (đã mở rộng: bg effects, bg animation, typography, karaoke)
    // =====================================================================

    static class Renderer {
        final Settings s;
        final int W, H;
        final double k;
        BufferedImage bg, tile;
        final BufferedImage canvas;
        final Rectangle2D.Double imgRect = new Rectangle2D.Double();
        final List<Rectangle2D> textBounds = new ArrayList<>();
        int size;
        double radius;
        ImageUtil.GifData coverGif;
        ImageUtil.GifData imageGif;

        // Particles
        List<double[]> stars = new ArrayList<>();
        List<double[]> bokeh = new ArrayList<>();
        double beatFlash = 0;
        double hueShift = 0;
        BeatDetector beatDetector = new BeatDetector();

        Renderer(Settings s, int W, int H) {
            this.s = s; this.W = W; this.H = H;
            this.k = W / (double) s.platform.w;
            canvas = new BufferedImage(W, H, BufferedImage.TYPE_3BYTE_BGR);
            coverGif = ImageUtil.loadGif(s.cover);
            imageGif = ImageUtil.loadGif(s.image);
            initParticles();
            buildBackground(0);
            buildTile();
        }

        private void initParticles() {
            Random r = new Random(42);
            for (int i = 0; i < 100; i++) {
                stars.add(new double[]{
                    r.nextDouble() * W, r.nextDouble() * H,
                    (r.nextDouble() - 0.5) * 0.3, -0.2 - r.nextDouble() * 0.5,
                    1 + r.nextDouble() * 2.5, 0.3 + r.nextDouble() * 0.7
                });
            }
            for (int i = 0; i < 20; i++) {
                bokeh.add(new double[]{
                    r.nextDouble() * W, r.nextDouble() * H,
                    20 + r.nextDouble() * 60, r.nextDouble() * 0.3 + 0.05,
                    0.1 + r.nextDouble() * 0.3
                });
            }
        }

        private void buildBackground(double tSec) {
            bg = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = bg.createGraphics();
            ImageUtil.hints(g);
            BufferedImage cv = coverGif != null
                    ? ImageUtil.gifFrameAt(coverGif, tSec)
                    : ImageUtil.load(s.cover);
            if (cv != null) {
                double sc = Math.max((double) W / cv.getWidth(), (double) H / cv.getHeight());
                int dw = (int) Math.ceil(cv.getWidth() * sc), dh = (int) Math.ceil(cv.getHeight() * sc);
                g.drawImage(ImageUtil.scale(cv, dw, dh), (W - dw) / 2, (H - dh) / 2, null);
            } else {
                g.setPaint(new GradientPaint(0, 0, new Color(30, 20, 60), W, H, new Color(10, 60, 90)));
                g.fillRect(0, 0, W, H);
            }
            g.setColor(new Color(0, 0, 0, Math.round(255 * s.dim / 100f)));
            g.fillRect(0, 0, W, H);
            g.dispose();
        }

        private void buildTile() {
            double maxByRotation = Math.min(W, H) * 0.9 / Math.sqrt(2.0);
            int requested = (int) Math.round(Math.min(W, H) * s.imgSize / 100.0);
            size = Math.max(8, Math.min(requested, (int) maxByRotation));
            radius = size * Math.min(50, s.corner) / 100.0;
            tile = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = tile.createGraphics();
            ImageUtil.hints(g);
            RoundRectangle2D rr = new RoundRectangle2D.Double(0, 0, size, size, radius * 2, radius * 2);
            g.setComposite(AlphaComposite.Src);
            g.setColor(Color.WHITE);
            g.fill(rr);
            g.setComposite(AlphaComposite.SrcIn);
            BufferedImage img = imageGif != null ? imageGif.frames[0] : ImageUtil.load(s.image);
            if (img != null) {
                int m = Math.min(img.getWidth(), img.getHeight());
                BufferedImage crop = img.getSubimage((img.getWidth() - m) / 2, (img.getHeight() - m) / 2, m, m);
                g.drawImage(ImageUtil.scale(crop, size, size), 0, 0, null);
            } else {
                g.setPaint(new GradientPaint(0, 0, new Color(90, 90, 110), size, size, new Color(40, 40, 60)));
                g.fillRect(0, 0, size, size);
                g.setComposite(AlphaComposite.SrcOver);
                g.setColor(new Color(255, 255, 255, 160));
                g.setFont(new Font("SansSerif", Font.BOLD, size / 6));
                String t = "ẢNH CHÍNH";
                g.drawString(t, (size - g.getFontMetrics().stringWidth(t)) / 2f, size / 2f);
            }
            g.setComposite(AlphaComposite.SrcOver);
            g.setStroke(new BasicStroke((float) Math.max(2, size * 0.008)));
            g.setColor(new Color(255, 255, 255, 110));
            g.draw(new RoundRectangle2D.Double(1, 1, size - 2, size - 2, radius * 2, radius * 2));
            g.dispose();
            imgRect.setRect(W * s.imgX / 100 - size / 2.0, H * s.imgY / 100 - size / 2.0, size, size);
        }

        /** Vẽ hiệu ứng nền. */
        private void drawBgEffects(Graphics2D g, float[] spec, double tSec) {
            switch (s.bgEffect) {
                case PARTICLE_STARS: drawStars(g, spec, tSec); break;
                case BOKEH: drawBokeh(g, spec, tSec); break;
                case VIGNETTE_PULSE: drawVignette(g, spec); break;
                case BLUR_PULSE: drawBlurPulse(g, spec, tSec); break;
                default: break;
            }
        }

        private void drawStars(Graphics2D g, float[] spec, double tSec) {
            float bass = avgBass(spec);
            for (double[] p : stars) {
                p[0] += p[2] + Math.sin(tSec * 2 + p[1] * 0.01) * 0.2;
                p[1] += p[3] * (1 + bass * 2);
                if (p[1] < -10) { p[1] = H + 10; p[0] = Math.random() * W; }
                if (p[0] < -10) p[0] = W + 10;
                if (p[0] > W + 10) p[0] = -10;
                int alpha = (int) (p[5] * 255 * (0.4 + bass * 0.6));
                alpha = Math.max(0, Math.min(255, alpha));
                g.setColor(new Color(255, 255, 255, alpha));
                g.fill(new Ellipse2D.Double(p[0] - p[4], p[1] - p[4], p[4] * 2, p[4] * 2));
            }
        }

        private void drawBokeh(Graphics2D g, float[] spec, double tSec) {
            float bass = avgBass(spec);
            for (double[] b : bokeh) {
                b[1] -= b[3] * (1 + bass * 1.5);
                if (b[1] < -b[2]) { b[1] = H + b[2]; b[0] = Math.random() * W; }
                int alpha = (int) (b[4] * 255 * (0.5 + bass * 0.5));
                alpha = Math.max(0, Math.min(255, alpha));
                g.setColor(new Color(255, 255, 255, alpha));
                g.fill(new Ellipse2D.Double(b[0] - b[2], b[1] - b[2], b[2] * 2, b[2] * 2));
            }
        }

        private void drawVignette(Graphics2D g, float[] spec) {
            float bass = avgBass(spec);
            double strength = s.bgIntensity * (0.5 + bass * 0.5);
            RadialGradientPaint grad;
            try {
                grad = new RadialGradientPaint(
                        new Point2D.Double(W / 2.0, H / 2.0),
                        (float) Math.max(W, H) * 0.7f,
                        new float[]{0.4f, 1.0f},
                        new Color[]{new Color(0, 0, 0, 0),
                                new Color(0, 0, 0, (int) (strength * 255))}
                );
            } catch (Exception e) { return; }
            g.setPaint(grad);
            g.fillRect(0, 0, W, H);
        }

        private void drawBlurPulse(Graphics2D g, float[] spec, double tSec) {
            // Vẽ bản sao bg mờ đè lên với alpha theo bass
            float bass = avgBass(spec);
            int blurR = (int) (s.bgIntensity * 20 * (1 + bass));
            BufferedImage blurred = ImageUtil.blur(bg, Math.max(1, blurR));
            g.setComposite(AlphaComposite.SrcOver.derive((float) Math.min(0.9, s.bgIntensity * (0.3 + bass * 0.7))));
            g.drawImage(blurred, 0, 0, null);
            g.setComposite(AlphaComposite.SrcOver);
        }

        /** Vẽ hiệu ứng nền động (beat zoom, flash, hue, etc.). */
        private void drawBgAnimation(Graphics2D g, float[] spec, double tSec) {
            if (s.bgAnimation == BgAnimation.NONE) return;
            boolean beat = beatDetector.detect(spec, tSec);
            if (beat) {
                switch (s.bgAnimation) {
                    case BEAT_ZOOM: beatFlash = 1.0; break;
                    case BEAT_FLASH: beatFlash = 1.0; break;
                    case HUE_SHIFT_BEAT: hueShift = (hueShift + 0.3) % 1.0; break;
                    default: break;
                }
            }
            beatFlash *= 0.92;

            switch (s.bgAnimation) {
                case BEAT_ZOOM: {
                    double zoom = 1.0 + beatFlash * 0.05;
                    int bgW = (int) (W * zoom), bgH = (int) (H * zoom);
                    g.drawImage(bg, (W - bgW) / 2, (H - bgH) / 2, bgW, bgH, null);
                    break;
                }
                case BEAT_FLASH: {
                    int alpha = (int) (beatFlash * 100);
                    g.setColor(new Color(255, 255, 255, alpha));
                    g.fillRect(0, 0, W, H);
                    break;
                }
                case BEAT_SHAKE: {
                    int dx = (int) (Math.sin(tSec * 60) * beatFlash * 8);
                    int dy = (int) (Math.cos(tSec * 47) * beatFlash * 8);
                    g.drawImage(bg, dx, dy, null);
                    break;
                }
                case COLOR_CYCLE: {
                    float hue = (float) ((tSec * 0.05) % 1.0);
                    g.setColor(new Color(Color.HSBtoRGB(hue, 0.5f, 1.0f)));
                    g.setComposite(AlphaComposite.SrcOver.derive(0.15f));
                    g.fillRect(0, 0, W, H);
                    g.setComposite(AlphaComposite.SrcOver);
                    break;
                }
                case HUE_SHIFT_BEAT: {
                    if (beatFlash > 0.1) {
                        g.setColor(new Color(Color.HSBtoRGB((float) hueShift, 0.8f, 1.0f)));
                        g.setComposite(AlphaComposite.SrcOver.derive((float) (beatFlash * 0.3)));
                        g.fillRect(0, 0, W, H);
                        g.setComposite(AlphaComposite.SrcOver);
                    }
                    break;
                }
                default: break;
            }
        }

        private static float avgBass(float[] spec) {
            float bass = 0;
            int nb = Math.min(8, spec.length);
            for (int i = 0; i < nb; i++) bass += spec[i];
            return nb > 0 ? bass / nb : 0;
        }

        /** Overlay động theo thời gian t, hỗ trợ animation & karaoke. */
        private BufferedImage buildOverlayAt(double tSec) {
            BufferedImage ov = new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = ov.createGraphics();
            ImageUtil.hints(g);
            for (TextLayer t : s.layers) {
                double alpha = t.alphaAt(tSec);
                if (alpha <= 0.001) continue;
                String[] lines = t.text.split("\n", -1);
                Font f = Fonts.get(t.font, t.bold, (float) (t.size * k));
                g.setFont(f);
                FontMetrics fm = g.getFontMetrics();
                int lh = fm.getHeight();
                double w = 0;
                for (String l : lines) w = Math.max(w, fm.stringWidth(l));
                double h = (double) lh * lines.length;
                double left = W * t.x / 100 - w / 2, top = H * t.y / 100 - h / 2;
                if (t.text.isBlank()) continue;

                // Animation offset + scale
                double offsetX = 0, offsetY = 0, scale = 1.0;
                double localT = tSec - t.startTime;
                double animDur = 0.4;
                double progress = t.startTime < 0 ? 1 : Math.min(1, localT / animDur);
                switch (t.animation) {
                    case SLIDE_UP: offsetY = (1 - easeOut(progress)) * 80; break;
                    case SLIDE_LEFT: offsetX = -(1 - easeOut(progress)) * 200; break;
                    case SLIDE_RIGHT: offsetX = (1 - easeOut(progress)) * 200; break;
                    case ZOOM_IN: scale = 0.5 + 0.5 * easeOut(progress); break;
                    case BOUNCE: scale = 1.0 + Math.sin(progress * Math.PI * 2) * 0.15 * (1 - progress); break;
                    default: break;
                }

                Graphics2D tg = (Graphics2D) g.create();
                tg.translate(W * t.x / 100 + offsetX, H * t.y / 100 + offsetY);
                tg.scale(scale, scale);
                tg.translate(-W * t.x / 100, -H * t.y / 100);

                // Shadow
                int dist = (int) Math.round(t.shadowDist * k);
                int r = Math.max(0, (int) Math.round(t.shadowBlur * k));
                if (dist > 0 || r > 0) {
                    int pad = r + Math.abs(dist) + 4;
                    int sw = (int) Math.ceil(w) + 2 * pad, sh = (int) Math.ceil(h) + 2 * pad;
                    BufferedImage shImg = new BufferedImage(sw, sh, BufferedImage.TYPE_INT_ARGB);
                    Graphics2D sg = shImg.createGraphics();
                    ImageUtil.hints(sg);
                    sg.setFont(f);
                    sg.setColor(t.shadowColor);
                    drawLines(sg, lines, sg.getFontMetrics(), pad + dist, pad + dist, w);
                    sg.dispose();
                    if (r > 0) shImg = ImageUtil.blur(shImg, r);
                    tg.setComposite(AlphaComposite.SrcOver.derive((float) (0.85 * alpha)));
                    tg.drawImage(shImg, (int) Math.round(left) - pad, (int) Math.round(top) - pad, null);
                }

                // Main text (với outline/gradient/karaoke)
                tg.setComposite(AlphaComposite.SrcOver.derive((float) alpha));
                if (t.karaoke) {
                    drawKaraoke(tg, t, tSec, f, lines, fm, left, top, w);
                } else if (t.gradient) {
                    drawGradientText(tg, t, f, lines, fm, left, top, w, alpha);
                } else {
                    if (t.outline) {
                        tg.setColor(t.outlineColor);
                        tg.setStroke(new BasicStroke(t.outlineWidth * (float) k));
                        for (String line : lines) {
                            for (int dx = -t.outlineWidth; dx <= t.outlineWidth; dx++) {
                                for (int dy = -t.outlineWidth; dy <= t.outlineWidth; dy++) {
                                    if (dx == 0 && dy == 0) continue;
                                    drawLines(tg, new String[]{line}, fm, left + dx, top + dy, w);
                                }
                            }
                        }
                    }
                    tg.setColor(t.color);
                    drawLines(tg, lines, fm, left, top, w);
                }
                tg.dispose();
            }
            g.dispose();
            return ov;
        }

        private void drawKaraoke(Graphics2D g, TextLayer t, double tSec, Font f, String[] lines,
                                 FontMetrics fm, double left, double top, double totalW) {
            if (lines.length == 1) {
                String[] words = lines[0].split(" ");
                double dur = t.endTime - t.startTime;
                double perWord = dur / Math.max(1, words.length);
                int activeWord = (int) ((tSec - t.startTime) / perWord);
                double total = 0;
                for (String w : words) total += fm.stringWidth(w + " ");
                total -= fm.stringWidth(" ");
                double x = left + (totalW - total) / 2;
                for (int i = 0; i < words.length; i++) {
                    if (i == activeWord) g.setColor(t.karaokeColor);
                    else if (i < activeWord) g.setColor(t.karaokePassedColor);
                    else g.setColor(t.color);
                    g.drawString(words[i], (float) x, (float) (top + fm.getAscent()));
                    x += fm.stringWidth(words[i] + " ");
                }
            } else {
                g.setColor(t.color);
                drawLines(g, lines, fm, left, top, totalW);
            }
        }

        private void drawGradientText(Graphics2D g, TextLayer t, Font f, String[] lines,
                                      FontMetrics fm, double left, double top, double w, double alpha) {
            int lh = fm.getHeight();
            double h = (double) lh * lines.length;
            GradientPaint gp = new GradientPaint(
                    (float) left, (float) top, t.color,
                    (float) (left + w), (float) (top + h), t.gradientColor2
            );
            g.setPaint(gp);
            drawLines(g, lines, fm, left, top, w);
        }

        private void rebuildTextBoundsFor(double tSec) {
            textBounds.clear();
            for (TextLayer t : s.layers) {
                double alpha = t.alphaAt(tSec);
                if (alpha <= 0.001) { textBounds.add(new Rectangle2D.Double(0, 0, 0, 0)); continue; }
                String[] lines = t.text.split("\n", -1);
                Font f = Fonts.get(t.font, t.bold, (float) (t.size * k));
                BufferedImage tmp = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
                Graphics2D tg = tmp.createGraphics();
                tg.setFont(f);
                FontMetrics fm = tg.getFontMetrics();
                int lh = fm.getHeight();
                double w = 0;
                for (String l : lines) w = Math.max(w, fm.stringWidth(l));
                double h = (double) lh * lines.length;
                tg.dispose();
                double left = W * t.x / 100 - w / 2, top = H * t.y / 100 - h / 2;
                textBounds.add(new Rectangle2D.Double(left, top, w, h));
            }
        }

        private static void drawLines(Graphics2D g, String[] lines, FontMetrics fm, double left, double top, double w) {
            int lh = fm.getHeight();
            for (int i = 0; i < lines.length; i++) {
                double lw = fm.stringWidth(lines[i]);
                g.drawString(lines[i], (float) (left + (w - lw) / 2), (float) (top + i * lh + fm.getAscent()));
            }
        }

        BufferedImage render(float[] spec) { return render(spec, 0); }

        BufferedImage render(float[] spec, double tSec) {
            if (coverGif != null && coverGif.frames.length > 1) buildBackground(tSec);
            Graphics2D g = canvas.createGraphics();
            ImageUtil.hints(g);

            // Vẽ nền với hiệu ứng
            if (s.bgAnimation != BgAnimation.NONE && (s.bgAnimation == BgAnimation.BEAT_SHAKE)) {
                // Đặc biệt: nền shake được vẽ bên trong drawBgAnimation
                g.setColor(Color.BLACK);
                g.fillRect(0, 0, W, H);
                drawBgAnimation(g, spec, tSec);
            } else {
                g.drawImage(bg, 0, 0, null);
                drawBgEffects(g, spec, tSec);
                drawBgAnimation(g, spec, tSec);
            }

            double pulse = 1.0;
            if (s.imagePulse) {
                float bass = avgBass(spec);
                pulse = 1.0 + bass * s.pulseAmount;
            }

            drawWave(g, spec, tSec);

            double cx = imgRect.getCenterX();
            double cy = imgRect.getCenterY();
            int drawSize = (int) Math.round(size * pulse);

            AffineTransform old = g.getTransform();
            g.translate(cx, cy);
            g.rotate(Math.toRadians(s.imgRotation));
            g.drawImage(tile, -drawSize / 2, -drawSize / 2, drawSize, drawSize, null);
            if (s.lightStreak) drawLightStreakOnTile(g, tSec, pulse);
            g.setTransform(old);

            BufferedImage ov = buildOverlayAt(tSec);
            g.drawImage(ov, 0, 0, null);
            rebuildTextBoundsFor(tSec);

            g.dispose();
            return canvas;
        }

        // === WAVE STYLES (giữ nguyên từ trước) ===
        private void drawWave(Graphics2D g, float[] spec, double tSec) {
            double cx = imgRect.getCenterX();
            double cy = imgRect.getCenterY();
            double halfSize = size / 2.0;
            switch (s.waveStyle) {
                case SIDE_BARS: drawSideBars(g, spec, cx, cy, halfSize); break;
                case MIRROR_BARS: drawMirrorBars(g, spec, cx, cy, halfSize); break;
                case CIRCULAR: drawCircular(g, spec, cx, cy, halfSize); break;
                case RADIAL_PULSE: drawRadialPulse(g, spec, cx, cy, halfSize); break;
                case NEON_RINGS: drawNeonRings(g, spec, cx, cy, halfSize); break;
            }
        }

        private void drawSideBars(Graphics2D g, float[] spec, double cx, double cy, double halfSize) {
            int nPerSide = Math.max(4, s.barsPerSide);
            double margin = size * 0.06;
            float thickness = (float) Math.max(2, size * s.barThickness / nPerSide);
            double totalH = size * 0.5;
            double startY = cy - totalH / 2.0;
            BasicStroke st = new BasicStroke(thickness, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
            BasicStroke glowSt = new BasicStroke(thickness * 2.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
            for (int side = -1; side <= 1; side += 2) {
                for (int i = 0; i < nPerSide; i++) {
                    double fi = (double) i / (nPerSide - 1);
                    int freqIdx = (int) Math.round(fi * (spec.length - 1));
                    double v = spec[freqIdx];
                    double y = startY + (i + 0.5) * (totalH / nPerSide);
                    double minLen = size * 0.02;
                    double maxLen = size * s.barMaxLen;
                    double len = minLen + v * (maxLen - minLen);
                    double edgeX = cx + side * (halfSize + margin);
                    double x1 = edgeX, x2 = edgeX + side * len;
                    Color c = s.rainbow ? Color.getHSBColor((float) fi * 0.8f, 0.75f, 1f) : s.waveColor;
                    g.setColor(new Color(c.getRed(), c.getGreen(), c.getBlue(), 50));
                    g.setStroke(glowSt);
                    g.draw(new Line2D.Double(x1, y, x2, y));
                    g.setColor(c);
                    g.setStroke(st);
                    g.draw(new Line2D.Double(x1, y, x2, y));
                }
            }
        }

        private void drawMirrorBars(Graphics2D g, float[] spec, double cx, double cy, double halfSize) {
            int nPerSide = Math.max(4, s.barsPerSide);
            double margin = size * 0.06;
            float thickness = (float) Math.max(2, size * s.barThickness / nPerSide);
            double totalH = size * 0.5;
            double startY = cy - totalH / 2.0;
            double barSpacing = totalH / nPerSide;
            BasicStroke st = new BasicStroke(thickness, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
            BasicStroke glowSt = new BasicStroke(thickness * 2.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
            for (int side = -1; side <= 1; side += 2) {
                for (int i = 0; i < nPerSide; i++) {
                    double fi = (double) i / (nPerSide - 1);
                    int freqIdx = (int) Math.round(fi * (spec.length - 1));
                    double v = spec[freqIdx];
                    double y = startY + (i + 0.5) * barSpacing;
                    double minLen = size * 0.02;
                    double maxLen = size * s.barMaxLen * 0.7;
                    double len = minLen + v * (maxLen - minLen);
                    double edgeX = cx + side * (halfSize + margin);
                    double x1 = edgeX, x2 = edgeX + side * len;
                    Color c = s.rainbow ? Color.getHSBColor((float) fi * 0.8f, 0.75f, 1f) : s.waveColor;
                    double[] ys = {y - barSpacing * 0.25, y + barSpacing * 0.25};
                    for (double yy : ys) {
                        g.setColor(new Color(c.getRed(), c.getGreen(), c.getBlue(), 50));
                        g.setStroke(glowSt);
                        g.draw(new Line2D.Double(x1, yy, x2, yy));
                        g.setColor(c);
                        g.setStroke(st);
                        g.draw(new Line2D.Double(x1, yy, x2, yy));
                    }
                }
            }
        }

        private void drawCircular(Graphics2D g, float[] spec, double cx, double cy, double halfSize) {
            int n = Math.max(32, s.barsPerSide * 4);
            double baseR = halfSize + size * 0.06;
            double minLen = size * 0.01;
            double maxLen = size * 0.15;
            float thickness = (float) Math.max(2, size * s.barThickness / 30);
            BasicStroke st = new BasicStroke(thickness, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
            BasicStroke glowSt = new BasicStroke(thickness * 2.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
            for (int i = 0; i < n; i++) {
                double angle = 2 * Math.PI * i / n - Math.PI / 2;
                double fi = (double) i / n;
                int freqIdx = (int) Math.round(fi * (spec.length - 1));
                double v = spec[freqIdx];
                double len = minLen + v * (maxLen - minLen);
                double x1 = cx + Math.cos(angle) * baseR;
                double y1 = cy + Math.sin(angle) * baseR;
                double x2 = cx + Math.cos(angle) * (baseR + len);
                double y2 = cy + Math.sin(angle) * (baseR + len);
                Color c = s.rainbow ? Color.getHSBColor((float) fi, 0.8f, 1f) : s.waveColor;
                g.setColor(new Color(c.getRed(), c.getGreen(), c.getBlue(), 50));
                g.setStroke(glowSt);
                g.draw(new Line2D.Double(x1, y1, x2, y2));
                g.setColor(c);
                g.setStroke(st);
                g.draw(new Line2D.Double(x1, y1, x2, y2));
            }
        }

        private void drawRadialPulse(Graphics2D g, float[] spec, double cx, double cy, double halfSize) {
            float bass = avgBass(spec);
            double baseR = halfSize + size * 0.05;
            for (int ring = 0; ring < 3; ring++) {
                double r = baseR + ring * size * 0.08 + bass * size * 0.12;
                int alpha = Math.max(20, 80 - ring * 25);
                Color c = s.rainbow
                        ? Color.getHSBColor(ring * 0.2f + bass * 0.3f, 0.7f, 1f)
                        : s.waveColor;
                g.setStroke(new BasicStroke((float) (size * 0.008), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.setColor(new Color(c.getRed(), c.getGreen(), c.getBlue(), alpha));
                double rr = radius + r;
                g.draw(new RoundRectangle2D.Double(cx - r, cy - r, r * 2, r * 2, rr * 2, rr * 2));
            }
        }

        private void drawNeonRings(Graphics2D g, float[] spec, double cx, double cy, double halfSize) {
            int rings = 5;
            for (int r = 0; r < rings; r++) {
                int freqIdx = Math.min(spec.length - 1, r * (spec.length / rings));
                double v = spec[freqIdx];
                double ringR = halfSize + size * 0.05 + r * size * 0.06 + v * size * 0.15;
                float thickness = (float) (size * 0.006 + v * size * 0.02);
                Color c = s.rainbow
                        ? Color.getHSBColor(r / (float) rings, 0.85f, 1f)
                        : s.waveColor;
                int alpha = (int) (60 + v * 195);
                g.setStroke(new BasicStroke(thickness * 3, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.setColor(new Color(c.getRed(), c.getGreen(), c.getBlue(), alpha / 3));
                g.draw(new Ellipse2D.Double(cx - ringR, cy - ringR, ringR * 2, ringR * 2));
                g.setStroke(new BasicStroke(thickness, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.setColor(new Color(c.getRed(), c.getGreen(), c.getBlue(), alpha));
                g.draw(new Ellipse2D.Double(cx - ringR, cy - ringR, ringR * 2, ringR * 2));
            }
        }

        private void drawLightStreakOnTile(Graphics2D g, double tSec, double pulse) {
            double interval = Math.max(0.5, s.lightStreakInterval);
            double phase = (tSec % interval) / interval;
            if (phase > 0.6) return;

            double progress = phase / 0.6;
            double drawSize = size * pulse;
            double halfSize = drawSize / 2.0;
            double diagonal = drawSize * Math.sqrt(2.0);

            double centerDist = -diagonal * 1.2 + progress * (diagonal * 2.4);
            double ux = 1.0 / Math.sqrt(2.0);
            double uy = 1.0 / Math.sqrt(2.0);
            double cxv = centerDist * ux;
            double cyv = centerDist * uy;
            double streakW = diagonal;

            int alpha = (int) (s.lightStreakOpacity * 255 * Math.sin(progress * Math.PI));
            if (alpha <= 0) return;

            Graphics2D g2 = (Graphics2D) g.create();
            ImageUtil.hints(g2);
            double scaledRadius = radius * pulse;
            RoundRectangle2D clip = new RoundRectangle2D.Double(
                    -halfSize, -halfSize, drawSize, drawSize, scaledRadius * 2, scaledRadius * 2);
            g2.setClip(clip);

            LinearGradientPaint grad;
            try {
                double startX = cxv - streakW * 0.5 * ux;
                double startY = cyv - streakW * 0.5 * uy;
                double endX = cxv + streakW * 0.5 * ux;
                double endY = cyv + streakW * 0.5 * uy;
                grad = new LinearGradientPaint(
                        new Point2D.Double(startX, startY),
                        new Point2D.Double(endX, endY),
                        new float[]{0f, 0.25f, 0.5f, 0.75f, 1f},
                        new Color[]{
                                new Color(255, 255, 255, 0),
                                new Color(255, 255, 255, alpha / 3),
                                new Color(255, 255, 255, alpha),
                                new Color(255, 255, 255, alpha / 3),
                                new Color(255, 255, 255, 0)
                        }
                );
            } catch (Exception e) { g2.dispose(); return; }

            g2.setPaint(grad);
            g2.setComposite(AlphaComposite.SrcOver.derive(0.9f));

            double perpX = 1.0 / Math.sqrt(2.0);
            double perpY = -1.0 / Math.sqrt(2.0);
            double hw = streakW * 0.5;
            double L = diagonal * 1.5;

            double ax = cxv + perpX * hw - ux * L / 2;
            double ay = cyv + perpY * hw - uy * L / 2;
            double bx = cxv - perpX * hw - ux * L / 2;
            double by = cyv - perpY * hw - uy * L / 2;
            double ccx = cxv - perpX * hw + ux * L / 2;
            double ccy = cyv - perpY * hw + uy * L / 2;
            double dx = cxv + perpX * hw + ux * L / 2;
            double dy = cyv + perpY * hw + uy * L / 2;

            Path2D path = new Path2D.Double();
            path.moveTo(ax, ay); path.lineTo(bx, by); path.lineTo(ccx, ccy); path.lineTo(dx, dy);
            path.closePath();
            g2.fill(path);

            g2.setComposite(AlphaComposite.SrcOver.derive(0.35f));
            Random rnd = new Random((long) (tSec * 60));
            for (int i = 0; i < 500; i++) {
                double t = (rnd.nextDouble() * 2 - 1) * L / 2;
                double n = (rnd.nextDouble() * 2 - 1) * hw;
                double gx = cxv + ux * t + perpX * n;
                double gy = cyv + uy * t + perpY * n;
                int a = rnd.nextInt(90) + 40;
                g2.setColor(new Color(255, 255, 255, a));
                g2.fillRect((int) gx, (int) gy, 2, 2);
            }
            g2.dispose();
        }
    }
        static class Swatch extends JComponent {
        Color color;
        Swatch(Color c, Consumer<Color> onPick) {
            color = c;
            setPreferredSize(new Dimension(70, 24));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setToolTipText("Bấm để chọn màu");
            addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    Color n = JColorChooser.showDialog(Swatch.this, "Chọn màu", color);
                    if (n != null) { color = n; repaint(); onPick.accept(n); }
                }
            });
        }
        void setColor(Color c) { color = c; repaint(); }
        @Override
        protected void paintComponent(Graphics g) {
            g.setColor(color);
            g.fillRect(0, 0, getWidth(), getHeight());
            g.setColor(Color.GRAY);
            g.drawRect(0, 0, getWidth() - 1, getHeight() - 1);
        }
    }

    static class Form extends JPanel {
        int r = 0;
        Form(String title) {
            super(new GridBagLayout());
            setBorder(BorderFactory.createTitledBorder(title));
            setAlignmentX(LEFT_ALIGNMENT);
        }
        void row(String label, JComponent c) {
            GridBagConstraints g = new GridBagConstraints();
            g.gridy = r++;
            g.insets = new Insets(2, 4, 2, 4);
            g.anchor = GridBagConstraints.WEST;
            g.fill = GridBagConstraints.HORIZONTAL;
            if (label != null) {
                g.gridx = 0; g.weightx = 0;
                add(new JLabel(label), g);
                g.gridx = 1; g.weightx = 1;
                add(c, g);
            } else {
                g.gridx = 0; g.gridwidth = 2; g.weightx = 1;
                add(c, g);
            }
        }
    }

    static class PreviewPanel extends JPanel {
        BufferedImage img;
        final Rectangle dr = new Rectangle();
        PreviewPanel() {
            setBackground(new Color(30, 30, 30));
            setPreferredSize(new Dimension(760, 520));
            setCursor(Cursor.getPredefinedCursor(Cursor.CROSSHAIR_CURSOR));
        }
        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            if (img == null) return;
            double sc = Math.min((double) getWidth() / img.getWidth(), (double) getHeight() / img.getHeight());
            int w = (int) (img.getWidth() * sc), h = (int) (img.getHeight() * sc);
            dr.setBounds((getWidth() - w) / 2, (getHeight() - h) / 2, w, h);
            Graphics2D g2 = (Graphics2D) g;
            g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g2.drawImage(img, dr.x, dr.y, dr.width, dr.height, null);
        }
    }

    static class MainFrame extends JFrame {
        final Settings s = new Settings();
        final DefaultListModel<TextLayer> layerModel = new DefaultListModel<>();
        final JList<TextLayer> layerList = new JList<>(layerModel);
        boolean loading = false;

        Audio previewAudio;
        Analyzer previewAnalyzer;
        Renderer lastRenderer;
        Clip previewClip;
        File lastAudioFile;
        double audioDuration = 0;

        final PreviewPanel preview = new PreviewPanel();
        final JSlider timeline = new JSlider(0, 1000, 0);
        final JLabel timeLabel = new JLabel("0.0 / 0.0 s");
        final JTextArea logArea = new JTextArea(5, 40);
        final JProgressBar bar = new JProgressBar(0, 100);
        final JButton exportBtn = new JButton("▶  Xuất video…");
        final JButton cancelBtn = new JButton("Hủy");
        final JButton playBtn = new JButton("▶ Phát");
        final JButton stopBtn = new JButton("■ Dừng");
        final javax.swing.Timer refreshTimer;
        javax.swing.Timer playTimer;
        long playStartNanos;
        double playStartSec;
        boolean playing = false;
        ExportTask task;

        JTextField ffmpegField, coverField, imageField, audioField;
        JCheckBox defCover, chkRainbow, chkBold, chkPulse, chkStreak;
        JSlider sImgX, sImgY, sImgSize, sCorner, sDim, sBarsPerSide, sBarLen, sBarThick,
                sPulse, sStreakInt, sStreakOp, sTx, sTy, sBgIntensity;
        JLabel lblRot;
        Swatch swWave, swText, swShadow, swOutline, swGrad2, swKaraoke;
        JTextArea taText;
        JComboBox<String> cbFont;
        JComboBox<WaveStyle> cbWaveStyle;
        JComboBox<BgEffect> cbBgEffect;
        JComboBox<BgAnimation> cbBgAnimation;
        JComboBox<LyricAnim> cbLyricAnim;
        JComboBox<String> cbTypo;
        JSpinner spSize, spDist, spBlur, spStart, spEnd, spOutlineW;
        JCheckBox chkTimed, chkOutline, chkGradient, chkKaraoke;
        JButton btnCaptureStart, btnCaptureEnd;
        JButton btnImportLRC, btnExportLRC, btnPasteLyrics;
        final List<JComponent> textEditors = new ArrayList<>();

        MainFrame() {
            super("SpyVideoGen – TikTok / Facebook / YouTube");
            Fonts.load();
            setDefaultCloseOperation(EXIT_ON_CLOSE);
            refreshTimer = new javax.swing.Timer(40, e -> refreshPreview());
            refreshTimer.setRepeats(false);
            playTimer = new javax.swing.Timer(33, e -> tickPreview());
            playTimer.setRepeats(true);

            try {
                s.waveColor = new Color(Integer.parseInt(Cfg.get("waveColor", "" + s.waveColor.getRGB())));
            } catch (NumberFormatException ignored) {}
            String dc = Cfg.get("defaultCover", null);
            if (dc != null && new File(dc).isFile()) s.cover = new File(dc);

            String df = Fonts.names().get(0);
            TextLayer t1 = new TextLayer();
            t1.text = "Tên bài hát";
            t1.font = df;
            t1.size = 76;
            t1.startTime = 0;
            t1.endTime = 3;
            TextLayer t2 = new TextLayer();
            t2.text = "Ca sĩ / Nghệ sĩ";
            t2.font = df;
            t2.size = 46;
            t2.bold = false;
            t2.startTime = 3;
            t2.endTime = 6;
            layerModel.addElement(t1);
            layerModel.addElement(t2);

            JPanel content = new JPanel();
            content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));
            content.add(buildPlatformPanel());
            content.add(buildFilesPanel());
            content.add(buildLayoutPanel());
            content.add(buildBgEffectsPanel());
            content.add(buildBgAnimationPanel());
            content.add(buildLyricsPanel());
            JPanel holder = new JPanel(new BorderLayout());
            holder.add(content, BorderLayout.NORTH);
            JScrollPane left = new JScrollPane(holder, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
                    ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
            left.getVerticalScrollBar().setUnitIncrement(16);
            left.setPreferredSize(new Dimension(450, 700));

            JPanel center = new JPanel(new BorderLayout(0, 4));
            center.add(preview, BorderLayout.CENTER);
            JPanel tl = new JPanel(new BorderLayout(6, 0));
            tl.add(new JLabel("  Thời điểm:"), BorderLayout.WEST);
            JPanel playPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
            playBtn.setEnabled(false);
            stopBtn.setEnabled(false);
            playPanel.add(playBtn);
            playPanel.add(stopBtn);
            tl.add(playPanel, BorderLayout.EAST);
            timeline.setEnabled(false);
            timeline.setValue(0);
            timeline.setPaintTicks(true);
            timeline.addChangeListener(e -> {
                if (!loading) {
                    if (playing) pausePreview();
                    updateTimeLabel();
                    schedule();
                }
            });
            JPanel timelinePanel = new JPanel(new BorderLayout(4, 0));
            timelinePanel.add(timeline, BorderLayout.CENTER);
            timeLabel.setPreferredSize(new Dimension(110, 20));
            timeLabel.setHorizontalAlignment(SwingConstants.RIGHT);
            timelinePanel.add(timeLabel, BorderLayout.EAST);
            tl.add(timelinePanel, BorderLayout.CENTER);
            center.add(tl, BorderLayout.SOUTH);
            setupPreviewMouse();

            playBtn.addActionListener(e -> togglePlay());
            stopBtn.addActionListener(e -> stopPreview());

            JPanel south = new JPanel(new BorderLayout(6, 4));
            JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
            cancelBtn.setEnabled(false);
            btns.add(cancelBtn);
            btns.add(exportBtn);
            JPanel pb = new JPanel(new BorderLayout(6, 0));
            bar.setStringPainted(true);
            pb.add(bar, BorderLayout.CENTER);
            pb.add(btns, BorderLayout.EAST);
            south.add(pb, BorderLayout.NORTH);
            logArea.setEditable(false);
            logArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
            south.add(new JScrollPane(logArea), BorderLayout.CENTER);
            south.setBorder(BorderFactory.createEmptyBorder(4, 6, 6, 6));
            exportBtn.addActionListener(e -> startExport());
            cancelBtn.addActionListener(e -> {
                if (task != null) {
                    task.cancel(true);
                    if (task.proc != null) task.proc.destroy();
                }
            });

            JPanel right = new JPanel(new BorderLayout(0, 4));
            right.add(center, BorderLayout.CENTER);
            right.add(south, BorderLayout.SOUTH);

            JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, left, right);
            split.setResizeWeight(0);
            setContentPane(split);

            applyPlatformDefaults();
            if (layerModel.size() > 0) layerList.setSelectedIndex(0);
            log("Sẵn sàng. Click vào khung xem trước để thêm chữ nhanh tại vị trí đó.");
            log("Nếu chưa có FFmpeg hãy cài đặt (https://ffmpeg.org) hoặc chọn đường dẫn ffmpeg ở mục 1.");
            if (Fonts.custom.isEmpty())
                log("Chưa thấy font nào trong thư mục ./fonts – đang dùng font hệ thống.");
            pack();
            setLocationRelativeTo(null);
        }

        JPanel buildPlatformPanel() {
            Form f = new Form("1. Nền tảng & xuất file");
            JComboBox<Platform> cb = new JComboBox<>(Platform.values());
            cb.setSelectedItem(s.platform);
            cb.addActionListener(e -> {
                if (loading) return;
                s.platform = (Platform) cb.getSelectedItem();
                applyPlatformDefaults();
            });
            f.row("Nền tảng:", cb);
            JComboBox<Integer> fps = new JComboBox<>(new Integer[]{24, 30, 60});
            fps.setSelectedItem(30);
            fps.addActionListener(e -> s.fps = (Integer) fps.getSelectedItem());
            f.row("FPS:", fps);
            JSpinner mx = new JSpinner(new SpinnerNumberModel(0, 0, 36000, 5));
            mx.addChangeListener(e -> s.maxSeconds = (Integer) mx.getValue());
            f.row("Giới hạn thời lượng (giây, 0 = hết bài):", mx);
            ffmpegField = new JTextField(Cfg.get("ffmpeg", "ffmpeg"));
            f.row("FFmpeg:", pick(ffmpegField, null, null, x -> Cfg.set("ffmpeg", x.getAbsolutePath()), true));
            return f;
        }

        JPanel buildFilesPanel() {
            Form f = new Form("2. Ảnh & nhạc đầu vào");
            coverField = new JTextField(s.cover == null ? "" : s.cover.getAbsolutePath());
            f.row("Ảnh bìa (JPG/PNG/GIF):", pick(coverField, "Ảnh",
                    new String[]{"jpg", "jpeg", "png", "bmp", "gif", "webp", "jfif"},
                    x -> { s.cover = x; updateDefCoverCheck(); schedule(); }, true));
            defCover = new JCheckBox("Đặt ảnh bìa này làm mặc định cho các video sau");
            defCover.addActionListener(e -> {
                if (loading) return;
                if (defCover.isSelected()) {
                    if (s.cover == null) { defCover.setSelected(false); return; }
                    Cfg.set("defaultCover", s.cover.getAbsolutePath());
                    log("Đã đặt ảnh bìa mặc định: " + s.cover.getName());
                } else {
                    Cfg.set("defaultCover", null);
                    log("Đã bỏ ảnh bìa mặc định.");
                }
            });
            JButton useDef = new JButton("Dùng lại ảnh mặc định");
            useDef.addActionListener(e -> {
                String d = Cfg.get("defaultCover", null);
                if (d != null && new File(d).isFile()) {
                    s.cover = new File(d);
                    coverField.setText(s.cover.getAbsolutePath());
                    updateDefCoverCheck();
                    schedule();
                } else log("Chưa có ảnh bìa mặc định.");
            });
            JPanel dp = new JPanel(new BorderLayout(6, 0));
            dp.add(defCover, BorderLayout.CENTER);
            dp.add(useDef, BorderLayout.EAST);
            f.row(null, dp);
            imageField = new JTextField(s.image == null ? "" : s.image.getAbsolutePath());
            f.row("Ảnh chính (vuông/GIF):", pick(imageField, "Ảnh",
                    new String[]{"jpg", "jpeg", "png", "bmp", "gif", "webp"},
                    x -> { s.image = x; schedule(); }, true));
            audioField = new JTextField(s.audio == null ? "" : s.audio.getAbsolutePath());
            f.row("File nhạc:", pick(audioField, "Âm thanh",
                    new String[]{"mp3", "wav", "flac", "m4a", "aac", "ogg", "opus", "wma"},
                    x -> {
                        if (lastAudioFile != null && lastAudioFile.equals(x)) return;
                        s.audio = x;
                        loadPreviewAudio();
                    }, true));
            updateDefCoverCheck();
            return f;
        }

        JPanel buildLayoutPanel() {
            Form f = new Form("3. Ảnh chính & sóng nhạc");
            sImgX = slider(0, 1000, 250, v -> s.imgX = v / 10.0);
            sImgY = slider(0, 1000, 500, v -> s.imgY = v / 10.0);
            sImgSize = slider(10, 65, 42, v -> { s.imgSize = v; updateImgPosLimits(); });
            sCorner = slider(0, 50, s.corner, v -> s.corner = v);
            sDim = slider(0, 90, s.dim, v -> s.dim = v);

            JPanel rotPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
            JButton btnRotL = new JButton("↺ -90°");
            JButton btnRotR = new JButton("↻ +90°");
            JButton btnRotReset = new JButton("0°");
            lblRot = new JLabel("0°");
            lblRot.setPreferredSize(new Dimension(50, 20));
            btnRotL.addActionListener(e -> {
                s.imgRotation -= 90;
                if (s.imgRotation < -180) s.imgRotation += 360;
                lblRot.setText((int) s.imgRotation + "°");
                updateImgPosLimits();
                schedule();
            });
            btnRotR.addActionListener(e -> {
                s.imgRotation += 90;
                if (s.imgRotation > 180) s.imgRotation -= 360;
                lblRot.setText((int) s.imgRotation + "°");
                updateImgPosLimits();
                schedule();
            });
            btnRotReset.addActionListener(e -> {
                s.imgRotation = 0;
                lblRot.setText("0°");
                updateImgPosLimits();
                schedule();
            });
            rotPanel.add(btnRotL); rotPanel.add(btnRotR); rotPanel.add(btnRotReset); rotPanel.add(lblRot);

            cbWaveStyle = new JComboBox<>(WaveStyle.values());
            cbWaveStyle.setSelectedItem(s.waveStyle);
            cbWaveStyle.addActionListener(e -> {
                s.waveStyle = (WaveStyle) cbWaveStyle.getSelectedItem();
                schedule();
            });

            sBarsPerSide = slider(4, 40, s.barsPerSide, v -> s.barsPerSide = v);
            sBarLen = slider(5, 50, (int) Math.round(s.barMaxLen * 100), v -> s.barMaxLen = v / 100.0);
            sBarThick = slider(10, 100, (int) Math.round(s.barThickness * 100), v -> s.barThickness = v / 100.0);

            f.row("Vị trí ảnh X (%):", sImgX);
            f.row("Vị trí ảnh Y (%):", sImgY);
            f.row("Kích thước ảnh (%):", sImgSize);
            f.row("Bo góc (%):", sCorner);
            f.row("Làm tối ảnh bìa (%):", sDim);
            f.row("Xoay ảnh:", rotPanel);
            f.row("Kiểu sóng nhạc:", cbWaveStyle);
            f.row("Số thanh mỗi bên:", sBarsPerSide);
            f.row("Chiều dài sóng (%):", sBarLen);
            f.row("Độ dày sóng (%):", sBarThick);

            chkPulse = new JCheckBox("Ảnh phồng theo nhạc (zoom)", s.imagePulse);
            chkPulse.addActionListener(e -> { s.imagePulse = chkPulse.isSelected(); schedule(); });
            f.row(null, chkPulse);
            sPulse = slider(0, 200, (int) Math.round(s.pulseAmount * 1000), v -> s.pulseAmount = v / 1000.0);
            f.row("Độ phồng ảnh (0..200 = 0..20%):", sPulse);

            chkStreak = new JCheckBox("Vệt sáng nhiễu chạy chéo", s.lightStreak);
            chkStreak.addActionListener(e -> { s.lightStreak = chkStreak.isSelected(); schedule(); });
            f.row(null, chkStreak);
            sStreakInt = slider(10, 100, (int) Math.round(s.lightStreakInterval * 10), v -> s.lightStreakInterval = v / 10.0);
            sStreakOp = slider(5, 100, (int) Math.round(s.lightStreakOpacity * 100), v -> s.lightStreakOpacity = v / 100.0);
            f.row("Chu kỳ vệt sáng (giây x10):", sStreakInt);
            f.row("Độ mờ vệt sáng (%):", sStreakOp);

            swWave = new Swatch(s.waveColor, c -> {
                s.waveColor = c;
                Cfg.set("waveColor", "" + c.getRGB());
                schedule();
            });
            chkRainbow = new JCheckBox("Màu cầu vồng");
            chkRainbow.addActionListener(e -> { s.rainbow = chkRainbow.isSelected(); schedule(); });
            JPanel cp = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
            cp.add(swWave); cp.add(chkRainbow);
            f.row("Màu sóng nhạc:", cp);
            f.row(null, new JLabel("<html><i>💡 Click vào khung xem trước để thêm chữ nhanh tại vị trí đó.</i></html>"));
            return f;
        }

        JPanel buildBgEffectsPanel() {
            Form f = new Form("4. Background Effects");
            cbBgEffect = new JComboBox<>(BgEffect.values());
            cbBgEffect.setSelectedItem(s.bgEffect);
            cbBgEffect.addActionListener(e -> {
                s.bgEffect = (BgEffect) cbBgEffect.getSelectedItem();
                schedule();
            });
            f.row("Hiệu ứng nền:", cbBgEffect);

            sBgIntensity = slider(0, 100, (int) Math.round(s.bgIntensity * 100), v -> s.bgIntensity = v / 100.0);
            f.row("Cường độ (%):", sBgIntensity);

            f.row(null, new JLabel("<html><i>Particle stars, bokeh, vignette, blur pulse...</i></html>"));
            return f;
        }

        JPanel buildBgAnimationPanel() {
            Form f = new Form("5. Background Animation");
            cbBgAnimation = new JComboBox<>(BgAnimation.values());
            cbBgAnimation.setSelectedItem(s.bgAnimation);
            cbBgAnimation.addActionListener(e -> {
                s.bgAnimation = (BgAnimation) cbBgAnimation.getSelectedItem();
                schedule();
            });
            f.row("Hiệu ứng beat:", cbBgAnimation);
            f.row(null, new JLabel("<html><i>Zoom, flash, shake, color cycle theo beat.</i></html>"));
            return f;
        }

        JPanel buildLyricsPanel() {
            Form f = new Form("6. Lời bài hát / Typography");

            JLabel hint = new JLabel("<html><i>💡 Click vào khung xem trước để thêm chữ nhanh tại vị trí đó.</i></html>");
            hint.setForeground(new Color(100, 150, 200));
            f.row(null, hint);

            // Typography preset
            JPanel typoRow = new JPanel(new BorderLayout(6, 0));
            cbTypo = new JComboBox<>(TYPO_PRESETS.stream().map(p -> p.name).toArray(String[]::new));
            cbTypo.setSelectedIndex(-1);
            cbTypo.addActionListener(e -> {
                int idx = cbTypo.getSelectedIndex();
                if (idx < 0) return;
                TextLayer t = layerList.getSelectedValue();
                if (t == null) {
                    log("Chọn một lớp chữ trước khi áp dụng preset.");
                    return;
                }
                TYPO_PRESETS.get(idx).applyTo(t);
                loadLayerToEditor();
                schedule();
            });
            typoRow.add(cbTypo, BorderLayout.CENTER);
            f.row("Preset chữ:", typoRow);

            // Import/export LRC
            btnImportLRC = new JButton("📥 Import .LRC");
            btnExportLRC = new JButton("📤 Export .LRC");
            btnPasteLyrics = new JButton("📋 Dán lời");
            btnImportLRC.addActionListener(e -> importLRC());
            btnExportLRC.addActionListener(e -> exportLRC());
            btnPasteLyrics.addActionListener(e -> pasteLyrics());
            JPanel lrcRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
            lrcRow.add(btnImportLRC); lrcRow.add(btnExportLRC); lrcRow.add(btnPasteLyrics);
            f.row("Lời (LRC):", lrcRow);

            // Layer list
            layerList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            layerList.addListSelectionListener(e -> { if (!e.getValueIsAdjusting()) loadLayerToEditor(); });
            JScrollPane sp = new JScrollPane(layerList);
            sp.setPreferredSize(new Dimension(200, 70));
            JButton add = new JButton("+ Thêm");
            JButton del = new JButton("– Xóa");
            add.addActionListener(e -> {
                TextLayer t = new TextLayer();
                t.font = Fonts.names().get(0);
                t.x = s.platform.textX;
                t.y = Math.min(95, s.platform.textY + layerModel.size() * s.platform.textStep);
                double cur = getCurrentTime();
                t.startTime = cur;
                t.endTime = cur + 3;
                layerModel.addElement(t);
                layerList.setSelectedIndex(layerModel.size() - 1);
                schedule();
            });
            del.addActionListener(e -> {
                int i = layerList.getSelectedIndex();
                if (i >= 0) {
                    layerModel.remove(i);
                    if (layerModel.size() > 0) layerList.setSelectedIndex(Math.min(i, layerModel.size() - 1));
                    else loadLayerToEditor();
                    schedule();
                }
            });
            JPanel bp = new JPanel(new GridLayout(0, 1, 0, 4));
            bp.add(add); bp.add(del);
            JPanel top = new JPanel(new BorderLayout(6, 0));
            top.add(sp, BorderLayout.CENTER);
            top.add(bp, BorderLayout.EAST);
            f.row(null, top);

            // Content
            taText = new JTextArea(2, 20);
            taText.getDocument().addDocumentListener(new DocumentListener() {
                void ch() {
                    edit(t -> {
                        t.text = taText.getText();
                        int i = layerList.getSelectedIndex();
                        if (i >= 0) layerModel.setElementAt(t, i);
                    });
                }
                public void insertUpdate(DocumentEvent e) { ch(); }
                public void removeUpdate(DocumentEvent e) { ch(); }
                public void changedUpdate(DocumentEvent e) { ch(); }
            });
            f.row("Nội dung:", new JScrollPane(taText));

            // Font
            cbFont = new JComboBox<>(Fonts.names().toArray(new String[0]));
            cbFont.addActionListener(e -> edit(t -> t.font = (String) cbFont.getSelectedItem()));
            f.row("Font:", cbFont);

            // Size, bold
            spSize = spinner(76, 8, 500, 2, v -> edit(t -> t.size = v));
            chkBold = new JCheckBox("In đậm");
            chkBold.addActionListener(e -> edit(t -> t.bold = chkBold.isSelected()));
            JPanel sz = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
            sz.add(spSize); sz.add(new JLabel("px")); sz.add(chkBold);
            f.row("Cỡ chữ:", sz);

            // Color, shadow
            swText = new Swatch(Color.WHITE, c -> edit(t -> t.color = c));
            swShadow = new Swatch(Color.BLACK, c -> edit(t -> t.shadowColor = c));
            JPanel cl = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
            cl.add(new JLabel("Chữ:")); cl.add(swText);
            cl.add(new JLabel("Shadow:")); cl.add(swShadow);
            f.row("Màu:", cl);

            // Shadow dist/blur
            spDist = spinner(4, 0, 60, 1, v -> edit(t -> t.shadowDist = v));
            spBlur = spinner(5, 0, 60, 1, v -> edit(t -> t.shadowBlur = v));
            JPanel sh = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
            sh.add(new JLabel("Lệch:")); sh.add(spDist);
            sh.add(new JLabel("Mờ:")); sh.add(spBlur);
            f.row("Shadow:", sh);

            // Outline
            chkOutline = new JCheckBox("Viền chữ");
            chkOutline.addActionListener(e -> edit(t -> {
                t.outline = chkOutline.isSelected();
                t.outlineWidth = (Integer) spOutlineW.getValue();
                t.outlineColor = swOutline.color;
            }));
            swOutline = new Swatch(Color.BLACK, c -> edit(t -> t.outlineColor = c));
            spOutlineW = spinner(4, 1, 20, 1, v -> edit(t -> t.outlineWidth = v));
            JPanel outRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
            outRow.add(chkOutline); outRow.add(swOutline); outRow.add(spOutlineW);
            f.row("Outline:", outRow);

            // Gradient
            chkGradient = new JCheckBox("Gradient màu");
            chkGradient.addActionListener(e -> edit(t -> t.gradient = chkGradient.isSelected()));
            swGrad2 = new Swatch(new Color(255, 100, 200), c -> edit(t -> t.gradientColor2 = c));
            JPanel gradRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
            gradRow.add(chkGradient);
            gradRow.add(new JLabel("Màu 2:"));
            gradRow.add(swGrad2);
            f.row("Gradient:", gradRow);

            // Karaoke
            chkKaraoke = new JCheckBox("Karaoke (tô sáng từ đang hát)");
            chkKaraoke.addActionListener(e -> edit(t -> t.karaoke = chkKaraoke.isSelected()));
            swKaraoke = new Swatch(new Color(255, 220, 0), c -> edit(t -> t.karaokeColor = c));
            JPanel kRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
            kRow.add(chkKaraoke);
            kRow.add(new JLabel("Màu:")); kRow.add(swKaraoke);
            f.row(null, kRow);

            // Animation
            cbLyricAnim = new JComboBox<>(LyricAnim.values());
            cbLyricAnim.addActionListener(e -> edit(t -> t.animation = (LyricAnim) cbLyricAnim.getSelectedItem()));
            f.row("Hiệu ứng chữ:", cbLyricAnim);

            // Timing
            chkTimed = new JCheckBox("Giới hạn thời gian hiển thị");
            chkTimed.addActionListener(e -> {
                if (loading) return;
                TextLayer t = layerList.getSelectedValue();
                if (t == null) return;
                if (chkTimed.isSelected()) {
                    t.startTime = Math.max(0, getCurrentTime());
                    t.endTime = t.startTime + 3;
                    spStart.setEnabled(true); spEnd.setEnabled(true);
                } else {
                    t.startTime = -1; t.endTime = -1;
                    spStart.setEnabled(false); spEnd.setEnabled(false);
                }
                loading = true;
                spStart.setValue((t.startTime < 0 ? 0 : t.startTime));
                spEnd.setValue((t.endTime < 0 ? 0 : t.endTime));
                loading = false;
                refreshLayerList();
                schedule();
            });
            spStart = new JSpinner(new SpinnerNumberModel(0.0, 0.0, 36000.0, 0.1));
            spEnd = new JSpinner(new SpinnerNumberModel(0.0, 0.0, 36000.0, 0.1));
            spStart.addChangeListener(e -> {
                if (loading) return;
                TextLayer t = layerList.getSelectedValue();
                if (t == null) return;
                t.startTime = ((Number) spStart.getValue()).doubleValue();
                if (t.endTime < t.startTime) t.endTime = t.startTime + 0.5;
                refreshLayerList();
                schedule();
            });
            spEnd.addChangeListener(e -> {
                if (loading) return;
                TextLayer t = layerList.getSelectedValue();
                if (t == null) return;
                t.endTime = ((Number) spEnd.getValue()).doubleValue();
                if (t.endTime < t.startTime) t.startTime = Math.max(0, t.endTime - 0.5);
                refreshLayerList();
                schedule();
            });
            btnCaptureStart = new JButton("⏱ Lấy mốc bắt đầu");
            btnCaptureEnd = new JButton("⏱ Lấy mốc kết thúc");
            btnCaptureStart.addActionListener(e -> {
                TextLayer t = layerList.getSelectedValue();
                if (t == null) return;
                t.startTime = getCurrentTime();
                if (t.endTime <= t.startTime) t.endTime = t.startTime + 1;
                loading = true;
                spStart.setValue(t.startTime); spEnd.setValue(t.endTime);
                loading = false;
                refreshLayerList();
                schedule();
            });
            btnCaptureEnd.addActionListener(e -> {
                TextLayer t = layerList.getSelectedValue();
                if (t == null) return;
                t.endTime = getCurrentTime();
                if (t.endTime <= t.startTime) t.startTime = Math.max(0, t.endTime - 1);
                loading = true;
                spStart.setValue(t.startTime); spEnd.setValue(t.endTime);
                loading = false;
                refreshLayerList();
                schedule();
            });
            JPanel timeRow1 = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
            timeRow1.add(new JLabel("Bắt đầu:"));
            timeRow1.add(spStart); timeRow1.add(btnCaptureStart);
            JPanel timeRow2 = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
            timeRow2.add(new JLabel("Kết thúc:"));
            timeRow2.add(spEnd); timeRow2.add(btnCaptureEnd);
            JPanel timePanel = new JPanel(new GridLayout(0, 1, 2, 2));
            timePanel.add(timeRow1); timePanel.add(timeRow2);
            f.row("Thời gian:", timePanel);
            f.row(null, chkTimed);

            // Position
            sTx = slider(0, 1000, 500, v -> {
                TextLayer t = layerList.getSelectedValue();
                if (t != null) t.x = v / 10.0;
            });
            sTy = slider(0, 1000, 500, v -> {
                TextLayer t = layerList.getSelectedValue();
                if (t != null) t.y = v / 10.0;
            });
            f.row("Vị trí X (%):", sTx);
            f.row("Vị trí Y (%):", sTy);

            textEditors.addAll(List.of(taText, cbFont, spSize, chkBold, swText, swShadow,
                    spDist, spBlur, sTx, sTy, chkOutline, swOutline, spOutlineW,
                    chkGradient, swGrad2, chkKaraoke, swKaraoke, cbLyricAnim));
            return f;
        }
            JSlider slider(int min, int max, int val, IntConsumer cb) {
            JSlider sl = new JSlider(min, max, val);
            sl.addChangeListener(e -> {
                if (loading) return;
                cb.accept(sl.getValue());
                schedule();
            });
            return sl;
        }

        JSpinner spinner(int v, int min, int max, int step, IntConsumer cb) {
            JSpinner sp = new JSpinner(new SpinnerNumberModel(v, min, max, step));
            sp.addChangeListener(e -> { if (!loading) cb.accept((Integer) sp.getValue()); });
            return sp;
        }

        JPanel pick(JTextField fld, String desc, String[] exts, Consumer<File> cb, boolean showFullPath) {
            fld.setEditable(true);
            Runnable openChooser = () -> {
                JFileChooser fc = new JFileChooser(Cfg.get("lastDir", null));
                if (exts != null) fc.setFileFilter(new FileNameExtensionFilter(desc, exts));
                if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
                    File x = fc.getSelectedFile();
                    Cfg.set("lastDir", x.getParent());
                    fld.setText(showFullPath ? x.getAbsolutePath() : x.getName());
                    cb.accept(x);
                }
            };
            JButton b = new JButton("Chọn…");
            b.addActionListener(e -> openChooser.run());
            fld.addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    if (SwingUtilities.isLeftMouseButton(e)) {
                        if (e.getClickCount() == 2) fld.requestFocusInWindow();
                        else openChooser.run();
                    }
                }
            });
            Runnable apply = () -> {
                String txt = fld.getText().trim();
                if (txt.isEmpty()) return;
                File f = new File(txt);
                if (f.isFile()) cb.accept(f);
                else if (showFullPath) {
                    String lastDir = Cfg.get("lastDir", null);
                    if (lastDir != null) {
                        File alt = new File(lastDir, txt);
                        if (alt.isFile()) { fld.setText(alt.getAbsolutePath()); cb.accept(alt); }
                    }
                }
            };
            fld.addActionListener(e -> apply.run());
            fld.addFocusListener(new FocusAdapter() {
                @Override
                public void focusLost(FocusEvent e) { apply.run(); }
            });
            JPanel p = new JPanel(new BorderLayout(4, 0));
            p.add(fld, BorderLayout.CENTER);
            p.add(b, BorderLayout.EAST);
            return p;
        }

        void updateDefCoverCheck() {
            if (defCover == null) return;
            loading = true;
            String d = Cfg.get("defaultCover", null);
            defCover.setSelected(d != null && s.cover != null && new File(d).equals(s.cover));
            loading = false;
        }

        void updateImgPosLimits() {
            double rot = Math.toRadians(s.imgRotation);
            double c = Math.abs(Math.cos(rot));
            double sn = Math.abs(Math.sin(rot));
            double factor = c + sn;
            double ref = Math.min(s.platform.w, s.platform.h);
            double sizePxW = ref * s.imgSize / 100.0 * factor;
            double sizePxH = ref * s.imgSize / 100.0 * factor;
            double minX = sizePxW / 2.0 / s.platform.w * 100;
            double maxX = 100 - minX;
            double minY = sizePxH / 2.0 / s.platform.h * 100;
            double maxY = 100 - minY;
            if (minX > maxX) { minX = 50; maxX = 50; }
            if (minY > maxY) { minY = 50; maxY = 50; }
            int sMinX = (int) Math.round(minX * 10);
            int sMaxX = (int) Math.round(maxX * 10);
            int sMinY = (int) Math.round(minY * 10);
            int sMaxY = (int) Math.round(maxY * 10);
            loading = true;
            sImgX.setMinimum(sMinX); sImgX.setMaximum(sMaxX);
            if (sImgX.getValue() < sMinX) sImgX.setValue(sMinX);
            if (sImgX.getValue() > sMaxX) sImgX.setValue(sMaxX);
            s.imgX = sImgX.getValue() / 10.0;
            sImgY.setMinimum(sMinY); sImgY.setMaximum(sMaxY);
            if (sImgY.getValue() < sMinY) sImgY.setValue(sMinY);
            if (sImgY.getValue() > sMaxY) sImgY.setValue(sMaxY);
            s.imgY = sImgY.getValue() / 10.0;
            loading = false;
        }

        void refreshLayerList() {
            int idx = layerList.getSelectedIndex();
            layerList.repaint();
            if (idx >= 0) layerList.ensureIndexIsVisible(idx);
        }

        void edit(Consumer<TextLayer> c) {
            if (loading) return;
            TextLayer t = layerList.getSelectedValue();
            if (t == null) return;
            c.accept(t);
            schedule();
        }

        void loadLayerToEditor() {
            TextLayer t = layerList.getSelectedValue();
            for (JComponent c : textEditors) c.setEnabled(t != null);
            if (t == null) {
                chkTimed.setEnabled(false);
                spStart.setEnabled(false); spEnd.setEnabled(false);
                btnCaptureStart.setEnabled(false); btnCaptureEnd.setEnabled(false);
                return;
            }
            chkTimed.setEnabled(true);
            btnCaptureStart.setEnabled(true); btnCaptureEnd.setEnabled(true);
            loading = true;
            taText.setText(t.text);
            cbFont.setSelectedItem(t.font);
            spSize.setValue(t.size);
            chkBold.setSelected(t.bold);
            swText.setColor(t.color);
            swShadow.setColor(t.shadowColor);
            spDist.setValue(t.shadowDist);
            spBlur.setValue(t.shadowBlur);
            chkOutline.setSelected(t.outline);
            swOutline.setColor(t.outlineColor);
            spOutlineW.setValue(t.outlineWidth);
            chkGradient.setSelected(t.gradient);
            swGrad2.setColor(t.gradientColor2);
            chkKaraoke.setSelected(t.karaoke);
            swKaraoke.setColor(t.karaokeColor);
            cbLyricAnim.setSelectedItem(t.animation);
            sTx.setValue((int) Math.round(t.x * 10));
            sTy.setValue((int) Math.round(t.y * 10));
            boolean timed = t.startTime >= 0;
            chkTimed.setSelected(timed);
            spStart.setEnabled(timed); spEnd.setEnabled(timed);
            spStart.setValue(timed ? t.startTime : 0);
            spEnd.setValue(timed ? t.endTime : 0);
            loading = false;
        }

        void applyPlatformDefaults() {
            Platform p = s.platform;
            loading = true;
            s.imgX = p.imgX;
            s.imgY = p.imgY;
            s.imgSize = p.imgSize;
            sImgSize.setValue((int) Math.round(p.imgSize));
            loading = false;
            updateImgPosLimits();
            loading = true;
            sImgX.setValue((int) Math.round(p.imgX * 10));
            sImgY.setValue((int) Math.round(p.imgY * 10));
            s.imgX = sImgX.getValue() / 10.0;
            s.imgY = sImgY.getValue() / 10.0;
            for (int i = 0; i < layerModel.size(); i++) {
                TextLayer t = layerModel.get(i);
                t.x = p.textX;
                t.y = Math.min(95, p.textY + i * p.textStep);
            }
            loading = false;
            loadLayerToEditor();
            schedule();
        }

        void schedule() { refreshTimer.restart(); }

        void log(String m) {
            logArea.append(m + "\n");
            logArea.setCaretPosition(logArea.getDocument().getLength());
        }

        String ffmpeg() {
            String f = ffmpegField.getText().trim();
            return f.isEmpty() ? "ffmpeg" : f;
        }

        void syncLayers() { s.layers = Collections.list(layerModel.elements()); }

        double getCurrentTime() {
            if (audioDuration <= 0) return 0;
            return timeline.getValue() / 1000.0 * audioDuration;
        }

        void updateTimeLabel() {
            double cur = getCurrentTime();
            timeLabel.setText(String.format("%.1f / %.1f s", cur, audioDuration));
        }

        void refreshPreview() {
            syncLayers();
            double kk = 900.0 / Math.max(s.platform.w, s.platform.h);
            int pw = Math.max(2, (int) (s.platform.w * kk)), ph = Math.max(2, (int) (s.platform.h * kk));
            try {
                lastRenderer = new Renderer(s, pw, ph);
                float[] spec = Analyzer.demo();
                double t = getCurrentTime();
                if (previewAnalyzer != null && previewAudio != null) {
                    spec = previewAnalyzer.analyze(t, false);
                }
                preview.img = lastRenderer.render(spec, t);
                preview.repaint();
            } catch (Exception ex) {
                log("Lỗi xem trước: " + ex);
            }
        }

        void loadPreviewAudio() {
            if (s.audio == null) return;
            if (lastAudioFile != null && lastAudioFile.equals(s.audio) && previewAudio != null) return;
            log("Đang phân tích file nhạc…");
            if (playing) pausePreview();
            if (previewClip != null) {
                try { previewClip.close(); } catch (Exception ignored) {}
                previewClip = null;
            }
            previewAudio = null;
            previewAnalyzer = null;
            playBtn.setEnabled(false); stopBtn.setEnabled(false); timeline.setEnabled(false);
            final File f = s.audio;
            final String ff = ffmpeg();
            lastAudioFile = f;
            new SwingWorker<Object[], Void>() {
                @Override
                protected Object[] doInBackground() throws Exception {
                    Audio au = Audio.load(ff, f);
                    Clip clip = null;
                    try {
                        File wav = File.createTempFile("preview_", ".wav");
                        wav.deleteOnExit();
                        Process p = new ProcessBuilder(ff, "-y", "-v", "error", "-i", f.getAbsolutePath(),
                                "-ac", "2", "-ar", "44100", wav.getAbsolutePath())
                                .redirectErrorStream(true).start();
                        p.waitFor();
                        if (wav.isFile() && wav.length() > 0) {
                            AudioInputStream ais = AudioSystem.getAudioInputStream(wav);
                            clip = AudioSystem.getClip();
                            clip.open(ais);
                            ais.close();
                        }
                    } catch (Exception ignored) {}
                    return new Object[]{au, clip};
                }
                @Override
                protected void done() {
                    try {
                        if (!f.equals(s.audio)) return;
                        Object[] res = get();
                        previewAudio = (Audio) res[0];
                        previewAnalyzer = new Analyzer(previewAudio.pcm, Audio.RATE);
                        previewClip = (Clip) res[1];
                        audioDuration = previewAudio.duration();
                        timeline.setEnabled(true);
                        playBtn.setEnabled(true);
                        loading = true;
                        timeline.setValue(0);
                        loading = false;
                        updateTimeLabel();
                        log(String.format("Nhạc: %.1f giây.", audioDuration));
                    } catch (Exception ex) {
                        Throwable c = ex.getCause() != null ? ex.getCause() : ex;
                        log("Không đọc được nhạc: " + c.getMessage());
                        lastAudioFile = null;
                    }
                    schedule();
                }
            }.execute();
        }

        void togglePlay() {
            if (previewAudio == null) return;
            if (playing) pausePreview(); else startPreview();
        }

        void startPreview() {
            if (previewAudio == null) return;
            double cur = getCurrentTime();
            if (cur >= audioDuration - 0.1) {
                loading = true; timeline.setValue(0); loading = false;
                cur = 0;
            }
            playing = true;
            playStartSec = cur;
            playStartNanos = System.nanoTime();
            playBtn.setText("❚❚ Tạm dừng");
            stopBtn.setEnabled(true);
            if (previewClip != null) {
                try {
                    long micros = (long) (cur * 1_000_000);
                    previewClip.setMicrosecondPosition(micros);
                    previewClip.start();
                } catch (Exception ignored) {}
            }
            playTimer.start();
        }

        void pausePreview() {
            playing = false;
            playTimer.stop();
            playBtn.setText("▶ Phát");
            if (previewClip != null && previewClip.isRunning()) {
                try { previewClip.stop(); } catch (Exception ignored) {}
            }
            schedule();
        }

        void stopPreview() {
            playing = false;
            playTimer.stop();
            playBtn.setText("▶ Phát");
            stopBtn.setEnabled(false);
            if (previewClip != null) {
                try { previewClip.stop(); previewClip.setFramePosition(0); } catch (Exception ignored) {}
            }
            loading = true; timeline.setValue(0); loading = false;
            updateTimeLabel();
            schedule();
        }

        void tickPreview() {
            if (previewAudio == null) { stopPreview(); return; }
            double elapsed = (System.nanoTime() - playStartNanos) / 1_000_000_000.0;
            double newT = playStartSec + elapsed;
            if (newT >= audioDuration) {
                loading = true; timeline.setValue(1000); loading = false;
                updateTimeLabel(); stopPreview(); return;
            }
            int newVal = (int) Math.round(newT / audioDuration * 1000);
            loading = true; timeline.setValue(newVal); loading = false;
            updateTimeLabel();
            refreshPreview();
        }

        void addTextAt(double xPct, double yPct) {
            TextLayer t = new TextLayer();
            t.font = Fonts.names().get(0);
            t.size = 48;
            t.bold = true;
            t.text = "Lời bài hát";
            t.x = Math.max(0, Math.min(100, xPct));
            t.y = Math.max(0, Math.min(100, yPct));
            double cur = getCurrentTime();
            t.startTime = cur;
            t.endTime = cur + 3;
            layerModel.addElement(t);
            layerList.setSelectedIndex(layerModel.size() - 1);
            taText.requestFocusInWindow();
            taText.selectAll();
            log(String.format("Đã thêm chữ tại (%.0f%%, %.0f%%) — %.1fs → %.1fs",
                    t.x, t.y, t.startTime, t.endTime));
            schedule();
        }

        void importLRC() {
            JFileChooser fc = new JFileChooser(Cfg.get("lastDir", null));
            fc.setFileFilter(new FileNameExtensionFilter("LRC lyrics", "lrc", "txt"));
            if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
            File f = fc.getSelectedFile();
            Cfg.set("lastDir", f.getParent());
            try {
                String content = new String(Files.readAllBytes(f.toPath()), "UTF-8");
                List<TextLayer> parsed = parseLRC(content, 3.0);
                if (parsed.isEmpty()) {
                    log("Không tìm thấy dòng lời nào trong file .LRC");
                    return;
                }
                for (TextLayer t : parsed) {
                    t.font = Fonts.names().get(0);
                    t.size = 56;
                    t.x = 50;
                    t.y = 82;
                    t.animation = LyricAnim.FADE;
                    layerModel.addElement(t);
                }
                log("Đã import " + parsed.size() + " dòng lời từ " + f.getName());
                if (layerModel.size() > 0) layerList.setSelectedIndex(layerModel.size() - parsed.size());
                schedule();
            } catch (Exception ex) {
                log("Lỗi import LRC: " + ex.getMessage());
            }
        }

        void exportLRC() {
            syncLayers();
            List<TextLayer> withTime = new ArrayList<>();
            for (TextLayer t : s.layers) if (t.startTime >= 0) withTime.add(t);
            if (withTime.isEmpty()) {
                log("Không có dòng lời nào có thời gian để xuất.");
                return;
            }
            JFileChooser fc = new JFileChooser(Cfg.get("lastDir", null));
            fc.setFileFilter(new FileNameExtensionFilter("LRC lyrics", "lrc"));
            fc.setSelectedFile(new File("lyrics.lrc"));
            if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
            File f = fc.getSelectedFile();
            if (!f.getName().toLowerCase().endsWith(".lrc")) f = new File(f.getPath() + ".lrc");
            try {
                Files.write(f.toPath(), serializeLRC(withTime).getBytes("UTF-8"));
                log("Đã xuất LRC: " + f.getAbsolutePath());
            } catch (Exception ex) {
                log("Lỗi xuất LRC: " + ex.getMessage());
            }
        }

        void pasteLyrics() {
            String text = JOptionPane.showInputDialog(this,
                    "Dán lời (mỗi dòng 1 câu). Thời gian sẽ chia đều từ vị trí hiện tại:",
                    "Dán lời", JOptionPane.PLAIN_MESSAGE);
            if (text == null || text.isBlank()) return;
            String[] lines = text.split("\n");
            double start = getCurrentTime();
            double lineDur = 3.0;
            if (audioDuration > 0) {
                lineDur = Math.max(1.5, (audioDuration - start) / Math.max(1, lines.length));
            }
            int added = 0;
            for (String line : lines) {
                line = line.trim();
                if (line.isEmpty()) continue;
                TextLayer t = new TextLayer();
                t.text = line;
                t.font = Fonts.names().get(0);
                t.size = 56;
                t.x = 50;
                t.y = 82;
                t.startTime = start;
                t.endTime = start + lineDur;
                t.fadeIn = 0.15;
                t.fadeOut = 0.15;
                t.animation = LyricAnim.FADE;
                layerModel.addElement(t);
                start += lineDur;
                added++;
            }
            log("Đã thêm " + added + " dòng lời từ clipboard.");
            schedule();
        }

        int dragKind = 0, dragIdx = -1;
        double offX, offY;

        void setupPreviewMouse() {
            MouseAdapter ma = new MouseAdapter() {
                double[] toPct(MouseEvent e) {
                    if (preview.img == null || preview.dr.width == 0) return null;
                    double px = (e.getX() - preview.dr.x) * preview.img.getWidth() / (double) preview.dr.width;
                    double py = (e.getY() - preview.dr.y) * preview.img.getHeight() / (double) preview.dr.height;
                    return new double[]{px, py, px / preview.img.getWidth() * 100, py / preview.img.getHeight() * 100};
                }
                @Override
                public void mousePressed(MouseEvent e) {
                    dragKind = 0;
                    double[] p = toPct(e);
                    if (p == null || lastRenderer == null) return;
                    for (int i = lastRenderer.textBounds.size() - 1; i >= 0; i--) {
                        Rectangle2D b = lastRenderer.textBounds.get(i);
                        if (b.getWidth() < 1) continue;
                        Rectangle2D hit = new Rectangle2D.Double(b.getX() - 6, b.getY() - 6, b.getWidth() + 12, b.getHeight() + 12);
                        if (hit.contains(p[0], p[1]) && i < layerModel.size()) {
                            dragKind = 1; dragIdx = i;
                            TextLayer t = layerModel.get(i);
                            offX = t.x - p[2]; offY = t.y - p[3];
                            layerList.setSelectedIndex(i);
                            return;
                        }
                    }
                    if (lastRenderer.imgRect.contains(p[0], p[1])) {
                        dragKind = 2;
                        offX = s.imgX - p[2]; offY = s.imgY - p[3];
                        return;
                    }
                    if (SwingUtilities.isLeftMouseButton(e) && e.getClickCount() == 1) {
                        addTextAt(p[2], p[3]);
                    }
                }
                @Override
                public void mouseDragged(MouseEvent e) {
                    double[] p = toPct(e);
                    if (p == null || dragKind == 0) return;
                    double minXpct = sImgX.getMinimum() / 10.0;
                    double maxXpct = sImgX.getMaximum() / 10.0;
                    double minYpct = sImgY.getMinimum() / 10.0;
                    double maxYpct = sImgY.getMaximum() / 10.0;
                    double nx = Math.max(minXpct, Math.min(maxXpct, p[2] + offX));
                    double ny = Math.max(minYpct, Math.min(maxYpct, p[3] + offY));
                    loading = true;
                    if (dragKind == 1 && dragIdx >= 0 && dragIdx < layerModel.size()) {
                        TextLayer t = layerModel.get(dragIdx);
                        t.x = Math.max(0, Math.min(100, p[2] + offX));
                        t.y = Math.max(0, Math.min(100, p[3] + offY));
                        sTx.setValue((int) Math.round(t.x * 10));
                        sTy.setValue((int) Math.round(t.y * 10));
                    } else if (dragKind == 2) {
                        s.imgX = nx; s.imgY = ny;
                        sImgX.setValue((int) Math.round(nx * 10));
                        sImgY.setValue((int) Math.round(ny * 10));
                    }
                    loading = false;
                    schedule();
                }
                @Override
                public void mouseReleased(MouseEvent e) { dragKind = 0; }
            };
            preview.addMouseListener(ma);
            preview.addMouseMotionListener(ma);
        }

        void startExport() {
            if (s.audio == null || !s.audio.isFile()) {
                JOptionPane.showMessageDialog(this, "Hãy chọn file nhạc trước.", "Thiếu dữ liệu", JOptionPane.WARNING_MESSAGE);
                return;
            }
            if (playing) pausePreview();
            Cfg.set("ffmpeg", ffmpeg());
            JFileChooser fc = new JFileChooser(Cfg.get("lastDir", null));
            fc.setFileFilter(new FileNameExtensionFilter("Video MP4", "mp4"));
            String base = s.audio.getName().replaceFirst("\\.[^.]+$", "");
            fc.setSelectedFile(new File(base + "_" + s.platform.name().toLowerCase() + ".mp4"));
            if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
            File out = fc.getSelectedFile();
            if (!out.getName().toLowerCase().endsWith(".mp4")) out = new File(out.getPath() + ".mp4");
            Cfg.set("lastDir", out.getParent());
            syncLayers();
            Settings snap = s.copy();
            exportBtn.setEnabled(false);
            cancelBtn.setEnabled(true);
            bar.setValue(0);
            task = new ExportTask(snap, ffmpeg(), out);
            task.addPropertyChangeListener(ev -> {
                if ("progress".equals(ev.getPropertyName())) bar.setValue((Integer) ev.getNewValue());
            });
            task.execute();
        }

        class ExportTask extends SwingWorker<Boolean, String> {
            final Settings snap;
            final String ff;
            final File out;
            volatile Process proc;

            ExportTask(Settings snap, String ff, File out) {
                this.snap = snap; this.ff = ff; this.out = out;
            }

            @Override
            protected Boolean doInBackground() throws Exception {
                publish("Đang đọc âm thanh…");
                Audio au = Audio.load(ff, snap.audio);
                double dur = au.duration();
                if (snap.maxSeconds > 0) dur = Math.min(dur, snap.maxSeconds);
                int fps = snap.fps;
                int total = Math.max(1, (int) Math.ceil(dur * fps));
                Platform pl = snap.platform;
                publish(String.format(Locale.US, "Thời lượng %.1f s • %d khung hình • %dx%d • %d fps",
                        dur, total, pl.w, pl.h, fps));
                Renderer r = new Renderer(snap, pl.w, pl.h);
                Analyzer an = new Analyzer(au.pcm, Audio.RATE);
                List<String> cmd = new ArrayList<>(List.of(ff, "-y", "-hide_banner",
                        "-f", "rawvideo", "-pix_fmt", "bgr24", "-s", pl.w + "x" + pl.h,
                        "-r", String.valueOf(fps), "-i", "-",
                        "-i", snap.audio.getAbsolutePath(),
                        "-map", "0:v", "-map", "1:a",
                        "-c:v", "libx264", "-preset", "veryfast", "-crf", "20", "-pix_fmt", "yuv420p",
                        "-r", String.valueOf(fps),
                        "-c:a", "aac", "-b:a", "192k",
                        "-t", String.format(Locale.US, "%.3f", dur),
                        "-movflags", "+faststart",
                        out.getAbsolutePath()));
                proc = new ProcessBuilder(cmd).redirectErrorStream(true).start();
                final StringBuilder tail = new StringBuilder();
                final Process pr = proc;
                Thread reader = new Thread(() -> {
                    try (InputStream in = pr.getInputStream()) {
                        byte[] buf = new byte[4096];
                        int n;
                        while ((n = in.read(buf)) > 0) {
                            synchronized (tail) {
                                tail.append(new String(buf, 0, n));
                                if (tail.length() > 3000) tail.delete(0, tail.length() - 3000);
                            }
                        }
                    } catch (IOException ignored) {}
                });
                reader.setDaemon(true); reader.start();
                byte[] data = ((DataBufferByte) r.canvas.getRaster().getDataBuffer()).getData();
                try (OutputStream os = new BufferedOutputStream(pr.getOutputStream(), 1 << 22)) {
                    for (int f = 0; f < total; f++) {
                        if (isCancelled()) {
                            pr.destroy();
                            publish("Đã hủy.");
                            return false;
                        }
                        double t = f / (double) fps;
                        float[] spec = an.analyze(t, true);
                        r.render(spec, t);
                        os.write(data);
                        if (f % 5 == 0) setProgress((int) (100L * f / total));
                    }
                } catch (IOException e) {
                    if (isCancelled()) return false;
                    try { reader.join(1500); } catch (InterruptedException ignored) {}
                    synchronized (tail) { publish("FFmpeg dừng đột ngột:\n" + tail); }
                    return false;
                }
                int code = pr.waitFor();
                try { reader.join(2000); } catch (InterruptedException ignored) {}
                if (code != 0) {
                    synchronized (tail) { publish("FFmpeg báo lỗi (mã " + code + "):\n" + tail); }
                    return false;
                }
                setProgress(100);
                return true;
            }

            @Override
            protected void process(List<String> chunks) {
                for (String c : chunks) log(c);
            }

            @Override
            protected void done() {
                exportBtn.setEnabled(true);
                cancelBtn.setEnabled(false);
                try {
                    if (get()) {
                        log("Hoàn tất: " + out.getAbsolutePath());
                        JOptionPane.showMessageDialog(MainFrame.this, "Đã xuất video:\n" + out.getAbsolutePath());
                    }
                } catch (java.util.concurrent.CancellationException ce) {
                    log("Đã hủy.");
                } catch (Exception ex) {
                    Throwable c = ex.getCause() != null ? ex.getCause() : ex;
                    log("Lỗi: " + c.getMessage());
                    JOptionPane.showMessageDialog(MainFrame.this, "Lỗi: " + c.getMessage(), "Lỗi", JOptionPane.ERROR_MESSAGE);
                }
            }
        }
    }
}