package com.openwheelracing.content.item;

import com.openwheelracing.content.car.CarHardware;
import com.openwheelracing.registry.OWRDataComponents;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;

/**
 * Car hardware component item (chassis, engine, gearbox, wings, steering, electronics).
 * Displays its Design/Model label, short Registry ID, and qualitative spec tier without leaking raw numbers.
 */
public class CarPartItem extends Item {
    public CarPartItem(Properties properties) {
        super(properties);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, TooltipDisplay display, Consumer<Component> tooltip, TooltipFlag flag) {
        UUID regId = CarHardware.chassisId(stack);
        String model = stack.get(OWRDataComponents.PART_MODEL.get());
        Integer rating = stack.get(OWRDataComponents.PART_RATING.get());

        if (model != null && !model.isBlank()) {
            tooltip.accept(Component.translatable("tooltip.openwheelracing.team_vault.model", model)
                .withStyle(ChatFormatting.AQUA));
        } else {
            tooltip.accept(Component.translatable("tooltip.openwheelracing.part.stock")
                .withStyle(ChatFormatting.GRAY));
        }

        if (rating != null) {
            tooltip.accept(qualitativeTierComponent(rating));
        }

        if (regId != null) {
            String shortId = regId.toString().substring(0, 8);
            tooltip.accept(Component.translatable("tooltip.openwheelracing.team_vault.registry_id", shortId)
                .withStyle(ChatFormatting.DARK_GRAY));
        }
    }

    private static Component qualitativeTierComponent(int rating) {
        if (rating >= 112) {
            return Component.translatable("tooltip.openwheelracing.part.spec_high_plus").withStyle(ChatFormatting.GREEN);
        }
        if (rating >= 103) {
            return Component.translatable("tooltip.openwheelracing.part.spec_plus").withStyle(ChatFormatting.DARK_GREEN);
        }
        if (rating <= 88) {
            return Component.translatable("tooltip.openwheelracing.part.spec_low_minus").withStyle(ChatFormatting.RED);
        }
        if (rating <= 97) {
            return Component.translatable("tooltip.openwheelracing.part.spec_minus").withStyle(ChatFormatting.GOLD);
        }
        return Component.translatable("tooltip.openwheelracing.part.spec_baseline").withStyle(ChatFormatting.GRAY);
    }
}
