/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Breno Xavier
 *
 * Part of the Stein SDK, licensed under the MIT License (see LICENSE).
 */

package dev.xavier.stein.gradle;

import org.gradle.api.Project;
import org.gradle.api.file.Directory;
import org.gradle.api.file.RegularFile;
import org.gradle.api.provider.Provider;
import org.gradle.api.provider.ProviderFactory;
import org.gradle.api.tasks.TaskProvider;
import org.gradle.process.CommandLineArgumentProvider;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Callable;

/**
 * Registers {@code runClient} and {@code debugClient} ({@link SteinRun}): the game the player's
 * Stein installation starts, with this mod, from the IDE or the command line.
 *
 * <p>Options, in {@code stein { }} or as -P properties: {@code runDir} (stein.runDir), {@code
 * modsDir} (stein.mods), {@code runJvmArgs} (stein.jvmArgs), {@code runArgs} (stein.args), {@code
 * bridgeJar} (stein.bridgeJar), {@code loaderJars} (stein.loaderJars, comma-separated), {@code
 * installDir} (stein.installDir; default: the Stein Client's folder, then the .minecraft), and
 * stein.gameProperties (a Stein Bridge build's build/run/game.properties instead of an
 * installation). Debugging: stein.debug=true on runClient, stein.debugPort (5005),
 * stein.debugSuspend.
 */
final class SteinRuns {

    private static final int DEBUG_PORT = 5005;

    private SteinRuns() {}

    static void register(
            Project project,
            SteinExtension stein,
            Provider<RegularFile> sdkJar,
            Provider<RegularFile> javaExe,
            TaskProvider<SteinPack> pack) {
        ProviderFactory providers = project.getProviders();
        conventions(project, stein, providers);
        Provider<String> natives =
                stein.getRunDir().map(d -> new File(d.getAsFile(), "natives").getAbsolutePath());
        File gameProperties =
                providers.gradleProperty("stein.gameProperties").map(project::file).getOrNull();
        Provider<List<String>> runtime =
                project.provider(
                        new CachedRuntime(
                                providers, stein, sdkJar, javaExe, natives, gameProperties));
        boolean debugRun =
                providers.gradleProperty("stein.debug").map(Boolean::parseBoolean).getOrElse(false);
        int port =
                providers
                        .gradleProperty("stein.debugPort")
                        .map(Integer::parseInt)
                        .getOrElse(DEBUG_PORT);
        boolean suspend =
                providers
                        .gradleProperty("stein.debugSuspend")
                        .map(Boolean::parseBoolean)
                        .getOrElse(false);
        List<String> extraJvm = split(providers.gradleProperty("stein.jvmArgs").getOrElse(""));
        List<String> extraArgs = split(providers.gradleProperty("stein.args").getOrElse(""));
        for (String name : List.of("runClient", "debugClient")) {
            boolean debug = name.equals("debugClient") || debugRun;
            project.getTasks()
                    .register(
                            name,
                            SteinRun.class,
                            t -> {
                                t.setDescription(
                                        name.equals("runClient")
                                                ? "Builds the mod and plays the game with it"
                                                        + " (Stein installed on this machine)."
                                                : "Like runClient, waiting for a debugger on"
                                                        + " port "
                                                        + port
                                                        + ".");
                                t.dependsOn(pack);
                                t.getModFile().set(pack.flatMap(SteinPack::getOutputFile));
                                t.getRunDir().set(stein.getRunDir());
                                t.getModsDir().set(stein.getModsDir());
                                t.getMainClass().set(runtime.map(l -> SdkRuntime.value(l, "main")));
                                t.setClasspath(
                                        project.files(
                                                runtime.map(l -> SdkRuntime.values(l, "cp"))));
                                t.getJvmArgumentProviders().add(jvmArgs(runtime, stein, extraJvm));
                                t.getArgumentProviders().add(gameArgs(runtime, stein, extraArgs));
                                if (debug) {
                                    t.getDebugOptions().getEnabled().set(true);
                                    t.getDebugOptions().getServer().set(true);
                                    t.getDebugOptions().getPort().set(port);
                                    t.getDebugOptions()
                                            .getSuspend()
                                            .set(name.equals("debugClient") && suspend);
                                }
                            });
        }
    }

