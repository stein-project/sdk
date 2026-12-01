/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Breno Xavier
 *
 * Stein SDK test mod, licensed under the MIT License (see LICENSE).
 */

package com.example.mixintest.mixin;

import com.example.mixintest.MixinTest;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.GuiIngame;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** {@code @Inject} by name, a shadowed field and a shadowed method. */
@Mixin(GuiIngame.class)
public abstract class GuiIngameMixin {

    @Shadow @Final private Minecraft mc;

    @Shadow
    public abstract FontRenderer getFontRenderer();

    @Inject(method = "showCrosshair", at = @At("HEAD"), cancellable = true)
    private void mixintest$showCrosshair(CallbackInfoReturnable<Boolean> cir) {
        MixinTest.crosshairChecks++;
        if (mc.currentScreen != null && getFontRenderer() != null) {
            cir.setReturnValue(false);
        }
    }
}
