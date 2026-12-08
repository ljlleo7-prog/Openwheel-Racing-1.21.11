package com.openwheelracing.network;

import com.openwheelracing.content.car.CarLiveryTexture;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.network.FriendlyByteBuf;

/** Bounded, ordered PNG transfers. Every payload fits below the serverbound 32 KiB limit. */
public final class LiveryTransfer {
    public static final int CHUNK_BYTES = 24 * 1024;
    public static final int MAX_BYTES = 8 * 1024 * 1024;
    private static final long TIMEOUT_NANOS = 120_000_000_000L;
    public record Chunk(UUID transfer, String textureId, int total, int offset, byte[] bytes) {
        public void write(FriendlyByteBuf buffer) {
            buffer.writeUUID(transfer); buffer.writeUtf(CarLiveryTexture.sanitize(textureId), 80);
            buffer.writeVarInt(total); buffer.writeVarInt(offset); buffer.writeByteArray(bytes);
        }
        public static Chunk read(FriendlyByteBuf buffer) {
            return new Chunk(buffer.readUUID(), buffer.readUtf(80), buffer.readVarInt(), buffer.readVarInt(), buffer.readByteArray(CHUNK_BYTES));
        }
    }
    public record Complete(String textureId, byte[] bytes) {}
    private record Pending(String id, byte[] bytes, int offset, long expires) {}
    private final Map<UUID, Pending> pending = new HashMap<>();

    public static boolean pngDimensionsMatch(String id, byte[] png) {
        if (png.length < 24) return false;
        var header = java.nio.ByteBuffer.wrap(png);
        int size = new CarLiveryTexture(id).atlasSize();
        return header.getLong(0) == 0x89504e470d0a1a0aL && header.getInt(8) == 13
            && header.getInt(12) == 0x49484452 && header.getInt(16) == size && header.getInt(20) == size;
    }

    public static List<Chunk> split(String id, byte[] bytes) {
        if (bytes.length == 0 || bytes.length > MAX_BYTES || CarLiveryTexture.sanitize(id).isEmpty()) return List.of();
        UUID transfer = UUID.randomUUID(); List<Chunk> result = new ArrayList<>();
        for (int offset = 0; offset < bytes.length; offset += CHUNK_BYTES) {
            result.add(new Chunk(transfer, CarLiveryTexture.sanitize(id), bytes.length, offset,
                java.util.Arrays.copyOfRange(bytes, offset, Math.min(bytes.length, offset + CHUNK_BYTES))));
        }
        return result;
    }

    public Optional<Complete> accept(Chunk chunk, long now) {
        pending.values().removeIf(value -> now >= value.expires);
        if (chunk.total <= 0 || chunk.total > MAX_BYTES || chunk.bytes.length == 0 || chunk.bytes.length > CHUNK_BYTES
            || chunk.offset < 0 || chunk.offset > chunk.total - chunk.bytes.length
            || chunk.textureId.isEmpty() || !chunk.textureId.equals(CarLiveryTexture.sanitize(chunk.textureId))) {
            pending.remove(chunk.transfer); return Optional.empty();
        }
        Pending current = pending.get(chunk.transfer);
        if (current == null) {
            if (chunk.offset != 0 || pending.size() >= 2) return Optional.empty();
            current = new Pending(chunk.textureId, new byte[chunk.total], 0, now + TIMEOUT_NANOS);
        }
        if (current.offset != chunk.offset || !current.id.equals(chunk.textureId) || current.bytes.length != chunk.total) {
            pending.remove(chunk.transfer); return Optional.empty();
        }
        System.arraycopy(chunk.bytes, 0, current.bytes, chunk.offset, chunk.bytes.length);
        int offset = chunk.offset + chunk.bytes.length;
        if (offset == current.bytes.length) {
            pending.remove(chunk.transfer); return Optional.of(new Complete(current.id, current.bytes));
        }
        pending.put(chunk.transfer, new Pending(current.id, current.bytes, offset, now + TIMEOUT_NANOS));
        return Optional.empty();
    }
}
