/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Breno Xavier
 *
 * Part of the Stein SDK, licensed under the MIT License (see LICENSE).
 */

package dev.xavier.stein.sdk;

import dev.xavier.stein.sdk.Sdk.SdkException;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * What it takes to start the game with Stein on this machine, for {@code runClient}: the classpath,
 * the natives, the assets — read from the player's own Stein installation (the version folder that
 * the Stein Client or the installer wrote, with the game jar they patched on this machine).
 *
 * <p>Nothing is copied out of the installation and nothing in it changes: the game runs from those
 * files with its own game folder. The Bridge and the Loader can be swapped for other builds (the
 * ones the mod is tested against), and a Stein Bridge build can stand in for the installation (its
 * build/run/game.properties).
 *
 * <p>Printed as lines for the Gradle plugin: {@code main <class>}, {@code cp <jar>} (in order),
 * {@code natives <dir>}, {@code assets <dir>}, {@code assetIndex <id>}, {@code jvm <arg>}, {@code
 * from <file>}.
 */
final class GameRuntime {

    /** The version the Stein installer and the Stein Client write (Install.VERSION_ID). */
    static final String VERSION_ID = "1.8.9-SteinLoader";

    static final String MAIN = "dev.xavier.stein.bridge.launch.Main";

    private static final String BRIDGE_LIB = "dev.xavier.stein:steinbridge:";
    private static final String LOADER_LIB = "dev.xavier.stein:steinloader:";

    private final List<String> out = new ArrayList<>();

    private GameRuntime() {}

    /**
     * The lines that describe the game to run.
     *
     * @param install the folder with the Stein installation, or null to look for it: the Stein
     *     Client's folder, then {@code mc}
     * @param mc the .minecraft (null: the usual one)
     * @param natives where to unpack the natives (the game's own, besides LWJGL's)
     * @param bridge another Stein Bridge jar, or null
     * @param loader other Stein Loader jars (core and API), or empty
     * @param gameProperties a Stein Bridge build's game.properties instead of an installation, or
     *     null
     */
    static List<String> describe(
            Path install,
            Path mc,
            Path natives,
            Path bridge,
            List<Path> loader,
            Path gameProperties)
            throws IOException, SdkException {
        GameRuntime r = new GameRuntime();
        r.out.add("main " + MAIN);
        if (gameProperties != null) {
            r.fromBridgeBuild(gameProperties, bridge, loader);
        } else {
            r.fromInstallation(
                    installation(install, mc),
                    natives.toAbsolutePath().normalize(),
                    bridge,
                    loader);
        }
        if (os().equals("osx")) {
            r.out.add("jvm -XstartOnFirstThread"); // GLFW needs the main thread on macOS
        }
        return r.out;
    }

    /**
     * The folder whose versions/ has the Stein version: the given one, the Client's, .minecraft.
     */
    private static Path installation(Path install, Path mc) throws SdkException {
        List<Path> candidates = new ArrayList<>();
        if (install != null) {
            candidates.add(install);
        } else {
            String user = System.getProperty("user.home");
            String appdata = System.getenv("APPDATA");
            Path base =
                    appdata != null && os().equals("windows")
                            ? Paths.get(appdata)
                            : Paths.get(user);
            candidates.add(base.resolve(".steinclient"));
            candidates.add(mc != null ? mc : Sdk.defaultMinecraft());
        }
        for (Path c : candidates) {
            if (Files.isRegularFile(versionFile(c, "json"))) {
                return c;
            }
        }
        throw new SdkException(
                "no Stein installation in "
                        + candidates
                        + ": install Stein with the Stein Client or the installer, or point"
                        + " installDir at the folder that has versions/"
                        + VERSION_ID);
    }

    private static Path versionFile(Path mc, String extension) {
        return mc.resolve("versions").resolve(VERSION_ID).resolve(VERSION_ID + "." + extension);
    }

    private void fromBridgeBuild(Path file, Path bridge, List<Path> loader)
            throws IOException, SdkException {
        Properties p = new Properties();
        try (Reader r = Files.newBufferedReader(file)) {
            p.load(r);
        }
        if (loader.isEmpty()) {
            throw new SdkException("a Stein Bridge build runs with a Loader jar: set loaderJars");
        }
        for (String part : p.getProperty("classpath", "").split(File.pathSeparator)) {
            if (part.isBlank()) {
                continue;
            }
            boolean isBridge = Paths.get(part).getFileName().toString().startsWith("steinbridge");
            addJar(isBridge && bridge != null ? bridge : Paths.get(part));
        }
        loader.forEach(this::addJar);
        out.add("natives " + p.getProperty("natives"));
        out.add("assets " + p.getProperty("assets"));
        out.add("assetIndex 1.8");
        out.add("from " + file);
    }

