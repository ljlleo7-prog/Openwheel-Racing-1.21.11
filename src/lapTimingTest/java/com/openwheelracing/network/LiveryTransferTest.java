package com.openwheelracing.network;

import io.netty.buffer.Unpooled;
import java.util.UUID;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class LiveryTransferTest {
    @Test
    void worstCaseAtlasCrossesTheRealWireCodecInSmallPacketsWithoutLosingBytes() {
        byte[] png = new byte[4_194_304]; new java.util.Random(91).nextBytes(png);
        var receiver = new LiveryTransfer(); LiveryTransfer.Complete result = null;
        for (var chunk : LiveryTransfer.split("picture_v2_test", png)) {
            var buffer = new FriendlyByteBuf(Unpooled.buffer());
            try {
                chunk.write(buffer);
                assertTrue(buffer.readableBytes() < 32_000, "Payload plus channel ID fits the serverbound limit");
                var complete = receiver.accept(LiveryTransfer.Chunk.read(buffer), 0);
                if (complete.isPresent()) { assertNull(result); result = complete.get(); }
            } finally { buffer.release(); }
        }
        assertNotNull(result); assertEquals("picture_v2_test", result.textureId()); assertArrayEquals(png, result.bytes());
    }

    @Test
    void rejectsOversizeReorderedAndExpiredTransfers() {
        var receiver = new LiveryTransfer(); UUID transfer = UUID.randomUUID();
        assertTrue(receiver.accept(new LiveryTransfer.Chunk(transfer,"picture_v2_test",LiveryTransfer.MAX_BYTES+1,0,new byte[1]),0).isEmpty());
        var chunks = LiveryTransfer.split("picture_v2_test", new byte[LiveryTransfer.CHUNK_BYTES + 1]);
        assertTrue(receiver.accept(chunks.get(1),0).isEmpty());
        assertTrue(receiver.accept(chunks.get(0),0).isEmpty());
        assertTrue(receiver.accept(chunks.get(1),120_000_000_001L).isEmpty());
        assertTrue(receiver.accept(chunks.get(0),130_000_000_000L).isEmpty());
        assertTrue(receiver.accept(chunks.get(1),130_000_000_001L).isPresent());
    }

    @Test
    void concurrentTransfersAreBoundedAndCannotChangeIdentityMidstream() {
        var receiver = new LiveryTransfer();
        var a=LiveryTransfer.split("picture_v2_a",new byte[LiveryTransfer.CHUNK_BYTES+1]);
        var b=LiveryTransfer.split("picture_v2_b",new byte[LiveryTransfer.CHUNK_BYTES+1]);
        var c=LiveryTransfer.split("picture_v2_c",new byte[LiveryTransfer.CHUNK_BYTES+1]);
        receiver.accept(a.getFirst(),0);receiver.accept(b.getFirst(),0);receiver.accept(c.getFirst(),0);
        assertTrue(receiver.accept(c.getLast(),0).isEmpty());
        var last=a.getLast();assertTrue(receiver.accept(new LiveryTransfer.Chunk(last.transfer(),"picture_v2_other",last.total(),last.offset(),last.bytes()),0).isEmpty());
        assertTrue(receiver.accept(a.getLast(),0).isEmpty());assertTrue(receiver.accept(b.getLast(),0).isPresent());
    }
}
