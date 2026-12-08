package com.openwheelracing.content.entity;

import com.openwheelracing.content.car.PrototypeCarSetup;
import com.openwheelracing.content.car.TyreType;
import com.openwheelracing.content.item.SafetyCarItem;
import com.openwheelracing.registry.OWRItems;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

public class SafetyCarEntity extends OpenwheelCarEntity {
    public static final PrototypeCarSetup SAFETY_CAR_SETUP = new PrototypeCarSetup(2, 4, 3, 1);
    private static final VehicleProfile SAFETY_CAR_PROFILE = new VehicleProfile(
        1_630.0, 2.63, 1.68, 0.47, 2_250.0, 0.72, 0.43, 0.52, 430_000.0, 0.0,
        34_000.0, 0.58, 1.24, 1.45, 250_000.0, 220_000.0, 230_000.0, 280_000.0,
        Math.toRadians(38.0), Math.toRadians(4.0), 1.0 / SAFETY_CAR_SETUP.powerMultiplier(), 0.55, 850.0, 3900.0, 7200.0, 7800.0,
        360.0, new double[] {850.0, 1500.0, 2100.0, 3000.0, 4500.0, 5500.0, 6250.0, 7200.0},
        new double[] {0.06, 0.21, 0.36, 0.51, 0.77, 0.94, 1.00, 0.90},
        55.0, new double[] {0.0, 75.0, 112.0, 154.0, 200.0, 245.0, 285.0, 318.0},
        1.75, OWRItems.SAFETY_CAR_SPAWN
    );

    public SafetyCarEntity(EntityType<? extends SafetyCarEntity> entityType, Level level) {
        super(entityType, level);
        setSetup(SAFETY_CAR_SETUP);
        setDamagePercent(0.0f);
        setTyreWearPercentAndSync(0.0f);
        setAbsEnabled(true);
        setTractionControlEnabled(true);
    }

    @Override
    protected Vec3 seatOffset() {
        return super.seatOffset().add(0.0, 0.14, 0.0);
    }

    @Override
    protected TyreType normalizeTyreType(TyreType type) {
        return TyreType.WET;
    }

    @Override
    protected VehicleProfile vehicleProfile() {
        return SAFETY_CAR_PROFILE;
    }

    @Override
    public boolean participatesInRaceTiming() {
        return false;
    }

    @Override
    public boolean isSafetyCar() {
        return true;
    }

    @Override
    public void setSetup(PrototypeCarSetup setup) {
        super.setSetup(SAFETY_CAR_SETUP);
    }

    @Override
    public void setDrsActive(boolean active) {
        super.setDrsActive(false);
    }

    @Override
    public void toggleDrs() {
        setDrsActive(false);
    }

    @Override
    public void setErsMode(int mode) {
        super.setErsMode(ERS_MODE_HARVEST);
    }

    @Override
    public void cycleErsMode(int direction) {
        setErsMode(ERS_MODE_HARVEST);
    }

    @Override
    public void cycleErsModeLocal(int direction) {
        setErsMode(ERS_MODE_HARVEST);
    }

    @Override
    public void setErsEnergyJoules(double energyJoules) {
        super.setErsEnergyJoules(0.0);
    }

    @Override
    public void applyErsLimits(int maxCapacityMj, int maxBalancedDeployKw, int maxAttackDeployKw, int maxHarvestNegativeKw) {
        setErsMode(ERS_MODE_HARVEST);
        setErsEnergyJoules(0.0);
    }

    @Override
    protected float normalizeDamagePercent(float damage) {
        return 0.0f;
    }

    @Override
    protected float normalizeTyreWearPercent(float tyreWear) {
        return 0.0f;
    }

    @Override
    protected boolean takesDamage() {
        return false;
    }

    @Override
    protected boolean usesTyreCondition() {
        return false;
    }

    @Override
    protected ItemStack createPickupItem() {
        ItemStack item = SafetyCarItem.create(getDamagePercent(), getTyreWearPercent());
        item.set(com.openwheelracing.registry.OWRDataComponents.TYRES_FITTED.get(), hasTyres());
        item.set(com.openwheelracing.registry.OWRDataComponents.TYRE_TYPE.get(), getTyreType().id());
        item.set(com.openwheelracing.registry.OWRDataComponents.TYRE_COMPOUND.get(), getTyreCompound());
        return item;
    }
}
