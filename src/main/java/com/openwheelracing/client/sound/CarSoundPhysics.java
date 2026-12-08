package com.openwheelracing.client.sound;

import net.minecraft.world.phys.Vec3;

final class CarSoundPhysics {
    static final double MAX_AUDIBLE_DISTANCE = 112.0;
    static final double MAX_AUDIBLE_DISTANCE_SQR = MAX_AUDIBLE_DISTANCE * MAX_AUDIBLE_DISTANCE;
    static final double SPEED_OF_SOUND = 343.0;

    private CarSoundPhysics() {
    }

    static float crossfadeGain(float rpm, int index, int availableSamples, float[] sampleRpms) {
        if ((availableSamples & (1 << index)) == 0) return 0.0f;

        int neighbor = index;
        int step = rpm < sampleRpms[index] ? -1 : 1;
        do {
            neighbor += step;
        } while (neighbor >= 0 && neighbor < sampleRpms.length && (availableSamples & (1 << neighbor)) == 0);
        if (neighbor < 0 || neighbor >= sampleRpms.length) return 1.0f;

        float blend = Math.clamp((rpm - sampleRpms[index]) / (sampleRpms[neighbor] - sampleRpms[index]), 0.0f, 1.0f);
        return 1.0f - blend * blend * (3.0f - 2.0f * blend);
    }

    static float attenuation(double distance) {
        if (distance >= MAX_AUDIBLE_DISTANCE) {
            return 0.0f;
        }
        double normalized = distance / MAX_AUDIBLE_DISTANCE;
        return (float) (1.0 / (1.0 + 3.5 * normalized * normalized));
    }

    static float doppler(float basePitch, Vec3 sourcePosition, Vec3 previousSourcePosition, Vec3 listenerPosition) {
        double sourceVelocity = sourcePosition.subtract(previousSourcePosition).length();
        if (sourceVelocity <= 0.0001) {
            return basePitch;
        }

        Vec3 sourceToListener = listenerPosition.subtract(sourcePosition);
        double distance = sourceToListener.length();
        if (distance <= 0.0001) {
            return basePitch;
        }

        Vec3 direction = sourceToListener.scale(1.0 / distance);
        Vec3 sourceVelocityVec = sourcePosition.subtract(previousSourcePosition);
        double radialSpeed = sourceVelocityVec.dot(direction);
        double ratio = SPEED_OF_SOUND / Math.max(1.0, SPEED_OF_SOUND - radialSpeed);
        return (float) (basePitch * ratio);
    }
}
