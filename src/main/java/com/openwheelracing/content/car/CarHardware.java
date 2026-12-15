package com.openwheelracing.content.car;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.openwheelracing.content.item.PrototypeCarItem;
import com.openwheelracing.registry.OWRDataComponents;
import java.util.EnumMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.component.DataComponents;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.item.ItemStack;

/** Fitted hardware belongs to the assembly, whose identity comes from its chassis. */
public record CarHardware(Map<Slot, Part> parts) {
    public enum Slot implements StringRepresentable {
        CHASSIS, ENGINE, GEARBOX, STEERING, ELECTRONICS, FRONT_WING, REAR_WING;

        @Override
        public String getSerializedName() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    public record Part(UUID id, int rating, String model) {
        public static final Codec<Part> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            UUIDUtil.CODEC.fieldOf("id").forGetter(Part::id),
            Codec.intRange(0, 125).fieldOf("rating").forGetter(Part::rating),
            Codec.sizeLimitedString(80).optionalFieldOf("model", "stock").forGetter(Part::model)
        ).apply(instance, Part::new));

        public static Part from(ItemStack item, Slot slot) {
            UUID id = slot == Slot.CHASSIS ? chassisId(item) : item.get(OWRDataComponents.PART_REGISTRY_ID.get());
            return new Part(id == null ? UUID.randomUUID() : id, item.getOrDefault(OWRDataComponents.PART_RATING.get(), 100),
                item.getOrDefault(OWRDataComponents.PART_MODEL.get(), "stock"));
        }

        public void writeTo(ItemStack item, Slot slot) {
            if (slot == Slot.CHASSIS) {
                PrototypeCarItem.assignRegistryId(item, id);
            } else {
                item.set(OWRDataComponents.PART_REGISTRY_ID.get(), id);
                item.set(DataComponents.MAX_STACK_SIZE, 1);
            }
            item.set(OWRDataComponents.PART_RATING.get(), rating);
            item.set(OWRDataComponents.PART_MODEL.get(), model);
        }
    }

    public static final CarHardware LEGACY = new CarHardware(Map.of());
    public static final Codec<CarHardware> CODEC =
        Codec.unboundedMap(StringRepresentable.fromEnum(Slot::values), Part.CODEC).xmap(CarHardware::new, CarHardware::parts);

    public CarHardware {
        parts = Map.copyOf(parts);
    }

    public static UUID chassisId(ItemStack item) {
        CarHardware hardware = item.get(OWRDataComponents.CAR_HARDWARE.get());
        Part installed = hardware == null ? null : hardware.parts().get(Slot.CHASSIS);
        if (installed != null) return installed.id();
        UUID id = item.get(OWRDataComponents.CAR_REGISTRY_ID.get());
        return id != null ? id : item.get(OWRDataComponents.PART_REGISTRY_ID.get());
    }

    public CarHardware with(Slot slot, Part part) {
        EnumMap<Slot, Part> updated = new EnumMap<>(Slot.class);
        updated.putAll(parts);
        updated.put(slot, part);
        return new CarHardware(updated);
    }

    /**
     * Ensures every car hardware slot is populated; missing or legacy slots default to
     * baseline stock components (rating 100, model "stock").
     */
    public CarHardware withBaselineDefaults(UUID chassisId) {
        UUID baseId = chassisId != null ? chassisId : UUID.randomUUID();
        EnumMap<Slot, Part> complete = new EnumMap<>(Slot.class);
        for (Slot slot : Slot.values()) {
            Part existing = parts.get(slot);
            if (existing != null) {
                complete.put(slot, existing);
            } else {
                UUID partId = slot == Slot.CHASSIS
                    ? baseId
                    : UUID.nameUUIDFromBytes(("owr-baseline:" + baseId + ":" + slot.getSerializedName())
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8));
                complete.put(slot, new Part(partId, 100, "stock"));
            }
        }
        return new CarHardware(complete);
    }

    public static boolean isRegistered(ItemStack item) {
        if (item == null || item.isEmpty()) return false;
        if (item.has(OWRDataComponents.CAR_REGISTRY_ID.get()) || item.has(OWRDataComponents.PART_REGISTRY_ID.get())) {
            return true;
        }
        CarHardware hardware = item.get(OWRDataComponents.CAR_HARDWARE.get());
        return hardware != null && !hardware.parts().isEmpty();
    }

    public static void enforceUnstackableIfRegistered(ItemStack item) {
        if (isRegistered(item)) {
            item.set(DataComponents.MAX_STACK_SIZE, 1);
        }
    }

    public static void applyChassis(ItemStack assembly, CarHardware hardware) {
        assembly.set(OWRDataComponents.CAR_HARDWARE.get(), hardware);
        assembly.set(DataComponents.MAX_STACK_SIZE, 1);
        Part chassis = hardware.parts.get(Slot.CHASSIS);
        if (chassis != null) chassis.writeTo(assembly, Slot.CHASSIS);
    }

    public int rating(Slot slot) {
        Part part = parts.get(slot);
        return part == null ? 100 : part.rating();
    }

    public static double physicsFactor(int bits, Slot slot) {
        int offset = switch (slot) {
            case ENGINE -> 0;
            case GEARBOX -> 7;
            case STEERING -> 14;
            case CHASSIS -> 21;
            default -> throw new IllegalArgumentException("No scalar physics factor for " + slot);
        };
        return Math.max(75, (bits >>> offset) & 127) / 100.0;
    }

    public static boolean electronicsActive(int bits) {
        return (bits & (1 << 28)) != 0;
    }

    public int physicsBits() {
        return rating(Slot.ENGINE) | rating(Slot.GEARBOX) << 7 | rating(Slot.STEERING) << 14
            | rating(Slot.CHASSIS) << 21 | (rating(Slot.ELECTRONICS) > 0 ? 1 << 28 : 0);
    }

    public int wingPhysicsBits() {
        return (rating(Slot.FRONT_WING) & 127) | ((rating(Slot.REAR_WING) & 127) << 7);
    }

    public static double wingFactor(int wingBits, Slot slot) {
        int offset = switch (slot) {
            case FRONT_WING -> 0;
            case REAR_WING -> 7;
            default -> throw new IllegalArgumentException("No wing physics factor for " + slot);
        };
        return Math.max(75, (wingBits >>> offset) & 127) / 100.0;
    }

    /** Comma-separated UUIDs of all installed parts, used to resolve live car-authoritative R&D specs. */
    public String installedPartIdsCsv() {
        if (parts.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (Slot slot : Slot.values()) {
            Part part = parts.get(slot);
            if (part != null && part.id() != null) {
                if (!sb.isEmpty()) sb.append(',');
                sb.append(part.id());
            }
        }
        return sb.toString();
    }
}
