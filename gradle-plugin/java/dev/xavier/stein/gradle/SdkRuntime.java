/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Breno Xavier
 *
 * Part of the Stein SDK, licensed under the MIT License (see LICENSE).
 */

package dev.xavier.stein.gradle;

import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.ValueSource;
import org.gradle.api.provider.ValueSourceParameters;
import org.gradle.process.ExecOperations;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import javax.inject.Inject;

/**
 * How to start the game with Stein, asked of the SDK ("stein-sdk.jar runtime"): the lines it prints
 * ({@code main}, {@code cp}, {@code natives}, {@code assets}, {@code assetIndex}, {@code jvm}),
 * read when runClient runs. The SDK reads the player's own Stein installation; nothing is copied.
 */
public abstract class SdkRuntime implements ValueSource<ArrayList<String>, SdkRuntime.Params> {

    public interface Params extends ValueSourceParameters {
        RegularFileProperty getSdkJar();

        RegularFileProperty getJavaExecutable();

        DirectoryProperty getSdkHome();

        /** The folder with the Stein installation; empty: the Stein Client's, then .minecraft. */
        DirectoryProperty getInstallDir();

        /** The .minecraft (empty: the usual one). */
        DirectoryProperty getMinecraftDir();

        /** Where the game's natives are unpacked. */
        DirectoryProperty getNativesDir();

        RegularFileProperty getBridgeJar();

        ConfigurableFileCollection getLoaderJars();

        /** A Stein Bridge build's build/run/game.properties, in place of an installation. */
        RegularFileProperty getGameProperties();
    }

    @Inject
    protected abstract ExecOperations getExec();

    @Override
    public ArrayList<String> obtain() {
        Params p = getParameters();
        List<String> args =
                new ArrayList<>(List.of("runtime", "--natives", path(p.getNativesDir())));
        if (p.getInstallDir().isPresent()) {
            args.add("--install");
            args.add(path(p.getInstallDir()));
        } else if (p.getMinecraftDir().isPresent()) {
            args.add("--mc");
            args.add(path(p.getMinecraftDir()));
        }
        if (p.getBridgeJar().isPresent()) {
            args.add("--bridge");
            args.add(p.getBridgeJar().get().getAsFile().getAbsolutePath());
        }
        for (File f : p.getLoaderJars().getFiles()) {
            args.add("--loader");
            args.add(f.getAbsolutePath());
        }
        if (p.getGameProperties().isPresent()) {
            args.add("--game-properties");
            args.add(p.getGameProperties().get().getAsFile().getAbsolutePath());
        }
        String out =
                SdkTool.run(
                        getExec(),
                        p.getJavaExecutable().get().getAsFile(),
                        p.getSdkJar().get().getAsFile(),
                        p.getSdkHome().get().getAsFile(),
                        args,
                        null);
        return new ArrayList<>(out.lines().filter(l -> !l.isBlank()).toList());
    }

    private static String path(DirectoryProperty d) {
        return d.get().getAsFile().getAbsolutePath();
    }

    /** The values of the lines that start with {@code key} and a space, in order. */
    static List<String> values(List<String> lines, String key) {
        List<String> out = new ArrayList<>();
        for (String l : lines) {
            if (l.startsWith(key + " ")) {
                out.add(l.substring(key.length() + 1));
            }
        }
        return out;
    }

    /** The one value of {@code key}; fails with what the SDK printed when it is missing. */
    static String value(List<String> lines, String key) {
        List<String> v = values(lines, key);
        if (v.isEmpty()) {
            throw new IllegalStateException("stein-sdk runtime printed no " + key + ": " + lines);
        }
        return v.get(0);
    }
}
