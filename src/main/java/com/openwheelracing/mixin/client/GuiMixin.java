package com.openwheelracing.mixin.client;

import com.openwheelracing.client.hud.CarHudOverlay;
import net.minecraft.client.gui.Gui;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Gui.class)
public abstract class GuiMixin {
    @Inject(method = "setOverlayMessage", at = @At("HEAD"), cancellable = true)
    private void openwheelracing$placeCockpitFeedback(Component message, boolean animateColor, CallbackInfo ci) {
        if (message.getContents() instanceof TranslatableContents translated
                && translated.getKey().startsWith("message.openwheelracing.cockpit.")
                && CarHudOverlay.showCockpitFeedback(message)) {
            ci.cancel();
        }
    }
}
