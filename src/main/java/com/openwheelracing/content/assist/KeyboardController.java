package com.openwheelracing.content.assist;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

public interface KeyboardController {
    String digest();

    Runner newRunner();

    @FunctionalInterface
    interface Runner {
        int step(double fl, double fr, double rl, double rr, double slip, int keys);
    }

    static KeyboardController load(Path directory, String basename) throws IOException {
        Path wasm = directory.resolve(basename + ".wasm");
        return Files.notExists(wasm) ? AssistProgram.load(directory.resolve(basename + ".owra"))
            : WasmKeyboardController.load(wasm);
    }

    default String probe(long challenge) {
        Runner runner = newRunner();
        var outputs = new StringBuilder();
        for (int i = 0; i < 16; i++) {
            double speed = (challenge >>> (i * 4)) & 15;
            int result = runner.step(speed, speed + 1, speed + 2, speed + 3, (i - 8) / 32.0, i);
            outputs.append(result < 0 ? 'x' : Character.forDigit(result, 16));
        }
        return outputs.toString();
    }

    static String sha256(byte[] source) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(source));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
