/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Breno Xavier
 *
 * Stein SDK test mod, licensed under the MIT License (see LICENSE).
 */

package com.example.mixintest.mixin;

import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A target given as text, and {@code @At} targets: a method call and a field read. */
@Mixin(targets = "net.minecraft.client.Minecraft")
public abstract class MinecraftMixin {

    @Inject(
            method = "runTick",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/client/Minecraft;getRenderViewEntity()Lnet/minecraft/entity/Entity;"))
    private void mixintest$beforeViewEntity(CallbackInfo ci) {}

    @Inject(
            method = "runTick",
            at =
                    @At(
                            value = "FIELD",
                            target =
                                    "Lnet/minecraft/client/Minecraft;thePlayer:Lnet/minecraft/client/entity/EntityPlayerSP;",
                            opcode = Opcodes.GETFIELD,
                            ordinal = 0))
    private void mixintest$beforePlayer(CallbackInfo ci) {}
}
