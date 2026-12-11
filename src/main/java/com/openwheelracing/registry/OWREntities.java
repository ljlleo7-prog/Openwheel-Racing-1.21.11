package com.openwheelracing.registry;

import com.openwheelracing.OpenwheelRacing;
import com.openwheelracing.content.entity.OpenwheelCarEntity;
import com.openwheelracing.content.entity.SafetyCarEntity;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.DeferredHolder;

public final class OWREntities {
    public static final DeferredRegister<EntityType<?>> ENTITY_TYPES = DeferredRegister.create(Registries.ENTITY_TYPE, OpenwheelRacing.MODID);

    public static final DeferredHolder<EntityType<?>, EntityType<OpenwheelCarEntity>> PROTOTYPE_CAR = ENTITY_TYPES.register("prototype_car",
        () -> EntityType.Builder.of(OpenwheelCarEntity::new, MobCategory.MISC)
            .sized(1.15f, 1.05f)
            .clientTrackingRange(10)
            .updateInterval(2)
            .build(ResourceKey.create(Registries.ENTITY_TYPE, Identifier.fromNamespaceAndPath(OpenwheelRacing.MODID, "prototype_car")))
    );

    public static final DeferredHolder<EntityType<?>, EntityType<SafetyCarEntity>> SAFETY_CAR = ENTITY_TYPES.register("safety_car",
        () -> EntityType.Builder.of(SafetyCarEntity::new, MobCategory.MISC)
            .sized(1.7f, 1.25f)
            .clientTrackingRange(10)
            .updateInterval(2)
            .build(ResourceKey.create(Registries.ENTITY_TYPE, Identifier.fromNamespaceAndPath(OpenwheelRacing.MODID, "safety_car")))
    );

    private OWREntities() {
    }

    public static void register(IEventBus modBus) {
        ENTITY_TYPES.register(modBus);
    }
}
