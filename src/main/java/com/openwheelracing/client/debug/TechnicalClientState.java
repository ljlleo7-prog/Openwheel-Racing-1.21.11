package com.openwheelracing.client.debug;

import com.openwheelracing.client.input.WheelInputSettings;
import com.openwheelracing.content.assist.KeyboardController;
import com.openwheelracing.content.entity.PerformanceRules;
import com.openwheelracing.network.TechnicalRulesNetwork;
import java.io.IOException;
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

    public static TechnicalRulesNetwork.Answer begin(UUID challenge, int preset) {
        connection = Minecraft.getInstance().getConnection();
        nonce = challenge;
        verified = false;
        program = null;
        String fingerprint = PerformanceRules.fingerprint();
        String physicsProbe = PerformanceRules.probe(preset);
        if (!WheelInputSettings.get().customKeyboardAssist) {
            return new TechnicalRulesNetwork.Answer(challenge, fingerprint, physicsProbe);
        }
        try {
            program = KeyboardController.load(FMLPaths.CONFIGDIR.get(), "openwheelracing-assist");
            return new TechnicalRulesNetwork.Answer(challenge, fingerprint, physicsProbe,
                program.digest(), program.probe(challenge.getLeastSignificantBits()));
        } catch (IOException | IllegalArgumentException exception) {
            com.mojang.logging.LogUtils.getLogger().warn("Unable to load custom keyboard controller", exception);
            return new TechnicalRulesNetwork.Answer(challenge, fingerprint, physicsProbe, "invalid", "");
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
