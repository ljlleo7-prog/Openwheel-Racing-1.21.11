package com.openwheelracing.content.block;

import com.mojang.serialization.Codec;
import com.openwheelracing.OpenwheelRacing;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

public final class PhotogateSettings extends SavedData {
    private static final Codec<PhotogateSettings> CODEC = Codec.BOOL.fieldOf("enabled").codec()
        .xmap(PhotogateSettings::new, PhotogateSettings::enabled);
    private static final SavedDataType<PhotogateSettings> TYPE = new SavedDataType<>(
        OpenwheelRacing.MODID + "_photogates", () -> new PhotogateSettings(true), CODEC, null);

    private static boolean clientEnabled = true;
    private boolean enabled;

    private PhotogateSettings(boolean enabled) {
        this.enabled = enabled;
    }

    public static PhotogateSettings get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(TYPE);
    }

    public static boolean clientEnabled() {
        return clientEnabled;
    }

    public static void setClientEnabled(boolean enabled) {
        clientEnabled = enabled;
    }

    public boolean enabled() {
        return enabled;
    }

    public boolean toggle(MinecraftServer server) {
        enabled = !enabled;
        setDirty();
        if (!enabled) {
            for (var level : server.getAllLevels()) {
                PhotogateBlock.clearPulses(level);
            }
        }
        return enabled;
    }
}
