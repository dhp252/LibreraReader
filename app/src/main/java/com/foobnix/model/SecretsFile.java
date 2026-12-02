package com.foobnix.model;

import org.json.JSONException;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The text of {@code <profile>/.local/secrets.json} (pure, tested on the JVM): the WebDAV account
 * and the AI keys of this device, kept in the profile folder so they survive a reinstall of the
 * app (which wipes its private preferences).
 * <p>
 * The values are only obfuscated (XOR with a fixed pad, hex), so they do not show as plain text
 * to a glance or a text search. This is NOT protection: anyone with the app's code can undo it.
 * A key in the Android keystore would not survive the reinstall, which is the point of the file.
 */
public final class SecretsFile {

    static final String PREFIX = "obf1:";
    private static final byte[] PAD = "Yggdrasil/local-secrets/not-encryption".getBytes(StandardCharsets.UTF_8);
    private static final char[] HEX = "0123456789abcdef".toCharArray();

    private SecretsFile() {
    }

    public static String obfuscate(String plain) {
        if (plain == null || plain.isEmpty()) {
            return "";
        }
        final byte[] data = plain.getBytes(StandardCharsets.UTF_8);
        final StringBuilder out = new StringBuilder(PREFIX.length() + data.length * 2).append(PREFIX);
        for (int i = 0; i < data.length; i++) {
            final int b = (data[i] ^ PAD[i % PAD.length]) & 0xff;
            out.append(HEX[b >> 4]).append(HEX[b & 0xf]);
        }
        return out.toString();
    }

    /** The plain value; "" for an empty or damaged one. */
    public static String reveal(String stored) {
        if (stored == null || !stored.startsWith(PREFIX)) {
            return "";
        }
        final String hex = stored.substring(PREFIX.length());
        if (hex.length() % 2 != 0) {
            return "";
        }
        final byte[] data = new byte[hex.length() / 2];
        for (int i = 0; i < data.length; i++) {
            final int hi = Character.digit(hex.charAt(i * 2), 16);
            final int lo = Character.digit(hex.charAt(i * 2 + 1), 16);
            if (hi < 0 || lo < 0) {
                return "";
            }
            data[i] = (byte) (((hi << 4) | lo) ^ PAD[i % PAD.length]);
        }
        return new String(data, StandardCharsets.UTF_8);
    }

    /** The file's text for these plain values (empty ones left out). */
    public static String format(Map<String, String> plain) {
        final JSONObject o = new JSONObject();
        try {
            o.put("note", "Device-only. Obfuscated, not encrypted. Never synced.");
            for (Map.Entry<String, String> e : plain.entrySet()) {
                if (e.getValue() != null && !e.getValue().isEmpty()) {
                    o.put(e.getKey(), obfuscate(e.getValue()));
                }
            }
        } catch (JSONException ignored) {
            // keys are plain strings: cannot happen
        }
        return o.toString();
    }

    /** The plain values of the file's text; empty for none or a damaged file. */
    public static Map<String, String> parse(String text) {
        final Map<String, String> out = new LinkedHashMap<>();
        if (text == null || text.trim().isEmpty()) {
            return out;
        }
        try {
            final JSONObject o = new JSONObject(text);
            final Iterator<String> keys = o.keys();
            while (keys.hasNext()) {
                final String key = keys.next();
                final String value = reveal(o.optString(key, ""));
                if (!value.isEmpty()) {
                    out.put(key, value);
                }
            }
        } catch (JSONException e) {
            out.clear();
        }
        return out;
    }
}
