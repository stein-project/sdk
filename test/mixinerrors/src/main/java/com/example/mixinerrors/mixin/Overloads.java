/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Breno Xavier
 *
 * Stein SDK test mod, licensed under the MIT License (see LICENSE).
 */

package com.example.mixinerrors.mixin;

import net.minecraft.client.gui.FontRenderer;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A method with overloads, named without its descriptor. */
@Mixin(FontRenderer.class)
public abstract class Overloads {

    @Inject(method = "drawString", at = @At("HEAD"))
    private void mixinerrors$overloads(CallbackInfo ci) {}
}
