package com.example.examplemod;

import dev.xavier.stein.loader.api.Hud;
import dev.xavier.stein.loader.api.Keys;
import dev.xavier.stein.loader.api.Option;
import dev.xavier.stein.loader.api.Page;
import dev.xavier.stein.loader.api.SteinMod;
import dev.xavier.stein.loader.api.draw.BlockHighlight;
import dev.xavier.stein.loader.api.event.ChatSend;
import dev.xavier.stein.loader.api.event.ClientTick;
import dev.xavier.stein.loader.api.event.Events;
import dev.xavier.stein.loader.api.event.GameStarted;

import net.minecraft.client.Minecraft;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.util.ChatComponentText;

import org.lwjgl.input.Keyboard;

/**
 * An example Stein Loader mod. It shows the main pieces of the API:
 *
 * <ul>
 *   <li>typed events, registered in the constructor with {@link Events#on};
 *   <li>a key binding, listed in the game's Controls screen ({@link Keys});
 *   <li>a draw description: the outline of the block you look at, in orange ({@link
 *       BlockHighlight});
 *   <li>a client-side command that never reaches the server ({@link ChatSend});
 *   <li>an element on the HUD grid that players can move and resize ({@link FpsElement});
 *   <li>options on the in-game Panel (Right Shift) and a config screen of its own ({@link
 *       ExampleScreen}).
 * </ul>
 *
 * <p>Everything here runs on the game thread. Events carry the game's own types; the older services
 * pass game objects as {@code Object}: cast them to the Minecraft classes you compile against.
 */
public final class ExampleMod implements SteinMod {

    static final String ID = "examplemod";

    /** Orange, opaque: colors are ARGB (0xAARRGGBB). */
    private static final int OUTLINE_COLOR = 0xFFFFAA00;

    /**
     * Paint the outline of the block you look at. Toggled by the key, the Panel option and the
     * config screen.
     */
    static boolean outline = true;

    private final KeyBinding toggleKey =
            new KeyBinding("key.examplemod.outline", Keyboard.KEY_O, "Example Mod");

    public ExampleMod() {
        // Key bindings and HUD elements are registered once the game is up.
        Events.on(
                GameStarted.class,
                e -> {
                    Keys.register(toggleKey);
                    Hud.register(new FpsElement());
                });

        Events.on(
                ClientTick.End.class,
                e -> {
                    while (toggleKey.isPressed()) {
                        outline = !outline;
                    }
                });

        // The game draws the outline; the mod only describes how it looks, once per frame. Draw
        // through the API (BlockHighlight, WorldDraw, Render) rather than with OpenGL or
        // GlStateManager, which the Stein renderer does not support.
        BlockHighlight.register(
                out -> {
                    if (outline) {
                        out.color(OUTLINE_COLOR).width(3);
                    }
                });

        Events.on(
                ChatSend.class,
                e -> {
                    if (e.message().equalsIgnoreCase("/example")) {
                        // Minecraft.debugFPS is private in the game. The SDK compiles against the
                        // game with private fields and methods opened, and the Loader links the
                        // access at runtime — no reflection needed.
                        say(
                                "Example Mod: "
                                        + Minecraft.debugFPS
                                        + " fps, outline "
                                        + (outline ? "on" : "off"));
                        e.cancel(); // nothing is sent: this was a client-side command
                    }
                });
    }

    @Override
    public void onPage(Page page) {
        // Called each time the Panel opens: describe the options, the values are read live.
        page.option(Option.toggle("Block outline", () -> outline, v -> outline = v));
        page.screen("Settings...", ExampleScreen::new);
    }

    @Override
    public Object configScreen(Object parent) {
        // The "Configure" button in the Stein Loader mod list.
        return new ExampleScreen(parent);
    }

    static void say(String text) {
        Minecraft.getMinecraft()
                .ingameGUI
                .getChatGUI()
                .printChatMessage(new ChatComponentText(text));
    }
}
