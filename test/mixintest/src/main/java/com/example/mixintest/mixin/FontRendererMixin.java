/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Breno Xavier
 *
 * Stein SDK test mod, licensed under the MIT License (see LICENSE).
 */

package com.example.mixintest.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;

import net.minecraft.client.gui.FontRenderer;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** One overload chosen by its descriptor, and a MixinExtras injector. */
@Mixin(FontRenderer.class)
public abstract class FontRendererMixin {

    @Inject(method = "drawString(Ljava/lang/String;III)I", at = @At("HEAD"))
    private void mixintest$drawString(
            String text, int x, int y, int color, CallbackInfoReturnable<Integer> cir) {}

    @ModifyReturnValue(method = "getStringWidth", at = @At("RETURN"))
    private int mixintest$width(int width) {
        return width;
    }
}
