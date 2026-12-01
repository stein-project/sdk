/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Breno Xavier
 *
 * Stein SDK test mod, licensed under the MIT License (see LICENSE).
 */

package com.example.mixinerrors.mixin;

import net.minecraft.client.gui.GuiIngame;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** A typo in a method, a field GuiIngame does not have, a call to a missing method. */
@Mixin(GuiIngame.class)
public abstract class Mistakes {

    @Shadow private int notAField;

    @Inject(method = "showCrosshairs", at = @At("HEAD"))
    private void mixinerrors$typo(CallbackInfoReturnable<Boolean> cir) {}

    @Inject(
            method = "renderGameOverlay",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/client/Minecraft;getRenderViewEntityy()Lnet/minecraft/entity/Entity;"))
    private void mixinerrors$missingCall(float partialTicks, CallbackInfo ci) {}
}
