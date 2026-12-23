package com.foobnix.canvas;

import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Icons are drawn in one colour and take the colour of the sheet they stand on from their tint
 * (DHP 2026-12-02: white marks that vanished on the light paper). A vector icon with a white fill
 * or stroke is white on every sheet, and a tint floods its white parts too, so it fails here.
 * The exceptions: the app's own logo, and notification icons (Android draws them from their
 * alpha only, and white is the convention).
 */
public class IconAssetsTest {

    /** Many-coloured on purpose: the launcher logo. */
    private static final List<String> LOGOS = Arrays.asList(
            "ic_yggdrasil_fg.xml", "ic_yggdrasil_mono.xml", "ic_launcher_foreground.xml", "ic_launcher_monochrome.xml");

    private static final Pattern WHITE = Pattern.compile(
            "android:(fillColor|strokeColor)=\"(#fff|#ffffff|#ffffffff|@color/white|@android:color/white|@color/tint_white)\"",
            Pattern.CASE_INSENSITIVE);

    @Test
    public void noVectorIconIsWhite() throws Exception {
        final List<String> white = new ArrayList<>();
        for (File folder : drawables()) {
            final File[] files = folder.listFiles((d, n) -> n.endsWith(".xml"));
            if (files == null) {
                continue;
            }
            for (File f : files) {
                if (LOGOS.contains(f.getName()) || f.getName().startsWith("ic_notification")) {
                    continue;
                }
                final String xml = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
                if (!xml.contains("<vector")) {
                    continue;
                }
                final Matcher m = WHITE.matcher(xml);
                if (m.find()) {
                    white.add(folder.getName() + "/" + f.getName() + " (" + m.group() + ")");
                }
            }
        }
        assertTrue("vector icons with a white part: " + white, white.isEmpty());
    }

    private static final Pattern HEX = Pattern.compile("#([0-9a-fA-F]{8}|[0-9a-fA-F]{6})\\b");

    /**
     * No purple, violet, magenta or the old Yggdrasil indigo and pure blue written into a drawable,
     * a colour list or a layout (DHP 2026-12-02: "some component got weird purple color").
     * A colour the forest and gold look needs comes from @color/canvas_* (canvas_palette.xml),
     * so it changes in one place. Fully clear colours and greys are fine.
     */
    @Test
    public void noPurpleWrittenIntoResources() throws Exception {
        final List<String> purple = new ArrayList<>();
        for (File folder : folders("drawable", "color", "layout")) {
            final File[] files = folder.listFiles((d, n) -> n.endsWith(".xml"));
            if (files == null) {
                continue;
            }
            for (File f : files) {
                final String xml = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
                final Matcher m = HEX.matcher(xml);
                while (m.find()) {
                    if (isPurple(m.group(1))) {
                        purple.add(folder.getName() + "/" + f.getName() + " (" + m.group() + ")");
                    }
                }
            }
        }
        assertTrue("purple or old indigo written into resources: " + purple, purple.isEmpty());
    }

    /** Hue 225..330 (indigo to magenta), clearly coloured, neither near black nor near white, not clear. */
    static boolean isPurple(String hex) {
        if (hex.length() == 8 && Integer.parseInt(hex.substring(0, 2), 16) == 0) {
            return false;
        }
        final String rgb = hex.substring(hex.length() - 6);
        final double r = Integer.parseInt(rgb.substring(0, 2), 16) / 255.0;
        final double g = Integer.parseInt(rgb.substring(2, 4), 16) / 255.0;
        final double b = Integer.parseInt(rgb.substring(4, 6), 16) / 255.0;
        final double max = Math.max(r, Math.max(g, b));
        final double min = Math.min(r, Math.min(g, b));
        final double light = (max + min) / 2;
        if (max == min || light <= 0.1 || light >= 0.95) {
            return false;
        }
        final double d = max - min;
        final double sat = light > 0.5 ? d / (2 - max - min) : d / (max + min);
        double hue;
        if (max == r) {
            hue = (g - b) / d + (g < b ? 6 : 0);
        } else if (max == g) {
            hue = (b - r) / d + 2;
        } else {
            hue = (r - g) / d + 4;
        }
        hue *= 60;
        return sat > 0.3 && hue >= 225 && hue <= 330;
    }

    @Test
    public void purpleCheckItself() {
        assertTrue(isPurple("FF00FF"));
        assertTrue(isPurple("5C6BC0"));
        assertTrue(isPurple("990000ff"));
        assertTrue(!isPurple("2E6B4F"));
        assertTrue(!isPurple("000000ff"));
        assertTrue(!isPurple("888888"));
        assertTrue(!isPurple("E3C800"));
    }

    private static List<File> drawables() {
        return folders("drawable");
    }

    private static List<File> folders(String... prefixes) {
        // Gradle runs unit tests in the module folder; an IDE may run them from the project's
        for (String p : new String[]{"src/main/res", "app/src/main/res"}) {
            final File res = new File(p);
            if (res.isDirectory()) {
                final List<File> out = new ArrayList<>();
                final File[] dirs = res.listFiles((d, n) -> {
                    for (String prefix : prefixes) {
                        if (n.startsWith(prefix)) {
                            return true;
                        }
                    }
                    return false;
                });
                if (dirs != null) {
                    out.addAll(Arrays.asList(dirs));
                }
                return out;
            }
        }
        throw new AssertionError("res not found from " + new File(".").getAbsolutePath());
    }
}
