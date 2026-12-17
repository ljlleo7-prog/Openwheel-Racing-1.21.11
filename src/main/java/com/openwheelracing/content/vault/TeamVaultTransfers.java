package com.openwheelracing.content.vault;

import com.google.gson.JsonObject;
import com.openwheelracing.OpenwheelRacing;
import com.openwheelracing.content.car.CarHardware;
import com.openwheelracing.content.item.PrototypeCarItem;
import com.openwheelracing.registry.OWRDataComponents;
import com.openwheelracing.registry.OWRItems;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Base64;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.NameAndId;
import net.minecraft.world.item.ItemStack;

/** Moves one physical item between player data and the website using a persisted, replayable operation. */
public final class TeamVaultTransfers {
    public enum Result {
        NONE, DEPOSITED, CHECKED_OUT, REJECTED, PENDING, INVENTORY_FULL, UNSUPPORTED, SAVE_FAILED
    }

    private static final String OPERATION = "OWRTeamVaultOperation";
    private static final String SAVE_MARKER = "OWRTeamVaultSaveMarker";
    private static final int MAX_PAYLOAD_LENGTH = 262_144;
    private static final Set<ServerPlayer> IN_FLIGHT = new HashSet<>();

    private TeamVaultTransfers() {}

    public static boolean pending(ServerPlayer player) {
        return player.getPersistentData().contains(OPERATION);
    }

    public static boolean supported(ItemStack stack) {
        return family(stack) != null;
    }

    public static void deposit(ServerPlayer player, Consumer<Result> done) {
        deposit(player, player.getInventory().getSelectedSlot(), done);
    }

    public static void deposit(ServerPlayer player, int slot, Consumer<Result> done) {
        if (pending(player)) {
            resume(player, done);
            return;
        }
        if (slot < 0 || slot >= 9) {
            done.accept(Result.UNSUPPORTED);
            return;
        }

        var inventory = player.getInventory();
        ItemStack original = inventory.getItem(slot);
        String family = family(original);
        if (family == null) {
            done.accept(Result.UNSUPPORTED);
            return;
        }

        ItemStack staged = original.copyWithCount(1);
        UUID id = identity(staged, family);
        if (id == null) id = UUID.randomUUID();
        if (family.equals("car") || family.equals("chassis")) {
            PrototypeCarItem.assignRegistryId(staged, id);
            staged.remove(OWRDataComponents.PART_REGISTRY_ID.get());
        } else {
            staged.set(OWRDataComponents.PART_REGISTRY_ID.get(), id);
            staged.set(DataComponents.MAX_STACK_SIZE, 1);
        }

        CompoundTag operation = operation("deposit", family);
        operation.putString("id", id.toString());
        operation.putString("model", staged.getOrDefault(OWRDataComponents.PART_MODEL.get(), "stock"));
        operation.putInt("rating", staged.getOrDefault(OWRDataComponents.PART_RATING.get(), 100));
        if (family.equals("car")) {
            CarHardware existingHw = staged.getOrDefault(OWRDataComponents.CAR_HARDWARE.get(), CarHardware.LEGACY);
            CarHardware completeHw = existingHw.withBaselineDefaults(id);
            CarHardware.applyChassis(staged, completeHw);
            operation.putString("installedComponents", serializeInstalledComponents(existingHw, completeHw).toString());
        }
        try {
            operation.putString("item", encode(player, staged));
        } catch (IOException | RuntimeException ex) {
            done.accept(Result.UNSUPPORTED);
            return;
        }

        inventory.setItem(slot, original.getCount() == 1 ? ItemStack.EMPTY : original.copyWithCount(original.getCount() - 1));
        player.getPersistentData().put(OPERATION, operation);
        if (!persist(player)) {
            inventory.setItem(slot, original);
            player.getPersistentData().remove(OPERATION);
            done.accept(Result.SAVE_FAILED);
            return;
        }
        player.inventoryMenu.broadcastChanges();
        resume(player, done);
    }

