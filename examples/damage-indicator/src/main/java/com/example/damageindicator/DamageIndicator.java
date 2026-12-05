/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Breno Xavier
 *
 * Stein SDK example mod, licensed under the MIT License (see LICENSE).
 */

package com.example.damageindicator;

import dev.xavier.stein.loader.api.Chat;
import dev.xavier.stein.loader.api.Entities;
import dev.xavier.stein.loader.api.Hud;
import dev.xavier.stein.loader.api.Keys;
import dev.xavier.stein.loader.api.ModConfig;
import dev.xavier.stein.loader.api.ModContext;
import dev.xavier.stein.loader.api.Option;
import dev.xavier.stein.loader.api.Page;
import dev.xavier.stein.loader.api.Screens;
import dev.xavier.stein.loader.api.SteinMod;
import dev.xavier.stein.loader.api.WorldRender;
import dev.xavier.stein.loader.api.draw.WorldDraw;
import dev.xavier.stein.loader.api.event.ClientTick;
import dev.xavier.stein.loader.api.event.Events;
import dev.xavier.stein.loader.api.event.GameStarted;
import dev.xavier.stein.loader.api.event.HealthChanged;
import dev.xavier.stein.loader.api.helpers.Colors;

import net.minecraft.entity.EntityLivingBase;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Example mod for the Stein Loader API (experimental).
 *
 * <ul>
 *   <li><b>Damage numbers</b> over any entity that loses health ({@link HealthChanged}), drawn in
 *       the world ({@link WorldDraw}) like a nametag, rising and fading.
 *   <li><b>Last hit you took</b>, as a HUD element the player moves and scales ({@link
 *       LastHitElement}).
 *   <li>A <b>key</b> that turns the numbers on and off ({@link ClientTick}, {@code Keys}, {@code
 *       Chat.actionBar}).
 *   <li>A <b>Panel page</b> with a toggle, a colour, a slider and a key picker; settings saved by
 *       the Loader ({@code ModConfig}).
 * </ul>
 *
 * <p>The constructor registers everything: typed events with {@link Events#on}, the drawing with
 * {@link WorldDraw#register}. Nothing runs before the game fires them, and all of it runs on the
 * game thread.
 */
public final class DamageIndicator implements SteinMod {

    static final String ID = "damageindicator";

    /** Settings, saved in config/damageindicator.json. */
    static final class Config {
        boolean numbers = true;
        String color = "c"; // a game colour code (Option.color)
        double seconds = 1.5; // how long a number stays (Option.slider)
        int toggleKey = Keys.KEY_N; // Option.key
    }

    private final ModContext ctx = ModContext.of(this);
    private final ModConfig<Config> settings =
            ctx.config(Config.class); // config/damageindicator.json
    static Config config = new Config();

    /** A number floating over an entity. */
    private record Hit(double x, double y, double z, String text, long at) {}

    private final List<Hit> hits = new ArrayList<>();
    static float lastDamage;
    static long lastDamageAt;
    private boolean keyWasDown;

    public DamageIndicator() {
        Events.on(
                GameStarted.class,
                e -> {
                    config = settings.get();
                    Hud.register(new LastHitElement());
                });
        Events.on(HealthChanged.class, this::addHit);
        // After the translucent layer: the world is drawn, the hand and the HUD are not yet.
        WorldDraw.register(WorldDraw.Layer.AFTER_TRANSLUCENT, this::drawHits);
        Events.on(ClientTick.End.class, e -> checkToggleKey());
    }

    // --- damage ---

    private void addHit(HealthChanged e) {
        float damage = (e.oldHealth() + e.oldAbsorption()) - (e.newHealth() + e.newAbsorption());
        if (damage <= 0) {
            return; // healing
        }
        EntityLivingBase entity = e.entity();
        if (entity == Entities.self()) {
            lastDamage = damage;
            lastDamageAt = System.currentTimeMillis();
            return; // your own hits go to the HUD, not over your head
        }
        if (!config.numbers) {
            return;
        }
        String text =
                damage == Math.rint(damage)
                        ? String.valueOf((int) damage)
                        : String.format("%.1f", damage);
        hits.add(
                new Hit(
                        entity.posX,
                        entity.posY + entity.height + 0.5,
                        entity.posZ,
                        "-" + text + " ❤",
                        System.currentTimeMillis()));
    }

    private void drawHits(float partialTicks) {
        if (hits.isEmpty()) {
            return;
        }
        long now = System.currentTimeMillis();
        long life = (long) (config.seconds * 1000);
        int rgb = Colors.rgb(config.color) | 0xFF000000;

        // Through walls: the numbers must never hide behind blocks.
        WorldRender.throughWalls(
                () -> {
                    for (Iterator<Hit> it = hits.iterator(); it.hasNext(); ) {
                        Hit h = it.next();
                        float age = (now - h.at()) / (float) life;
                        if (age >= 1) {
                            it.remove();
                            continue;
                        }
                        // Rises half a block over its life; the label always faces the camera.
                        float fade = Math.max(1 - age * age, 0.02F);
                        WorldRender.label(
                                h.text(),
                                h.x(),
                                h.y() + age * 0.5,
                                h.z(),
                                1.2F,
                                Colors.alpha(rgb, fade),
                                false);
                    }
                });
    }

    // --- the toggle key ---

    private void checkToggleKey() {
        // Only in the world (no screen open), once per press.
        boolean down = config.toggleKey != 0 && !Screens.isOpen() && Keys.isDown(config.toggleKey);
        if (down && !keyWasDown) {
            config.numbers = !config.numbers;
            settings.save();
            Chat.actionBar("Damage numbers " + (config.numbers ? "on" : "off"));
        }
        keyWasDown = down;
    }

    // --- Panel ---

    @Override
    public void onPage(Page page) {
        page.title("Damage Indicator")
                .section("Numbers")
                .option(
                        Option.toggle(
                                "Damage numbers",
                                () -> config.numbers,
                                v -> {
                                    config.numbers = v;
                                    settings.save();
                                }))
                .option(
                        Option.color(
                                "Colour",
                                () -> config.color,
                                c -> {
                                    config.color = c;
                                    settings.save();
                                }))
                .option(
                        Option.slider(
                                "Duration",
                                0.5,
                                5,
                                0.25,
                                () -> config.seconds,
                                v -> {
                                    config.seconds = v;
                                    settings.save();
                                },
                                v -> String.format("%.2f s", v)))
                .option(
                        Option.key(
                                "Toggle key",
                                () -> config.toggleKey,
                                k -> {
                                    config.toggleKey = k;
                                    settings.save();
                                }))
                .restore(
                        () -> {
                            config = settings.reset();
                            settings.save();
                        });
    }
}
