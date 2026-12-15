package com.openwheelracing.network;

import com.openwheelracing.content.entity.PerformanceRules;
import com.openwheelracing.content.entity.VehiclePhysicsPreset;
import com.openwheelracing.content.entity.VehiclePhysicsPresetState;
import com.openwheelracing.content.race.OWRGrandPrixRegistry;
import com.openwheelracing.content.race.weekend.GrandPrixWeekend;
import com.openwheelracing.content.vault.TeamVaultClient;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.NameAndId;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/** Fresh per-login challenge. A match admits driving; malformed/mismatched performance is rejected. */
public final class TechnicalRulesNetwork {
    private static final long RECHECK_NS = java.util.concurrent.TimeUnit.SECONDS.toNanos(30);

    private static final class Session {
        final UUID nonce = UUID.randomUUID();
        final long started = System.nanoTime();
        final int preset;
        final boolean localTesting;
        boolean verified;
        boolean customAssist;
        boolean checking;
        long nextCheck;
        UUID eventId;
        String digest;
        String key;

        Session(int preset, boolean localTesting) {
            this.preset = preset;
            this.localTesting = localTesting;
        }
    }
    private static final Map<UUID, Session> SESSIONS = new HashMap<>();
    private TechnicalRulesNetwork() {}

    public static void register(PayloadRegistrar registrar) {
        registrar.playToClient(Challenge.TYPE, StreamCodec.of(Challenge::write, Challenge::read), (m, c) ->
            c.enqueueWork(() -> {
                VehiclePhysicsPresetState.setClientPreset(VehiclePhysicsPreset.values()[m.preset]);
                OWRNetwork.sendToServer(clientAnswer(m.nonce, m.preset, m.localTesting));
            }));
        registrar.playToServer(Answer.TYPE, StreamCodec.of(Answer::write, Answer::read), (m, c) ->
            c.enqueueWork(() -> { if (c.player() instanceof ServerPlayer player) answer(player, m); }));
        registrar.playToClient(Result.TYPE, StreamCodec.of(Result::write, Result::read), (m, c) ->
            c.enqueueWork(() -> clientAdmission("accept", m.nonce)));
    }

    private static Answer clientAnswer(UUID nonce, int preset, boolean localTesting) {
        try {
            return (Answer) Class.forName("com.openwheelracing.client.debug.TechnicalClientState")
                .getMethod("begin", UUID.class, int.class, boolean.class).invoke(null, nonce, preset, localTesting);
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("Unable to prepare technical admission", exception);
        }
    }

    private static void clientAdmission(String method, UUID nonce) {
        try {
            Class.forName("com.openwheelracing.client.debug.TechnicalClientState")
                .getMethod(method, UUID.class).invoke(null, nonce);
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("Unable to apply technical admission", exception);
        }
    }

    public static void begin(ServerPlayer player) {
        int preset = VehiclePhysicsPresetState.current(player.level()).ordinal();
        var server = player.level().getServer();
        Session session = new Session(preset, !server.isDedicatedServer() && server.isSingleplayerOwner(new NameAndId(player.getGameProfile())));
        SESSIONS.put(player.getUUID(), session);
        PacketDistributor.sendToPlayer(player, new Challenge(session.nonce, preset, session.localTesting));
    }
    public static boolean hasSession(UUID player) { return SESSIONS.containsKey(player); }
    public static boolean verified(UUID player) {
        Session session = SESSIONS.get(player);
        return session != null && session.verified;
    }
    public static boolean customAssist(UUID player) {
        Session session = SESSIONS.get(player);
        return session != null && session.verified && session.customAssist;
    }

    public static void clear(UUID player) { SESSIONS.remove(player); }
    public static void clearAll() { SESSIONS.clear(); }

    public static void answer(ServerPlayer player, Answer message) {
        Session session = SESSIONS.get(player.getUUID());
        if (session == null || session.verified || session.checking || !session.nonce.equals(message.nonce)) return;
        if (!PerformanceRules.fingerprint().equals(message.fingerprint)
                || !PerformanceRules.probe(session.preset).equals(message.probe)) {
            violation(player, "performance definitions or physics probe differ from the server");
            return;
        }
        if (!message.customAssist || session.localTesting) {
            admit(player, session, message.customAssist);
            return;
        }
        if (!message.assistDigest.matches("[0-9a-f]{64}") || !message.assistKey.matches("[A-Za-z0-9_-]{43}")) {
            rejectAssist(player);
            return;
        }
        var weekend = openWeekend(player);
        if (weekend == null) {
            rejectAssist(player);
            return;
        }
        session.eventId = weekend.eventId();
        session.digest = message.assistDigest;
        session.key = message.assistKey;
        checkAssist(player, session, weekend);
    }

    private static void admit(ServerPlayer player, Session session, boolean custom) {
        session.verified = true;
        session.customAssist = custom;
        // Force immediate car R&D performance & ERS profile refresh on login so client-authoritative physics starts in sync
        if (player.level() instanceof net.minecraft.server.level.ServerLevel serverLevel) {
            com.openwheelracing.content.vault.PlayerErsDeployment.invalidateAll(serverLevel);
            if (player.getVehicle() instanceof com.openwheelracing.content.entity.OpenwheelCarEntity car) {
                car.updateErsDeploymentContext(serverLevel);
            }
        }
        PacketDistributor.sendToPlayer(player, new Result(session.nonce));
        player.sendSystemMessage(Component.translatable("technical.openwheelracing.passed"));
    }