    public static void checkout(ServerPlayer player, String family, UUID itemId, Consumer<Result> done) {
        if (pending(player)) {
            resume(player, done);
            return;
        }
        if (player.getInventory().getFreeSlot() < 0) {
            done.accept(Result.INVENTORY_FULL);
            return;
        }
        var operation = operation("checkout", family);
        if (itemId != null) operation.putString("id", itemId.toString());
        player.getPersistentData().put(OPERATION, operation);
        if (!persist(player)) {
            player.getPersistentData().remove(OPERATION);
            done.accept(Result.SAVE_FAILED);
            return;
        }
        resume(player, done);
    }

    public static void resume(ServerPlayer player, Consumer<Result> done) {
        var pending = player.getPersistentData().getCompound(OPERATION);
        if (pending.isEmpty()) {
            done.accept(Result.NONE);
            return;
        }
        if (!IN_FLIGHT.add(player)) {
            done.accept(Result.PENDING);
            return;
        }
        CompoundTag operation = pending.get();
        JsonObject request = new JsonObject();
        for (String key : operation.keySet()) {
            if (key.equals("rating")) {
                request.addProperty(key, operation.getIntOr(key, 100));
                continue;
            }
            String value = operation.getStringOr(key, "");
            if (key.equals("installedComponents") && !value.isBlank()) {
                try {
                    request.add(key, com.google.gson.JsonParser.parseString(value).getAsJsonObject());
                    continue;
                } catch (RuntimeException ignored) {
                    // Fall back to omitting malformed local tag
                }
            }
            request.addProperty(key, value);
        }
        var server = player.level().getServer();
        TeamVaultClient.transfer(player.getUUID(), request).thenAccept(reply -> server.execute(() -> {
            IN_FLIGHT.remove(player);
            if (server.getPlayerList().getPlayer(player.getUUID()) != player) return;
            if (!player.getPersistentData().getCompound(OPERATION).map(operation::equals).orElse(false)) return;
            done.accept(finish(player, operation, reply));
        }));
    }

    private static Result finish(ServerPlayer player, CompoundTag operation, JsonObject reply) {
        if (reply == null) return Result.PENDING;
        String action = operation.getStringOr("action", "");
        String family = operation.getStringOr("family", "");
        ItemStack delivered = ItemStack.EMPTY;
        Result result;
        try {
            if (!operation.getStringOr("operation", "").equals(reply.get("operation").getAsString())
                || !action.equals(reply.get("action").getAsString())) return Result.PENDING;
            String outcome = reply.get("outcome").getAsString();
            if (outcome.equals("rejected")) {
                result = Result.REJECTED;
                if (action.equals("deposit")) delivered = decode(player, operation.getStringOr("item", ""));
            } else if (action.equals("deposit") && outcome.equals("deposited")) {
                result = Result.DEPOSITED;
            } else if (action.equals("checkout") && outcome.equals("checked_out")) {
                result = Result.CHECKED_OUT;
                UUID itemId = UUID.fromString(reply.get("id").getAsString());
                if (reply.has("item")) {
                    delivered = decode(player, reply.get("item").getAsString());
                } else if (reply.has("manufactured") && reply.get("manufactured").getAsBoolean()) {
                    delivered = mintManufacturedPart(family, itemId);
                    if (delivered.isEmpty()) return Result.PENDING;
                } else {
                    return Result.PENDING;
                }
                if (family.equals("car") && !operation.getStringOr("id", "").equals(reply.get("id").getAsString()))
                    return Result.PENDING;
                if (!family.equals(family(delivered)) || !itemId.equals(identity(delivered, family)))
                    return Result.PENDING;
                if (reply.has("rating") && (family.equals("chassis") || family.equals("engine")
                        || family.equals("gearbox") || family.equals("front_wing") || family.equals("rear_wing")
                        || family.equals("steering_controls") || family.equals("racing_electronics"))) {
                    int rating = reply.get("rating").getAsInt();
                    if (rating >= 75 && rating <= 125) delivered.set(OWRDataComponents.PART_RATING.get(), rating);
                }
                if (reply.has("model")) {
                    String model = reply.get("model").getAsString();
                    if (!model.isBlank() && model.length() <= 80) {
                        if (family.equals("car")) {
                            String decodedModel = delivered.getOrDefault(OWRDataComponents.PART_MODEL.get(), "stock");
                            if ("stock".equalsIgnoreCase(decodedModel) && !"stock".equalsIgnoreCase(model)) {
                                delivered.set(OWRDataComponents.PART_MODEL.get(), model);
                                if (reply.has("rating")) {
                                    int rating = reply.get("rating").getAsInt();
                                    if (rating >= 75 && rating <= 125) delivered.set(OWRDataComponents.PART_RATING.get(), rating);
                                }
                                CarHardware hardware = delivered.getOrDefault(OWRDataComponents.CAR_HARDWARE.get(), CarHardware.LEGACY)
                                    .withBaselineDefaults(itemId);
                                var chassis = CarHardware.Part.from(delivered, CarHardware.Slot.CHASSIS);
                                CarHardware.applyChassis(delivered, hardware.with(CarHardware.Slot.CHASSIS, chassis));
                            }
                        } else {
                            delivered.set(OWRDataComponents.PART_MODEL.get(), model);
                        }
                    }
                }
                if (family.equals("car")) {
                    CarHardware hardware = delivered.getOrDefault(OWRDataComponents.CAR_HARDWARE.get(), CarHardware.LEGACY)
                        .withBaselineDefaults(itemId);
                    if (reply.has("installedComponents") && reply.get("installedComponents").isJsonObject()) {
                        hardware = applyServerInstalledComponents(hardware, reply.getAsJsonObject("installedComponents"), itemId);
                    }
                    CarHardware.applyChassis(delivered, hardware);
                }
                delivered.set(DataComponents.MAX_STACK_SIZE, 1);
                CarHardware.enforceUnstackableIfRegistered(delivered);
            } else return Result.PENDING;
        } catch (IOException | RuntimeException ex) {
            return Result.PENDING;
        }

        var inventory = player.getInventory();
        int slot = delivered.isEmpty() ? -1 : inventory.getFreeSlot();
        if (!delivered.isEmpty() && slot < 0) return Result.INVENTORY_FULL;
        if (slot >= 0) inventory.setItem(slot, delivered);
        player.getPersistentData().remove(OPERATION);
        if (!persist(player)) {
            if (slot >= 0) inventory.setItem(slot, ItemStack.EMPTY);
            player.getPersistentData().put(OPERATION, operation);
            return Result.SAVE_FAILED;
        }
        player.inventoryMenu.broadcastChanges();
        return result;
    }

