package com.foobnix.model;

import org.junit.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class SecretsFileTest {

    @Test
    public void obfuscatedValuesComeBack() {
        final String stored = SecretsFile.obfuscate("sk-ant-api03-ÄÖ-secret");
        assertTrue(stored.startsWith(SecretsFile.PREFIX));
        assertFalse(stored.contains("secret"));
        assertEquals("sk-ant-api03-ÄÖ-secret", SecretsFile.reveal(stored));
    }

    @Test
    public void emptyAndDamagedValuesAreEmpty() {
        assertEquals("", SecretsFile.obfuscate(""));
        assertEquals("", SecretsFile.obfuscate(null));
        assertEquals("", SecretsFile.reveal(null));
        assertEquals("", SecretsFile.reveal("plain"));
        assertEquals("", SecretsFile.reveal(SecretsFile.PREFIX + "abc"));
        assertEquals("", SecretsFile.reveal(SecretsFile.PREFIX + "zz"));
    }

    @Test
    public void fileRoundTripLeavesEmptyValuesOut() {
        final Map<String, String> plain = new LinkedHashMap<>();
        plain.put("webdav.url", "https://app.koofr.net/dav/Koofr/Yggdrasil");
        plain.put("webdav.user", "me@example.com");
        plain.put("webdav.password", "p@ss \"word\"");
        plain.put("ai.claude.key", "");
        final String text = SecretsFile.format(plain);
        assertFalse(text.contains("p@ss"));
        assertFalse(text.contains("me@example.com"));
        final Map<String, String> back = SecretsFile.parse(text);
        assertEquals(3, back.size());
        assertEquals("p@ss \"word\"", back.get("webdav.password"));
        assertEquals("https://app.koofr.net/dav/Koofr/Yggdrasil", back.get("webdav.url"));
        assertFalse(back.containsKey("note"));
    }

    @Test
    public void damagedFileReadsAsEmpty() {
        assertTrue(SecretsFile.parse("{not json").isEmpty());
        assertTrue(SecretsFile.parse("").isEmpty());
        assertTrue(SecretsFile.parse(null).isEmpty());
    }
}
