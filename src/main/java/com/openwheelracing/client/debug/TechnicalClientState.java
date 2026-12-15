package com.openwheelracing.client.debug;

import com.openwheelracing.client.input.LoopbackKeyboardController;
import com.openwheelracing.client.input.WheelInputSettings;
import com.openwheelracing.content.assist.KeyboardController;
import com.openwheelracing.content.assist.ReviewedKeyboardController;
import com.openwheelracing.content.entity.PerformanceRules;
import com.openwheelracing.network.TechnicalRulesNetwork;
import java.io.IOException;
import java.nio.file.Files;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.neoforged.fml.loading.FMLPaths;

/** Admission and the loaded controller are bound to the current connection and challenge. */
public final class TechnicalClientState {
    private static ClientPacketListener connection;
    private static UUID nonce;
    private static boolean verified;
    private static KeyboardController program;

    private TechnicalClientState() {}

    public static TechnicalRulesNetwork.Answer begin(UUID challenge, int preset, boolean localTesting) {
        connection = Minecraft.getInstance().getConnection();
        nonce = challenge;
        verified = false;
        program = null;
        String fingerprint = PerformanceRules.fingerprint();
        String physicsProbe = PerformanceRules.probe(preset);
        if (!WheelInputSettings.get().customKeyboardAssist) {
            return new TechnicalRulesNetwork.Answer(challenge, fingerprint, physicsProbe);
        }
        if (localTesting) {
            program = new LoopbackKeyboardController();
            return new TechnicalRulesNetwork.Answer(challenge, fingerprint, physicsProbe, true, "", "");
        }
        try {
            var directory = FMLPaths.CONFIGDIR.get();
            String key;
            try (var input = Files.newInputStream(directory.resolve("openwheelracing-assist.key"))) {
                key = new String(input.readNBytes(128), java.nio.charset.StandardCharsets.US_ASCII).strip();
            }
            if (!key.matches("[A-Za-z0-9_-]{43}")) throw new IllegalArgumentException("Invalid approval key");
            var reviewed = ReviewedKeyboardController.load(directory.resolve("openwheelracing-assist-package.zip"));
            if (reviewed.program().probe(challenge.getLeastSignificantBits()).contains("x")) {
                throw new IllegalArgumentException("Reviewed controller failed the login probe");
            }
            program = reviewed.program();
            return new TechnicalRulesNetwork.Answer(challenge, fingerprint, physicsProbe, true, reviewed.archiveDigest(), key);
        } catch (IOException | IllegalArgumentException exception) {
            com.mojang.logging.LogUtils.getLogger().warn("Unable to load custom keyboard controller", exception);
            return new TechnicalRulesNetwork.Answer(challenge, fingerprint, physicsProbe, true, "", "");
        }
    }

    public static void accept(UUID challenge) {
        if (connection == Minecraft.getInstance().getConnection() && challenge.equals(nonce)) verified = true;
    }

    public static boolean ready() {
        return verified && connection != null && connection == Minecraft.getInstance().getConnection();
    }

    public static KeyboardController customAssist() {
        return ready() ? program : null;
    }
}
