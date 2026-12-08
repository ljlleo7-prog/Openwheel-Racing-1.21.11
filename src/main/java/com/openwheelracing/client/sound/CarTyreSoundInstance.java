package com.openwheelracing.client.sound;

import com.openwheelracing.content.entity.OpenwheelCarEntity;
import com.openwheelracing.content.entity.VehiclePhysics;
import com.openwheelracing.registry.OWRSoundEvents;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;

final class CarTyreSoundInstance extends AbstractTickableSoundInstance {
    private final Wheel wheel;
    private OpenwheelCarEntity car;
    private Vec3 listenerPosition;
    private Vec3 previousSourcePosition;

    private CarTyreSoundInstance(OpenwheelCarEntity car, Vec3 listenerPosition, Wheel wheel) {
        super(OWRSoundEvents.CAR_TYRE_SQUEAL.get(), SoundSource.PLAYERS, RandomSource.create());
        this.car = car;
        this.listenerPosition = listenerPosition;
        this.wheel = wheel;
        looping = true;
        delay = 0;
        attenuation = Attenuation.LINEAR;
        volume = 0.0f;
        pitch = 1.0f;
        Vec3 position = car.getWheelSoundPosition(wheel.sideOffset, wheel.lengthOffset);
        x = position.x;
        y = position.y;
        z = position.z;
        previousSourcePosition = new Vec3(x, y, z);
    }

    static CarTyreSoundInstance frontLeft(OpenwheelCarEntity car, Vec3 listenerPosition) {
        return new CarTyreSoundInstance(car, listenerPosition, Wheel.FRONT_LEFT);
    }

    static CarTyreSoundInstance frontRight(OpenwheelCarEntity car, Vec3 listenerPosition) {
        return new CarTyreSoundInstance(car, listenerPosition, Wheel.FRONT_RIGHT);
    }

    static CarTyreSoundInstance rearLeft(OpenwheelCarEntity car, Vec3 listenerPosition) {
        return new CarTyreSoundInstance(car, listenerPosition, Wheel.REAR_LEFT);
    }

    static CarTyreSoundInstance rearRight(OpenwheelCarEntity car, Vec3 listenerPosition) {
        return new CarTyreSoundInstance(car, listenerPosition, Wheel.REAR_RIGHT);
    }

    void replaceCar(OpenwheelCarEntity car) {
        if (this.car != null && this.car.getId() == car.getId()) {
            this.car = car;
            return;
        }

        this.car = car;
        Vec3 position = car.getWheelSoundPosition(wheel.sideOffset, wheel.lengthOffset);
        x = position.x;
        y = position.y;
        z = position.z;
        previousSourcePosition = position;
    }

    void updateListener(Vec3 listenerPosition) {
        this.listenerPosition = listenerPosition;
    }

    @Override
    public boolean canStartSilent() {
        return true;
    }

    @Override
    public boolean canPlaySound() {
        return car != null && car.isAlive() && !car.isRemoved();
    }

    @Override
    public void tick() {
        if (!canPlaySound()) {
            stop();
            return;
        }

        previousSourcePosition = new Vec3(x, y, z);
        Vec3 position = car.getWheelSoundPosition(wheel.sideOffset, wheel.lengthOffset);
        x = position.x;
        y = position.y;
        z = position.z;

        float slip = car.getTyreSlipIntensity();
        float speedKmh = car.getSpeedKmh();
        float speed = Mth.clamp(speedKmh / 45.0f, 0.0f, 1.0f);
        float distance = (float) listenerPosition.distanceTo(position);
        float kineticScrubSpeed = Math.max(0.0f,
            wheel.scrubSpeed(car) - (float) VehiclePhysics.KINETIC_SCRUB_SPEED_THRESHOLD);
        float scrub = Mth.clamp(kineticScrubSpeed / 18.0f, 0.0f, 1.0f);
        float audibleSlip = Mth.clamp((Math.max(slip, scrub) - 0.03f) / 0.97f, 0.0f, 1.0f);
        float corneringVolume = 0.65f * audibleSlip * (0.25f + 0.75f * Math.max(speed, scrub));

        // A locked wheel still scrubs hard at speeds where the aggregate slip mix is quiet.
        float scrubFraction = kineticScrubSpeed / Math.max(2.0f, speedKmh / 3.6f);
        float heavyScrub = Mth.clamp((scrubFraction - 0.25f) / 0.60f, 0.0f, 1.0f);
        float scrubVolume = 0.85f * heavyScrub * Mth.clamp(kineticScrubSpeed / 4.0f, 0.0f, 1.0f);
        volume = wheel.volumeMultiplier * Math.max(corneringVolume, scrubVolume) * CarSoundPhysics.attenuation(distance);
        float tyrePitch = 0.94f + 0.12f * speed + 0.08f * audibleSlip + wheel.pitchOffset;
        pitch = CarSoundPhysics.doppler(tyrePitch, position, previousSourcePosition, listenerPosition);
    }

    private enum Wheel {
        FRONT_LEFT(-0.85, 1.05, 1.0f, 0.04f),
        FRONT_RIGHT(0.85, 1.05, 1.0f, 0.02f),
        REAR_LEFT(-0.85, -1.05, 0.75f, -0.02f),
        REAR_RIGHT(0.85, -1.05, 0.75f, -0.04f);

        private final double sideOffset;
        private final double lengthOffset;
        private final float volumeMultiplier;
        private final float pitchOffset;

        Wheel(double sideOffset, double lengthOffset, float volumeMultiplier, float pitchOffset) {
            this.sideOffset = sideOffset;
            this.lengthOffset = lengthOffset;
            this.volumeMultiplier = volumeMultiplier;
            this.pitchOffset = pitchOffset;
        }

        private float scrubSpeed(OpenwheelCarEntity car) {
            return switch (this) {
                case FRONT_LEFT -> car.getTyreScrubSpeedFlMetersPerSecond();
                case FRONT_RIGHT -> car.getTyreScrubSpeedFrMetersPerSecond();
                case REAR_LEFT -> car.getTyreScrubSpeedRlMetersPerSecond();
                case REAR_RIGHT -> car.getTyreScrubSpeedRrMetersPerSecond();
            };
        }
    }
}
