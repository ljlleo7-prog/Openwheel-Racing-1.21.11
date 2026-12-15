package com.openwheelracing.content.assist;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipFile;

/** An archive digest and the executable obtained from the same immutable snapshot. */
public record ReviewedKeyboardController(String archiveDigest, KeyboardController program) {
    private static final int MAX_ARCHIVE_BYTES = 32 * 1024 * 1024;
    private static final String MODULE_NAME = "openwheelracing-assist.wasm";

    public static ReviewedKeyboardController load(Path archive) throws IOException {
        byte[] bytes;
        try (var input = Files.newInputStream(archive)) {
            bytes = input.readNBytes(MAX_ARCHIVE_BYTES + 1);
        }
        if (bytes.length > MAX_ARCHIVE_BYTES) throw new IOException("Controller archive exceeds 32 MiB");
        Path snapshot = Files.createTempFile("owr-controller-", ".zip");
        try {
            Files.write(snapshot, bytes);
            try (var zip = new ZipFile(snapshot.toFile())) {
                var modules = zip.stream().filter(entry -> entry.getName().equals(MODULE_NAME)).limit(2).toList();
                if (modules.size() != 1 || modules.getFirst().isDirectory()) {
                    throw new IOException("Expected exactly one " + MODULE_NAME + " in the controller archive");
                }
                try (var module = zip.getInputStream(modules.getFirst())) {
                    return new ReviewedKeyboardController(KeyboardController.sha256(bytes),
                        WasmKeyboardController.parse(module.readNBytes(WasmKeyboardController.MAX_BYTES + 1)));
                }
            }
        } finally {
            Files.deleteIfExists(snapshot);
        }
    }
}