    private void addJar(Path jar) {
        out.add("cp " + jar.toAbsolutePath());
    }

    private void fromInstallation(Path mc, Path natives, Path bridge, List<Path> loader)
            throws IOException, SdkException {
        Path json = versionFile(mc, "json");
        Map<String, Object> version;
        try {
            version = Json.object(Json.parse(Files.readString(json)), json.toString());
        } catch (IllegalArgumentException e) {
            throw new SdkException(json + ": " + e.getMessage());
        }
        Files.createDirectories(natives);
        List<String> missing = new ArrayList<>();
        Object libs = version.get("libraries");
        for (Object o : libs instanceof List<?> l ? l : List.of()) {
            Map<String, Object> lib = Json.object(o, "a library");
            if (!allowed(lib.get("rules"))) {
                continue;
            }
            String name = String.valueOf(lib.get("name"));
            if (name.startsWith(BRIDGE_LIB) && bridge != null) {
                addJar(bridge);
                continue;
            }
            if (name.startsWith(LOADER_LIB) && !loader.isEmpty()) {
                loader.forEach(this::addJar);
                continue;
            }
            Object nativesMap = lib.get("natives");
            if (nativesMap instanceof Map<?, ?> nm && nm.get(os()) instanceof String cls) {
                Path jar = mc.resolve("libraries").resolve(path(lib, cls.replace("${arch}", "64")));
                if (Files.isRegularFile(jar)) {
                    unpack(jar, natives);
                } else {
                    missing.add(jar.toString());
                }
                continue;
            }
            Path jar = mc.resolve("libraries").resolve(path(lib, null));
            if (Files.isRegularFile(jar)) {
                addJar(jar);
            } else {
                missing.add(jar.toString());
            }
        }
        Path game = versionFile(mc, "jar");
        if (!Files.isRegularFile(game)) {
            missing.add(game.toString());
        }
        if (!missing.isEmpty()) {
            throw new SdkException(
                    "the Stein installation in "
                            + mc
                            + " is missing files (open the game once from the Stein Client or"
                            + " the launcher, or install again): "
                            + missing);
        }
        addJar(game);
        out.add("natives " + natives.toAbsolutePath());
        out.add("assets " + mc.resolve("assets").toAbsolutePath());
        out.add("assetIndex " + (version.get("assets") instanceof String a ? a : "1.8"));
        out.add("from " + json);
    }

    /** The library's path under libraries/: from its "downloads" when given, else its name. */
    private static String path(Map<String, Object> lib, String classifier) {
        Object downloads = lib.get("downloads");
        if (downloads instanceof Map<?, ?> d) {
            Object entry =
                    classifier == null
                            ? d.get("artifact")
                            : d.get("classifiers") instanceof Map<?, ?> c
                                    ? c.get(classifier)
                                    : null;
            if (entry instanceof Map<?, ?> e && e.get("path") instanceof String p) {
                return p;
            }
        }
        String[] p = String.valueOf(lib.get("name")).split(":");
        String file = p[1] + "-" + p[2] + (p.length > 3 ? "-" + p[3] : "");
        if (classifier != null) {
            file += "-" + classifier;
        }
        return p[0].replace('.', '/') + "/" + p[1] + "/" + p[2] + "/" + file + ".jar";
    }

    /**
     * The launcher's rules: allowed with no rules; otherwise the last rule that matches decides.
     */
    private static boolean allowed(Object rules) {
        if (!(rules instanceof List<?> list) || list.isEmpty()) {
            return true;
        }
        boolean allow = false;
        for (Object o : list) {
            if (!(o instanceof Map<?, ?> rule)) {
                continue;
            }
            boolean matches =
                    !(rule.get("os") instanceof Map<?, ?> os) || os().equals(os.get("name"));
            if (matches) {
                allow = "allow".equals(rule.get("action"));
            }
        }
        return allow;
    }

    /** This system as the launcher names it: windows, osx or linux. */
    static String os() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        return os.contains("win") ? "windows" : os.contains("mac") ? "osx" : "linux";
    }

    /** Unpacks a natives jar (its libraries, not its META-INF). */
    private static void unpack(Path jar, Path dir) throws IOException {
        try (ZipFile z = new ZipFile(jar.toFile())) {
            for (ZipEntry e : z.stream().toList()) {
                if (e.isDirectory() || e.getName().startsWith("META-INF/")) {
                    continue;
                }
                Path to = dir.resolve(e.getName()).normalize();
                if (!to.startsWith(dir)) {
                    continue; // an entry that would land outside the folder
                }
                Files.createDirectories(to.getParent());
                try (InputStream in = z.getInputStream(e)) {
                    Files.copy(in, to, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
    }
}
