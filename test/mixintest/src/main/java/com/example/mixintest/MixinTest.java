/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Breno Xavier
 *
 * Stein SDK test mod, licensed under the MIT License (see LICENSE).
 */

package com.example.mixintest;

import dev.xavier.stein.loader.api.SteinMod;

/** The entry class of the mixin test mod; the mixins do the work. */
public final class MixinTest implements SteinMod {

    /** How many times the crosshair was asked for (read by the mixins). */
    public static int crosshairChecks;
}
