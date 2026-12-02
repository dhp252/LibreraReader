package com.foobnix.webdav;

import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class SharedSettingsTest {

    /** Shaped like AppState / BookCSS: public fields of simple types. */
    public static class Sample {
        public int fontSizeSp = 20;
        public float lineHeight = 1.2f;
        public boolean isNight = false;
        public String theme = "light";
        public long savedAt = 5;
        public String displayPath = "/storage/emulated/0/Download";
        public int appBrightness = 40;
        public int hashCode = 77;
        public transient int cache = 1;
        public java.util.List<String> list;
        private int secret = 3;
    }

    @Test
    public void deviceThingsAreNotShared() {
        assertTrue(SharedSettings.isDeviceLocal("displayPath"));
        assertTrue(SharedSettings.isDeviceLocal("searchPathsJson"));
        assertTrue(SharedSettings.isDeviceLocal("fontFolder"));
        assertTrue(SharedSettings.isDeviceLocal("appBrightnessNight"));
        assertTrue(SharedSettings.isDeviceLocal("isAllowMinBrigthness"));
        assertTrue(SharedSettings.isDeviceLocal("hashCode"));
        assertTrue(SharedSettings.isDeviceLocal("orientation"));
        assertFalse(SharedSettings.isDeviceLocal("fontSizeSp"));
        assertFalse(SharedSettings.isDeviceLocal("pageTurnStyle"));
        assertFalse(SharedSettings.isDeviceLocal("tapZoneLeft"));
        // display preferences that only mention folders are shared
        assertFalse(SharedSettings.isDeviceLocal("isFolderPreview"));
        assertFalse(SharedSettings.isDeviceLocal("isShowFavFolders"));
    }

    @Test
    public void namesThatOnlyLookLocalAreShared() {
        // "path" in the name, but the Reading path switch, not a folder (it stayed on one device)
        assertFalse(SharedSettings.isDeviceLocal("isAssistPath"));
        assertFalse(SharedSettings.isDeviceLocal("isAssistBrightnessHelp"));
        assertFalse(SharedSettings.isDeviceLocal("isDisplayAllFilesInFolder"));
        assertFalse(SharedSettings.isDeviceLocal("createBookNameFolder"));
        // still this device's own
        assertTrue(SharedSettings.isDeviceLocal("bgImageDayPath"));
        assertTrue(SharedSettings.isDeviceLocal("helpHash"));
    }

    /** Every assisted-reading switch goes to the other devices (read off the class, not made). */
    @Test
    public void everyAssistSwitchIsShared() throws Exception {
        int switches = 0;
        for (java.lang.reflect.Field f : com.foobnix.model.AppState.class.getDeclaredFields()) {
            if (f.getName().startsWith("isAssist")) {
                switches++;
                assertTrue(f.getName(), SharedSettings.isShared(f));
            }
        }
        assertTrue("assist switches found: " + switches, switches >= 15);
    }

    /**
     * The Canvas look switch is gone (the look is always on): a saved app-State.json, or another
     * device's copy, that still carries it is read as before and the old field is passed over.
     */
    @Test
    public void theRemovedCanvasLookSwitchIsPassedOver() throws Exception {
        boolean gone = true;
        for (java.lang.reflect.Field f : com.foobnix.model.AppState.class.getDeclaredFields()) {
            gone &= !"isCanvasLook".equals(f.getName());
        }
        assertTrue(gone);

        final Sample s = new Sample();
        final Map<String, String> values = new HashMap<>();
        values.put("isCanvasLook", "false");
        values.put("fontSizeSp", "22");
        SharedSettings.apply(s, values);
        assertEquals(22, s.fontSizeSp);
    }

    @Test
    public void onlySharedSimpleFieldsAreReadAsText() throws Exception {
        final Map<String, String> fields = SharedSettings.fieldsOf(new Sample());
        final Map<String, String> expected = new HashMap<>();
        expected.put("fontSizeSp", "20");
        expected.put("lineHeight", "1.2");
        expected.put("isNight", "false");
        expected.put("theme", "light");
        expected.put("savedAt", "5");
        assertEquals(expected, fields);
    }

    @Test
    public void valuesFromAnotherDeviceAreSetByTypeAndBadOnesSkipped() {
        final Sample s = new Sample();
        final Map<String, String> values = new HashMap<>();
        values.put("fontSizeSp", "24");
        values.put("lineHeight", "1.5");
        values.put("isNight", "true");
        values.put("theme", "dark");
        values.put("savedAt", "not a number");
        values.put("displayPath", "/other/device");
        values.put("unknownSetting", "x");
        SharedSettings.apply(s, values);

        assertEquals(24, s.fontSizeSp);
        assertEquals(1.5f, s.lineHeight, 1e-6);
        assertTrue(s.isNight);
        assertEquals("dark", s.theme);
        assertEquals(5, s.savedAt);
        assertEquals("/storage/emulated/0/Download", s.displayPath);
    }

    private static SettingsMerge.Result fromServer(String key, String value) {
        final SettingsMerge.Result r = new SettingsMerge.Result();
        r.merged.put(key, value);
        r.fromRemote.add(key);
        return r;
    }

    @Test
    public void anOldIndigoFromTheServerBecomesTheForest() {
        final String indigo = String.valueOf(0xFF3949AB);
        final String forest = String.valueOf(0xFF2E6B4F);
        final Map<String, String> oldServer = new HashMap<>();
        oldServer.put("tintThemeColor", indigo);

        // a reinstall: the server copy, written before "Forest and gold", wins
        SettingsMerge.Result r = fromServer("tintThemeColor", indigo);
        SharedSettings.forestOldTint(r, oldServer);
        assertEquals(forest, r.merged.get("tintThemeColor"));

        // an indigo picked on a device that already moved to the forest is kept
        final Map<String, String> newServer = new HashMap<>(oldServer);
        newServer.put("isTintForest2", "true");
        r = fromServer("tintThemeColor", indigo);
        SharedSettings.forestOldTint(r, newServer);
        assertEquals(indigo, r.merged.get("tintThemeColor"));

        // any other colour, or one this device keeps, is left alone
        final String navy = String.valueOf(0xFF1B2A4A);
        r = fromServer("tintThemeColor", navy);
        SharedSettings.forestOldTint(r, oldServer);
        assertEquals(navy, r.merged.get("tintThemeColor"));
        r = new SettingsMerge.Result();
        r.merged.put("tintThemeColor", indigo);
        SharedSettings.forestOldTint(r, oldServer);
        assertEquals(indigo, r.merged.get("tintThemeColor"));
    }
}
