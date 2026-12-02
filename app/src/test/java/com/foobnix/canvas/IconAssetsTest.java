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

    private static List<File> drawables() {
        // Gradle runs unit tests in the module folder; an IDE may run them from the project's
        for (String p : new String[]{"src/main/res", "app/src/main/res"}) {
            final File res = new File(p);
            if (res.isDirectory()) {
                final List<File> out = new ArrayList<>();
                final File[] dirs = res.listFiles((d, n) -> n.startsWith("drawable"));
                if (dirs != null) {
                    out.addAll(Arrays.asList(dirs));
                }
                return out;
            }
        }
        throw new AssertionError("res not found from " + new File(".").getAbsolutePath());
    }
}