    private static JsonObject serializeInstalledComponents(CarHardware original, CarHardware complete) {
        JsonObject out = new JsonObject();
        for (CarHardware.Slot slot : CarHardware.Slot.values()) {
            String familyKey = switch (slot) {
                case CHASSIS -> "chassis";
                case ENGINE -> "engine";
                case GEARBOX -> "gearbox";
                case FRONT_WING -> "front_wing";
                case REAR_WING -> "rear_wing";
                case STEERING -> "steering_controls";
                case ELECTRONICS -> "racing_electronics";
            };
            CarHardware.Part part = complete.parts().get(slot);
            boolean wasBaseline = !original.parts().containsKey(slot)
                || ("stock".equalsIgnoreCase(part.model()) && part.rating() == 100);
            JsonObject entry = new JsonObject();
            entry.addProperty("id", part.id().toString());
            entry.addProperty("model", part.model());
            entry.addProperty("rating", part.rating());
            entry.addProperty("baseline", wasBaseline);
            out.add(familyKey, entry);
        }
        return out;
    }

    private static CarHardware applyServerInstalledComponents(CarHardware base, JsonObject installed, UUID carId) {
        CarHardware updated = base.withBaselineDefaults(carId);
        for (CarHardware.Slot slot : CarHardware.Slot.values()) {
            String key = switch (slot) {
                case CHASSIS -> "chassis";
                case ENGINE -> "engine";
                case GEARBOX -> "gearbox";
                case FRONT_WING -> "front_wing";
                case REAR_WING -> "rear_wing";
                case STEERING -> "steering_controls";
                case ELECTRONICS -> "racing_electronics";
            };
            if (!installed.has(key) || !installed.get(key).isJsonObject()) continue;
            JsonObject entry = installed.getAsJsonObject(key);
            UUID partId = slot == CarHardware.Slot.CHASSIS ? carId : null;
            if (partId == null && entry.has("id") && entry.get("id").isJsonPrimitive()) {
                try { partId = UUID.fromString(entry.get("id").getAsString()); } catch (IllegalArgumentException ignored) {}
            }
            if (partId == null) partId = updated.parts().get(slot).id();
            String model = entry.has("model") && entry.get("model").isJsonPrimitive() ? entry.get("model").getAsString() : "stock";
            if (model.isBlank() || model.length() > 80) model = "stock";
            int rating = entry.has("rating") && entry.get("rating").isJsonPrimitive()
                ? Math.clamp(entry.get("rating").getAsInt(), 0, 125) : 100;
            updated = updated.with(slot, new CarHardware.Part(partId, rating, model));
        }
        return updated;
    }

