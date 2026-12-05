/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Breno Xavier
 *
 * Stein SDK test mod, licensed under the MIT License (see LICENSE).
 */

package com.example.mixintest.mixin;

import net.minecraft.client.gui.GuiIngame;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Accessors (named and inferred) and an invoker. */
@Mixin(GuiIngame.class)
public interface GuiIngameAccessor {

    @Accessor("remainingHighlightTicks")
    int highlightTicks();

    @Accessor
    int getUpdateCounter();

    @Invoker("showCrosshair")
    boolean callShowCrosshair();
}
