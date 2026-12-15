package com.openwheelracing.content.assist;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HexFormat;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ReviewedKeyboardControllerTest {
    private static final String MODULE_PREFIX =
        "0061736d01000000010b0160067c7c7c7c7c7f017f03020100070f010b6f77725f737465705f763100000a06010400";

    @TempDir
    Path directory;

    @Test
    void changedCodeGetsANewDigestAndCannotReplaceTheLoadedProgram() throws IOException {
        var archive = directory.resolve("assist.zip");
        writeArchive(archive, "openwheelracing-assist.wasm", "20050b", "reviewed source");
        var reviewed = ReviewedKeyboardController.load(archive);
        assertEquals(KeyboardController.sha256(Files.readAllBytes(archive)), reviewed.archiveDigest());

        writeArchive(archive, "openwheelracing-assist.wasm", "41000b", "modified source");
        var modified = ReviewedKeyboardController.load(archive);
        assertNotEquals(reviewed.archiveDigest(), modified.archiveDigest());
        assertEquals(1, reviewed.program().newRunner().step(0, 0, 0, 0, 0, 1));
        assertEquals(0, modified.program().newRunner().step(0, 0, 0, 0, 0, 1));

        writeArchive(archive, "openwheelracing-assist.wasm", "41000b", "source-only edit");
        assertNotEquals(modified.archiveDigest(), ReviewedKeyboardController.load(archive).archiveDigest());
    }

    @Test
    void archiveMustContainTheExecutableAtItsRoot() throws IOException {
        var archive = directory.resolve("assist.zip");
        writeArchive(archive, "bin/openwheelracing-assist.wasm", "20050b", "reviewed source");
        assertThrows(IOException.class, () -> ReviewedKeyboardController.load(archive));
    }

    private static void writeArchive(Path archive, String moduleName, String body, String source) throws IOException {
        try (var zip = new ZipOutputStream(Files.newOutputStream(archive))) {
            zip.putNextEntry(new ZipEntry("controller.c"));
            zip.write(source.getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry(moduleName));
            zip.write(HexFormat.of().parseHex(MODULE_PREFIX + body));
            zip.closeEntry();
        }
    }
}