    private static CompoundTag operation(String action, String family) {
        CompoundTag tag = new CompoundTag();
        tag.putString("operation", UUID.randomUUID().toString());
        tag.putString("action", action);
        tag.putString("family", family);
        return tag;
    }

    private static boolean persist(ServerPlayer player) {
        // The operation marker and player inventory are written in the same player data file.
        // Confirm the write before publishing a deposit or treating an item delivery as complete.
        String marker = UUID.randomUUID().toString();
        player.getPersistentData().putString(SAVE_MARKER, marker);
        var storage = player.level().getServer().getPlayerList().getPlayerIo();
        storage.save(player);
        return storage.load(new NameAndId(player.getGameProfile()))
            .flatMap(tag -> tag.getCompound("NeoForgeData"))
            .flatMap(tag -> tag.getString(SAVE_MARKER)).filter(marker::equals).isPresent();
    }

    private static ItemStack mintManufacturedPart(String family, UUID itemId) {
        var holder = switch (family) {
            case "chassis" -> OWRItems.CHASSIS;
            case "engine" -> OWRItems.ENGINE;
            case "gearbox" -> OWRItems.GEARBOX;
            case "front_wing" -> OWRItems.FRONT_WING;
            case "rear_wing" -> OWRItems.REAR_WING;
            case "steering_controls" -> OWRItems.STEERING_CONTROLS;
            case "racing_electronics" -> OWRItems.RACING_ELECTRONICS;
            default -> null;
        };
        if (holder == null) return ItemStack.EMPTY;
        ItemStack stack = new ItemStack(holder.get());
        if (family.equals("chassis")) {
            PrototypeCarItem.assignRegistryId(stack, itemId);
        } else {
            stack.set(OWRDataComponents.PART_REGISTRY_ID.get(), itemId);
            stack.set(DataComponents.MAX_STACK_SIZE, 1);
        }
        return stack;
    }

    private static String family(ItemStack stack) {
        if (stack.isEmpty()) return null;
        var key = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (!key.getNamespace().equals(OpenwheelRacing.MODID)) return null;
        if (key.getPath().equals("prototype_car_spawn")) return "car";
        return TeamVaultClient.COMPONENTS.contains(key.getPath()) && !key.getPath().equals("unclassified")
            ? key.getPath() : null;
    }

    private static UUID identity(ItemStack stack, String family) {
        return family.equals("car") || family.equals("chassis")
            ? CarHardware.chassisId(stack) : stack.get(OWRDataComponents.PART_REGISTRY_ID.get());
    }

    private static String encode(ServerPlayer player, ItemStack stack) throws IOException {
        var ops = RegistryOps.create(NbtOps.INSTANCE, player.registryAccess());
        CompoundTag root = new CompoundTag();
        root.put("stack", ItemStack.SINGLE_ITEM_CODEC.encodeStart(ops, stack).getOrThrow());
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        NbtIo.writeCompressed(root, bytes);
        String encoded = Base64.getEncoder().encodeToString(bytes.toByteArray());
        if (encoded.length() > MAX_PAYLOAD_LENGTH) throw new IOException("Vault item payload exceeds size limit");
        return encoded;
    }

    private static ItemStack decode(ServerPlayer player, String encoded) throws IOException {
        if (encoded.length() > MAX_PAYLOAD_LENGTH) throw new IOException("Vault item payload exceeds size limit");
        var bytes = new ByteArrayInputStream(Base64.getDecoder().decode(encoded));
        var root = NbtIo.readCompressed(bytes, NbtAccounter.create(2_097_152));
        var ops = RegistryOps.create(NbtOps.INSTANCE, player.registryAccess());
        return ItemStack.SINGLE_ITEM_CODEC.parse(ops, root.get("stack")).getOrThrow();
    }
}
