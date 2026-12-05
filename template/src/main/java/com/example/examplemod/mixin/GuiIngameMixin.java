package com.example.examplemod.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiIngame;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A mixin: code added into a game class when it loads. This one hides the crosshair while a screen
 * (chat, inventory, pause menu) is open, by answering {@code false} at the start of {@link
 * GuiIngame#showCrosshair()}.
 *
 * <p>Write it with the readable names you compile against: the build translates them to the game's
 * (the refmap) and fails if a name does not exist. It is listed in {@code examplemod.mixins.json},
 * which {@code steinmod.json} names in {@code "mixins"}.
 */
@Mixin(GuiIngame.class)
public abstract class GuiIngameMixin {

    /**
     * The game's own field, reached from the mixin: {@code @Shadow} names a member of GuiIngame.
     */
    @Shadow @Final private Minecraft mc;

    // Handler names start with the mod id: they become methods of GuiIngame, next to other mods'.
    @Inject(method = "showCrosshair", at = @At("HEAD"), cancellable = true)
    private void examplemod$hideWithScreenOpen(CallbackInfoReturnable<Boolean> cir) {
        if (mc.currentScreen != null) {
            cir.setReturnValue(false);
        }
    }
}
