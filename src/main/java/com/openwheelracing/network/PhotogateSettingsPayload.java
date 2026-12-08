package com.openwheelracing.network;

import com.openwheelracing.OpenwheelRacing;
import com.openwheelracing.content.block.PhotogateSettings;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

public record PhotogateSettingsPayload(boolean enabled) implements CustomPacketPayload {
    private static final Type<PhotogateSettingsPayload> TYPE =
        new Type<>(Identifier.fromNamespaceAndPath(OpenwheelRacing.MODID, "photogate_settings"));

    @Override
    public Type<PhotogateSettingsPayload> type() {
        return TYPE;
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(TYPE,
            ByteBufCodecs.BOOL.map(PhotogateSettingsPayload::new, PhotogateSettingsPayload::enabled),
            (message, context) -> context.enqueueWork(() -> PhotogateSettings.setClientEnabled(message.enabled())));
    }

    public static void send(ServerPlayer player) {
        PacketDistributor.sendToPlayer(player,
            new PhotogateSettingsPayload(PhotogateSettings.get(player.level().getServer()).enabled()));
    }
}
