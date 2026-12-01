/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Breno Xavier
 *
 * Stein SDK test mod, licensed under the MIT License (see LICENSE).
 */

package com.example.mixinerrors.mixin;

import dev.xavier.stein.loader.api.SteinMod;

import org.spongepowered.asm.mixin.Mixin;

/** A mixin into one of Stein's own classes, which the Loader refuses. */
@Mixin(SteinMod.class)
public interface SteinTarget {}
