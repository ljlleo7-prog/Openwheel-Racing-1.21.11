package com.openwheelracing.content.entity;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RemoteCarPoseTest {
    @Test
    void renderAndCollisionSamplesAgreeWithoutAdvancingOnRepeatedQueries() {
        var poses = new RemoteCarPose();
        poses.sample(0, 0, 0, 0, 0);
        poses.sample(0, 4, 2, -2, 90);
        var rendered = poses.sample(25_000_000, 4, 2, -2, 90);
        var collision = poses.sample(25_000_000, 4, 2, -2, 90);
        assertEquals(rendered, collision);
        assertEquals(new RemoteCarPose.Pose(2, 1, -1, 45), collision);
    }

    @Test
    void packetBetweenRenderFramesRetargetsFromVisiblePoseWithoutJump() {
        var poses = new RemoteCarPose();
        poses.sample(0, 0, 0, 0, 0);
        poses.sample(0, 4, 0, 0, 90);
        var visible = poses.sample(20_000_000, 4, 0, 0, 90);
        assertEquals(visible, poses.sample(20_000_000, -4, 1, 0, -90));
        assertEquals(visible, poses.sample(20_000_000, -5, 2, 0, -120));
        assertEquals(-5, poses.sample(70_000_000, -5, 2, 0, -120).x());
    }

    @Test
    void renderFrameRateAndRepeatedUnchangedTicksDoNotRestartBlend() {
        var sparse = new RemoteCarPose();
        var frequent = new RemoteCarPose();
        for (var poses : new RemoteCarPose[] {sparse, frequent}) {
            poses.sample(0, 0, 0, 0, 0);
            poses.sample(0, 5, 0, 0, 0);
        }
        for (long time = 1_000_000; time < 50_000_000; time += 1_000_000)
            frequent.sample(time, 5, 0, 0, 0);
        assertEquals(sparse.sample(50_000_000, 5, 0, 0, 0), frequent.sample(50_000_000, 5, 0, 0, 0));
        assertEquals(5, sparse.sample(50_000_000, 5, 0, 0, 0).x());
    }

    @Test
    void staleUpdatesConvergeAndNeverExtrapolateIntoAnotherCar() {
        var poses = new RemoteCarPose();
        poses.sample(0, 0, 0, 0, 0);
        poses.sample(0, 5, 3, 2, 90);
        assertEquals(new RemoteCarPose.Pose(5, 3, 2, 90), poses.sample(5_000_000_000L, 5, 3, 2, 90));
    }

    @Test
    void teleportSnapsBothConsumersAndCannotLeaveOldCollider() {
        var poses = new RemoteCarPose();
        poses.sample(0, 0, 0, 0, 0);
        var teleported = new RemoteCarPose.Pose(100, 20, -10, 180);
        assertEquals(teleported, poses.sample(1, 100, 20, -10, 180));
        assertEquals(teleported, poses.sample(1, 100, 20, -10, 180));
    }

    @Test
    void burstCannotAccumulateOffsetBeyondBroadPhaseBound() {
        var poses = new RemoteCarPose();
        poses.sample(0, 0, 0, 0, 0);
        poses.sample(0, 10, 0, 0, 0);
        assertEquals(20, poses.sample(0, 20, 0, 0, 0).x());
    }

    @Test
    void yawWrapsAlongShortestArcAndResetRemovesPreviousDriverPose() {
        var poses = new RemoteCarPose();
        poses.sample(0, 0, 0, 0, 179);
        poses.sample(0, 0, 0, 0, -179);
        assertEquals(180, poses.sample(25_000_000, 0, 0, 0, -179).yaw());
        poses.clear();
        assertEquals(new RemoteCarPose.Pose(2, 3, 4, -90), poses.sample(25_000_000, 2, 3, 4, -90));
    }

    @Test
    void kinematicChaseAdvancesSmoothlyAndNeverPushesUnderground() {
        var poses = new RemoteCarPose();
        // 2 blocks/tick = 40 blocks/sec along +Z, with 40ms latency lead -> initial displayed pose at z = 1.6
        poses.acceptKinematics(0L, 1, 0.0, 64.0, 0.0, 0.0, -0.4, 2.0, 0.0f, 0.0f, 0.04, true, false);
        var atReceive = poses.sample(0L, 0.0, 64.0, 0.0, 0.0f);
        assertEquals(1.6, atReceive.z(), 1e-6);
        assertEquals(64.0, atReceive.y(), 1e-6, "Negative vertical gravity must never push remote cars underground");

        // Stepping in 10ms increments smoothly advances toward the capped target (0.075s -> 3.0) with no jumps.
        double prevZ = atReceive.z();
        for (long t = 10_000_000L; t <= 400_000_000L; t += 10_000_000L) {
            var p = poses.sample(t, 0.0, 64.0, 0.0, 0.0f);
            assertTrue(p.z() >= prevZ - 1e-9, "Displayed Z must advance monotonically");
            assertEquals(64.0, p.y(), 1e-6);
            prevZ = p.z();
        }
        assertEquals(40.0 * RemoteCarPose.MAX_TOTAL_EXTRAPOLATION_SECONDS, prevZ, 0.05);
    }

    @Test
    void kinematicArcExtrapolationCurvesClockwiseForPositiveYawRate() {
        var poses = new RemoteCarPose();
        // Facing +Z (yaw = 0), moving +Z at 20 blocks/s (1 block/tick), turning clockwise (+yawRate = 1 rad/s)
        poses.acceptKinematics(0L, 1, 0.0, 64.0, 0.0, 0.0, 0.0, 1.0, 0.0f, 1.0f, 0.04, true, false);
        var pose = poses.sample(0L, 0.0, 64.0, 0.0, 0.0f);
        // Exact arc: dx = -20*(1 - cos(0.04)), dz = 20*sin(0.04)
        assertEquals(-20.0 * (1.0 - Math.cos(0.04)), pose.x(), 1e-5);
        assertEquals(20.0 * Math.sin(0.04), pose.z(), 1e-5);
        assertEquals((float) Math.toDegrees(0.04), pose.yaw(), 1e-4f);
    }

    @Test
    void kinematicCorrectionsEnforceC0ContinuityAcrossLagSpikesAndTimeouts() {
        var poses = new RemoteCarPose();
        poses.acceptKinematics(0L, 10, 0.0, 64.0, 0.0, 0.0, 0.0, 1.0, 0.0f, 0.0f, 0.0, true, false);
        var beforeUpdate = poses.sample(50_000_000L, 0.0, 64.0, 0.0, 0.0f);

        // Out-of-order older sequence must be ignored.
        poses.acceptKinematics(50_000_000L, 9, 99.0, 64.0, 99.0, 0.0, 0.0, 0.0, 0.0f, 0.0f, 0.0, true, false);
        assertEquals(beforeUpdate, poses.sample(50_000_000L, 0.0, 64.0, 0.0, 0.0f));

        // Even a 20-block lag-spike jump (< TELEPORT_SNAP_DISTANCE) must NOT cause a C0 position jump at arrival!
        poses.acceptKinematics(50_000_000L, 11, 2.0, 64.0, 20.0, 0.0, 0.0, 1.0, 0.0f, 0.0f, 0.0, true, false);
        var rightAtPacket = poses.sample(50_000_000L, 2.0, 64.0, 20.0, 0.0f);
        assertEquals(beforeUpdate, rightAtPacket, "Position must be C0-continuous at packet arrival");

        // Subsequent frames chase smoothly toward the new target (C1 velocity change, no teleport).
        var after20ms = poses.sample(70_000_000L, 2.0, 64.0, 20.0, 0.0f);
        assertTrue(after20ms.z() > rightAtPacket.z() && after20ms.z() < 20.0);
        assertTrue(after20ms.x() > rightAtPacket.x() && after20ms.x() < 2.0);
    }

    @Test
    void kinematicTeleportSnapsImmediatelyWithoutErrorDecay() {
        var poses = new RemoteCarPose();
        poses.acceptKinematics(0L, 1, 0.0, 64.0, 0.0, 0.0, 0.0, 1.0, 0.0f, 0.0f, 0.0, true, false);
        poses.acceptKinematics(20_000_000L, 2, 50.0, 70.0, -30.0, 0.0, 0.0, 0.0, 90.0f, 0.0f, 0.0, true, true);
        var snapped = poses.sample(20_000_000L, 50.0, 70.0, -30.0, 90.0f);
        assertEquals(new RemoteCarPose.Pose(50.0, 70.0, -30.0, 90.0f), snapped);
    }
}
