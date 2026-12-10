package com.openwheelracing.content.block;

import com.mojang.serialization.Codec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.ticks.TickPriority;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public final class TrackLightSources extends SavedData {
    private static final int VALIDATIONS_PER_TICK = 48;
    private static final Codec<TrackLightSources> CODEC = Codec.LONG.listOf().fieldOf("sources")
        .xmap(TrackLightSources::new, TrackLightSources::savePositions).codec();
    private static final SavedDataType<TrackLightSources> TYPE = new SavedDataType<>(
        "openwheelracing_track_light_sources", () -> new TrackLightSources(List.of()), CODEC, null);
    private static final Map<ServerLevel, TrackLightSources> ACTIVE = new ConcurrentHashMap<>();
    private static final Map<ServerLevel, ArrayDeque<ChunkPos>> NEW_CHUNKS = new HashMap<>();

    // Only this index is read by the lighting worker. Queue and persistence mutations run on the server thread.
    private final Set<Long> sources = ConcurrentHashMap.newKeySet();
    private final Map<ChunkPos, Set<Long>> sourcesByChunk = new HashMap<>();
    private final Map<Long, TrackLightBlock.Projection> owners = new HashMap<>();
    private final ArrayDeque<Long> validationQueue = new ArrayDeque<>();
    private final Set<Long> queued = new HashSet<>();

    private TrackLightSources(List<Long> saved) {
        for (long position : saved) {
            add(position);
        }
    }

    private List<Long> savePositions() {
        return new ArrayList<>(sources);
    }

    static TrackLightSources get(ServerLevel level) {
        return ACTIVE.computeIfAbsent(level, world -> world.getDataStorage().computeIfAbsent(TYPE));
    }

    public static boolean emits(ServerLevel level, long position) {
        TrackLightSources data = ACTIVE.get(level);
        return data != null && data.sources.contains(position);
    }

    private boolean add(long position) {
        if (!sources.add(position)) {
            return false;
        }
        sourcesByChunk.computeIfAbsent(new ChunkPos(BlockPos.of(position)), key -> new HashSet<>()).add(position);
        return true;
    }

    boolean activate(ServerLevel level, BlockPos position, TrackLightBlock.Projection owner) {
        long key = position.asLong();
        if (!add(key)) {
            return false;
        }
        setDirty();
        owners.put(key, owner);
        enqueue(key);
        level.getChunkSource().getLightEngine().checkBlock(position);
        return true;
    }

    private void enqueue(long position) {
        if (queued.add(position)) {
            validationQueue.addLast(position);
        }
    }

    public static void onChunkLoad(ChunkEvent.Load event) {
        if (event.getLevel() instanceof ServerLevel level && event.getChunk() instanceof LevelChunk) {
            NEW_CHUNKS.computeIfAbsent(level, ignored -> new ArrayDeque<>()).addLast(event.getChunk().getPos());
        }
    }

    public static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) {
            ACTIVE.remove(level);
            NEW_CHUNKS.remove(level);
        }
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        for (ServerLevel level : event.getServer().getAllLevels()) {
            var pending = NEW_CHUNKS.get(level);
            if ((pending != null && !pending.isEmpty()) || ACTIVE.containsKey(level)) {
                get(level).tick(level, pending);
            }
        }
    }

    private void tick(ServerLevel level, ArrayDeque<ChunkPos> pending) {
        for (int i = 0; pending != null && !pending.isEmpty() && i < 4; i++) {
            ChunkPos chunkPos = pending.removeFirst();
            LevelChunk chunk = level.getChunkSource().getChunkNow(chunkPos.x, chunkPos.z);
            if (chunk != null) {
                for (long position : sourcesByChunk.getOrDefault(chunkPos, Set.of())) {
                    enqueue(position);
                    level.getChunkSource().getLightEngine().checkBlock(BlockPos.of(position));
                }
                scheduleLegacyCleanup(level, chunk);
            }
        }

        int count = Math.min(VALIDATIONS_PER_TICK, validationQueue.size());
        for (int i = 0; i < count; i++) {
            long key = validationQueue.removeFirst();
            queued.remove(key);
            BlockPos pos = BlockPos.of(key);
            ChunkPos chunkPos = new ChunkPos(pos);
            TrackLightBlock.Projection owner = owners.remove(key);
            if (level.getChunkSource().getChunkNow(chunkPos.x, chunkPos.z) == null) {
                continue;
            }
            if (!level.getBlockState(pos).isAir()) {
                owner = null;
            } else if (owner == null || !owner.isCurrent(level, pos)) {
                owner = TrackLightBlock.findProjection(level, pos);
            }
            if (owner != null) {
                owners.put(key, owner);
                enqueue(key);
            } else {
                sources.remove(key);
                Set<Long> chunkSources = sourcesByChunk.get(chunkPos);
                chunkSources.remove(key);
                if (chunkSources.isEmpty()) {
                    sourcesByChunk.remove(chunkPos);
                }
                setDirty();
                level.getChunkSource().getLightEngine().checkBlock(pos);
            }
        }
    }

    private static void scheduleLegacyCleanup(ServerLevel level, LevelChunk chunk) {
        var sections = chunk.getSections();
        BlockPos.MutableBlockPos position = new BlockPos.MutableBlockPos();
        for (int sectionIndex = 0; sectionIndex < sections.length; sectionIndex++) {
            var section = sections[sectionIndex];
            if (!section.maybeHas(state -> state.getBlock() instanceof TrackLightEmitterBlock)) {
                continue;
            }
            int baseY = SectionPos.sectionToBlockCoord(level.getSectionYFromSectionIndex(sectionIndex));
            for (int y = 0; y < SectionPos.SECTION_SIZE; y++) {
                for (int z = 0; z < SectionPos.SECTION_SIZE; z++) {
                    for (int x = 0; x < SectionPos.SECTION_SIZE; x++) {
                        if (section.getBlockState(x, y, z).getBlock() instanceof TrackLightEmitterBlock emitter) {
                            position.set(chunk.getPos().getMinBlockX() + x, baseY + y, chunk.getPos().getMinBlockZ() + z);
                            level.scheduleTick(position.immutable(), emitter, 1 + level.getRandom().nextInt(80), TickPriority.EXTREMELY_LOW);
                        }
                    }
                }
            }
        }
    }
}
