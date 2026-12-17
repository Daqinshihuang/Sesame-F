package io.github.daqinshihuang.sesame.update;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** 版本比较与安装包校验工具：规则必须与旧版更新检测保持一致。 */
public class UpdateVersionTest {

    @Test
    public void comparesStableVersions() {
        assertTrue(UpdateVersion.INSTANCE.isNewer("3.5.0", "3.4.2"));
        assertTrue(UpdateVersion.INSTANCE.isNewer("v3.5.0", "3.5.0-beta.12"));
        assertFalse(UpdateVersion.INSTANCE.isNewer("3.5.0", "3.5.0"));
        assertFalse(UpdateVersion.INSTANCE.isNewer("3.4.9", "3.5.0"));
        assertTrue(UpdateVersion.INSTANCE.isNewer("3.10.0", "3.9.9"));
    }

    @Test
    public void comparesPrereleaseVersions() {
        assertTrue(UpdateVersion.INSTANCE.compare("3.5.0-beta.2", "3.5.0-beta.1") > 0);
        assertTrue(UpdateVersion.INSTANCE.compare("3.5.0", "3.5.0-beta.99") > 0);
        assertTrue(UpdateVersion.INSTANCE.compare("3.5.1-beta.1", "3.5.0") > 0);
        assertTrue(UpdateVersion.INSTANCE.compare("3.5.0-pre.1", "3.5.0-beta.1") >= 0);
    }

    @Test
    public void invalidVersionNeverReportsUpdate() {
        assertFalse(UpdateVersion.INSTANCE.isNewer("invalid", "3.5.0"));
        assertEquals(0, UpdateVersion.INSTANCE.compare("", "3.5.0"));
        assertEquals(0, UpdateVersion.INSTANCE.compare("3.5.0", "3.5.0-rc1"));
    }

    @Test
    public void detectsPrereleaseVersions() {
        assertTrue(UpdateVersion.INSTANCE.isPrerelease("3.6.0-beta.2"));
        assertTrue(UpdateVersion.INSTANCE.isPrerelease("v2.0.0-pre.1"));
        assertFalse(UpdateVersion.INSTANCE.isPrerelease("v3.5.0"));
        assertFalse(UpdateVersion.INSTANCE.isPrerelease(""));
    }

    @Test
    public void extractsSha256FromBothFormats() {
        String hash = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
        assertEquals(hash, UpdateVerifier.INSTANCE.extractSha256(hash));
        assertEquals(hash, UpdateVerifier.INSTANCE.extractSha256(hash + "  app/build/outputs/apk/test.apk"));
        assertEquals(hash, UpdateVerifier.INSTANCE.extractSha256(hash.toUpperCase() + "  test.apk\n"));
        assertNull(UpdateVerifier.INSTANCE.extractSha256("not-a-hash"));
        assertNull(UpdateVerifier.INSTANCE.extractSha256(""));
        assertNull(UpdateVerifier.INSTANCE.extractSha256(null));
    }

    @Test
    public void computesSha256() throws Exception {
        File file = Files.createTempFile("sesame-update-test", ".bin").toFile();
        try (FileOutputStream output = new FileOutputStream(file)) {
            output.write("sesame".getBytes(StandardCharsets.UTF_8));
        }
        try {
            assertEquals(
                    "d0c04f4b1951e4aeaaec8223ed2039e542f3aae805a6fa7f6d794e5afff5d272",
                    UpdateVerifier.INSTANCE.sha256(file));
        } finally {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
        }
    }
}