    /** Defaults, and the -P properties when the build script sets nothing. */
    private static void conventions(
            Project project, SteinExtension stein, ProviderFactory providers) {
        stein.getLoaderApi().convention(true);
        stein.getUsername().convention("Dev");
        stein.getRunDir()
                .convention(
                        project.getLayout()
                                .dir(providers.gradleProperty("stein.runDir").map(project::file))
                                .orElse(project.getLayout().getBuildDirectory().dir("run")));
        stein.getInstallDir()
                .convention(
                        project.getLayout()
                                .dir(
                                        providers
                                                .gradleProperty("stein.installDir")
                                                .map(project::file)));
        stein.getModsDir()
                .convention(
                        project.getLayout()
                                .dir(providers.gradleProperty("stein.mods").map(project::file)));
        stein.getBridgeJar()
                .convention(
                        project.getLayout()
                                .file(
                                        providers
                                                .gradleProperty("stein.bridgeJar")
                                                .map(project::file)));
        String loaderJars = providers.gradleProperty("stein.loaderJars").getOrElse("");
        if (!loaderJars.isBlank() && stein.getLoaderJars().isEmpty()) {
            for (String jar : loaderJars.split(",")) {
                stein.getLoaderJars().from(project.file(jar.trim()));
            }
        }
    }

    private static CommandLineArgumentProvider jvmArgs(
            Provider<List<String>> runtime, SteinExtension stein, List<String> extra) {
        return () -> {
            List<String> lines = runtime.get();
            List<String> out =
                    new ArrayList<>(
                            List.of(
                                    "-Xmx2G",
                                    "-Xms256M",
                                    "-XX:+UseZGC",
                                    "--enable-native-access=ALL-UNNAMED",
                                    "-Djava.library.path=" + SdkRuntime.value(lines, "natives")));
            out.addAll(SdkRuntime.values(lines, "jvm"));
            out.addAll(stein.getRunJvmArgs().getOrElse(List.of()));
            out.addAll(extra);
            return out;
        };
    }

    private static CommandLineArgumentProvider gameArgs(
            Provider<List<String>> runtime, SteinExtension stein, List<String> extra) {
        return () -> {
            List<String> lines = runtime.get();
            List<String> out =
                    new ArrayList<>(
                            List.of(
                                    "--username",
                                    stein.getUsername().get(),
                                    "--version",
                                    SdkTool.MC_VERSION,
                                    "--gameDir",
                                    stein.getRunDir().get().getAsFile().getAbsolutePath(),
                                    "--assetsDir",
                                    SdkRuntime.value(lines, "assets"),
                                    "--assetIndex",
                                    SdkRuntime.value(lines, "assetIndex"),
                                    "--uuid",
                                    "00000000000000000000000000000000",
                                    "--accessToken",
                                    "0",
                                    "--userProperties",
                                    "{}",
                                    "--userType",
                                    "legacy"));
            out.addAll(stein.getRunArgs().getOrElse(List.of()));
            out.addAll(extra);
            return out;
        };
    }

    private static List<String> split(String s) {
        return s.isBlank() ? List.of() : Arrays.asList(s.trim().split("\\s+"));
    }

    /**
     * The SDK's runtime lines (SdkRuntime), asked once per build and only when runClient runs, with
     * the parameters already resolved (as in SteinPlugin's CachedClasspath).
     */
    private static final class CachedRuntime implements Callable<List<String>> {
        private final ProviderFactory providers;
        private final SteinExtension stein;
        private final Provider<RegularFile> sdkJar;
        private final Provider<RegularFile> javaExe;
        private final Provider<String> natives;
        private final File gameProperties;
        private List<String> cached;

        CachedRuntime(
                ProviderFactory providers,
                SteinExtension stein,
                Provider<RegularFile> sdkJar,
                Provider<RegularFile> javaExe,
                Provider<String> natives,
                File gameProperties) {
            this.providers = providers;
            this.stein = stein;
            this.sdkJar = sdkJar;
            this.javaExe = javaExe;
            this.natives = natives;
            this.gameProperties = gameProperties;
        }

        @Override
        public synchronized List<String> call() {
            if (cached == null) {
                RegularFile jar = sdkJar.get();
                RegularFile java = javaExe.get();
                Directory home = stein.getSdkHome().get();
                Directory mc = stein.getMinecraftDir().getOrNull();
                Directory install = stein.getInstallDir().getOrNull();
                RegularFile bridge = stein.getBridgeJar().getOrNull();
                List<File> loader = new ArrayList<>(stein.getLoaderJars().getFiles());
                File nativesDir = new File(natives.get());
                cached =
                        providers
                                .of(
                                        SdkRuntime.class,
                                        s -> {
                                            var p = s.getParameters();
                                            p.getSdkJar().set(jar);
                                            p.getJavaExecutable().set(java);
                                            p.getSdkHome().set(home);
                                            p.getMinecraftDir().set(mc);
                                            p.getInstallDir().set(install);
                                            p.getNativesDir().set(nativesDir);
                                            p.getBridgeJar().set(bridge);
                                            p.getLoaderJars().from(loader);
                                            if (gameProperties != null) {
                                                p.getGameProperties().set(gameProperties);
                                            }
                                        })
                                .get();
            }
            return cached;
        }
    }
}
