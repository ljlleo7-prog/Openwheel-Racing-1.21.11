package com.openwheelracing.client.sound;

import com.openwheelracing.content.entity.OpenwheelCarEntity;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.world.phys.Vec3;

final class CarEngineSoundCluster {
    private static final int RETRY_INTERVAL_TICKS = 10;

    private int ticksUntilRetry;
    private final CarEngineSoundInstance[] samples;
    private OpenwheelCarEntity car;
    private Vec3 listenerPosition;

    private CarEngineSoundCluster(OpenwheelCarEntity car, Vec3 listenerPosition) {
        this.car = car;
        this.listenerPosition = listenerPosition;
        samples = new CarEngineSoundInstance[CarEngineSoundInstance.sampleCount(car)];
        for (int i = 0; i < samples.length; i++) {
            samples[i] = CarEngineSoundInstance.rpmSample(car, listenerPosition, i);
        }
    }

    static CarEngineSoundCluster start(SoundManager soundManager, OpenwheelCarEntity car, Vec3 listenerPosition) {
        CarEngineSoundCluster cluster = new CarEngineSoundCluster(car, listenerPosition);
        for (CarEngineSoundInstance sample : cluster.samples) {
            soundManager.play(sample);
        }
        cluster.ticksUntilRetry = RETRY_INTERVAL_TICKS - 1;
        return cluster;
    }

    void replaceCar(OpenwheelCarEntity car) {
        this.car = car;
        for (CarEngineSoundInstance sample : samples) {
            sample.replaceCar(car);
        }
    }

    void updateListener(Vec3 listenerPosition) {
        this.listenerPosition = listenerPosition;
        for (CarEngineSoundInstance sample : samples) {
            sample.updateListener(listenerPosition);
        }
    }

    void update(SoundManager soundManager) {
        boolean retry = ticksUntilRetry == 0;
        ticksUntilRetry = retry ? RETRY_INTERVAL_TICKS - 1 : ticksUntilRetry - 1;
        int available = 0;
        for (int i = 0; i < samples.length; i++) {
            CarEngineSoundInstance sample = samples[i];
            if (retry && (sample.isStopped() || !soundManager.isActive(sample))) {
                sample = CarEngineSoundInstance.rpmSample(car, listenerPosition, i);
                samples[i] = sample;
                soundManager.play(sample);
            }
            if (!sample.isStopped() && soundManager.isActive(sample)) {
                available |= 1 << i;
            }
        }
        for (CarEngineSoundInstance sample : samples) {
            sample.setAvailableSamples(available);
        }
    }

    void stop(SoundManager soundManager) {
        for (CarEngineSoundInstance sample : samples) {
            soundManager.stop(sample);
        }
    }
}
