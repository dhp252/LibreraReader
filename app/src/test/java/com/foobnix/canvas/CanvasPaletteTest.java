package com.foobnix.canvas;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The palette lives in {@link CanvasLook}; the few colours only XML can reach (the theme overlays
 * that tint the platform's controls) are copies in {@code res/values/canvas_palette.xml}. A
 * palette change has to change both: this fails when they differ.
 */
public class CanvasPaletteTest {

    @Test
    public void xmlCopiesMatchTheTokens() throws Exception {
        final Map<String, Integer> xml = colours(palette());
        assertColour(CanvasLook.ACCENT, xml.get("canvas_accent"));
        assertColour(CanvasLook.ACCENT_N, xml.get("canvas_accent_night"));
        assertColour(CanvasLook.MUTED, xml.get("canvas_muted"));
        assertColour(CanvasLook.MUTED_N, xml.get("canvas_muted_night"));
        assertColour((CanvasLook.ACCENT & 0x00FFFFFF) | 0x80000000, xml.get("canvas_accent_half"));
    }

    @Test
    public void onlyTheOldDefaultThemeColourMovesToTheForest() {
        assertEquals(CanvasLook.ACCENT, CanvasLook.forestThemeColor(0xFF3949AB));
        assertEquals(0xFF2E6B4F, CanvasLook.forestThemeColor(0xFF3949AB));
        assertEquals(0xFF000000, CanvasLook.forestThemeColor(0xFF000000));
        assertEquals(0xFF6B2131, CanvasLook.forestThemeColor(0xFF6B2131));
        assertEquals(0xFF1B2A4A, CanvasLook.forestThemeColor(0xFF1B2A4A));
    }

    private static void assertColour(int token, Integer xml) {
        assertNotNull("colour missing from canvas_palette.xml", xml);
        assertEquals(String.format("#%08X vs #%08X", token, xml), token, (int) xml);
    }

    private static File palette() {
        // Gradle runs unit tests in the module folder; an IDE may run them from the project's
        for (String p : new String[]{"src/main/res/values/canvas_palette.xml", "app/src/main/res/values/canvas_palette.xml"}) {
            final File f = new File(p);
            if (f.isFile()) {
                return f;
            }
        }
        throw new AssertionError("canvas_palette.xml not found from " + new File(".").getAbsolutePath());
    }

    private static Map<String, Integer> colours(File f) throws Exception {
        final byte[] bytes;
        try (InputStream in = new FileInputStream(f)) {
            bytes = in.readAllBytes();
        }
        final String text = new String(bytes, StandardCharsets.UTF_8);
        final Matcher m = Pattern.compile("<color name=\"([a-z_]+)\">#([0-9A-Fa-f]{6}|[0-9A-Fa-f]{8})</color>").matcher(text);
        final Map<String, Integer> out = new HashMap<>();
        while (m.find()) {
            String hex = m.group(2);
            if (hex.length() == 6) {
                hex = "FF" + hex;
            }
            out.put(m.group(1), (int) Long.parseLong(hex, 16));
        }
        assertTrue("no colours read", !out.isEmpty());
        return out;
    }
}