    private static GrandPrixWeekend openWeekend(ServerPlayer player) {
        String dimension = player.level().dimension().identifier().toString();
        var weekends = OWRGrandPrixRegistry.get(player.level().getServer()).weekends().stream()
            .filter(weekend -> weekend.state() == GrandPrixWeekend.EventState.OPEN && weekend.dimensionId().equals(dimension))
            .limit(2).toList();
        if (weekends.size() != 1) return null;
        var weekend = weekends.getFirst();
        return weekend.entries().stream().anyMatch(entry -> entry.driverId().equals(player.getUUID())) ? weekend : null;
    }

    private static void checkAssist(ServerPlayer player, Session session, GrandPrixWeekend weekend) {
        session.checking = true;
        var server = player.level().getServer();
        TeamVaultClient.validateKeyboardAssist(player.getUUID(), weekend.eventId(), session.digest, session.key)
            .thenAccept(valid -> server.execute(() -> {
                if (SESSIONS.get(player.getUUID()) != session) return;
                session.checking = false;
                var current = openWeekend(player);
                if (!valid || current == null || !session.eventId.equals(current.eventId())) {
                    rejectAssist(player);
                } else {
                    session.nextCheck = System.nanoTime() + RECHECK_NS;
                    if (!session.verified) admit(player, session, true);
                }
            }));
    }

    private static void rejectAssist(ServerPlayer player) {
        SESSIONS.remove(player.getUUID());
        player.connection.disconnect(Component.translatable("technical.openwheelracing.assist_approval"));
    }

    public static void violation(ServerPlayer player, String reason) {
        SESSIONS.remove(player.getUUID());
        player.connection.disconnect(Component.translatable("technical.openwheelracing.violation", reason));
    }

    public static void tick(ServerTickEvent.Post event) {
        long now = System.nanoTime();
        for (ServerPlayer player : event.getServer().getPlayerList().getPlayers()) {
            Session session = SESSIONS.get(player.getUUID());
            if (session != null && !session.verified && now - session.started > 30_000_000_000L) {
                SESSIONS.remove(player.getUUID());
                player.connection.disconnect(Component.translatable("technical.openwheelracing.timeout"));
            } else if (session != null && session.verified && session.eventId != null && !session.checking
                    && now >= session.nextCheck) {
                var weekend = openWeekend(player);
                if (weekend == null || !session.eventId.equals(weekend.eventId())) rejectAssist(player);
                else checkAssist(player, session, weekend);
            }
        }
    }

    public record Result(UUID nonce) implements CustomPacketPayload {
        public static final Type<Result> TYPE = new Type<>(Identifier.fromNamespaceAndPath("openwheelracing", "technical_result"));
        @Override public Type<Result> type() { return TYPE; }
        private static void write(RegistryFriendlyByteBuf b, Result m) { b.writeUUID(m.nonce); }
        private static Result read(RegistryFriendlyByteBuf b) { return new Result(b.readUUID()); }
    }

    public record Challenge(UUID nonce, int preset, boolean localTesting) implements CustomPacketPayload {
        public static final Type<Challenge> TYPE = new Type<>(Identifier.fromNamespaceAndPath("openwheelracing", "technical_challenge"));
        @Override public Type<Challenge> type() { return TYPE; }
        private static void write(RegistryFriendlyByteBuf b, Challenge m) { b.writeUUID(m.nonce); b.writeVarInt(m.preset); b.writeBoolean(m.localTesting); }
        private static Challenge read(RegistryFriendlyByteBuf b) {
            UUID nonce = b.readUUID(); int preset = b.readVarInt();
            if (preset < 0 || preset >= VehiclePhysicsPreset.values().length) throw new IllegalArgumentException("Invalid physics preset");
            return new Challenge(nonce, preset, b.readBoolean());
        }
    }
    public record Answer(UUID nonce, String fingerprint, String probe, boolean customAssist, String assistDigest, String assistKey) implements CustomPacketPayload {
        public Answer(UUID nonce, String fingerprint, String probe) {
            this(nonce, fingerprint, probe, false, "", "");
        }
        @Override public String toString() {
            return "TechnicalAnswer[nonce=" + nonce + ", customAssist=" + customAssist + "]";
        }

        public static final Type<Answer> TYPE = new Type<>(Identifier.fromNamespaceAndPath("openwheelracing", "technical_answer"));
        @Override public Type<Answer> type() { return TYPE; }
        private static void write(RegistryFriendlyByteBuf b, Answer m) {
            b.writeUUID(m.nonce); b.writeUtf(m.fingerprint, 128); b.writeUtf(m.probe, 256); b.writeBoolean(m.customAssist); b.writeUtf(m.assistDigest, 64); b.writeUtf(m.assistKey, 43);
        }
        private static Answer read(RegistryFriendlyByteBuf b) { return new Answer(b.readUUID(), b.readUtf(128), b.readUtf(256), b.readBoolean(), b.readUtf(64), b.readUtf(43)); }
    }
}
