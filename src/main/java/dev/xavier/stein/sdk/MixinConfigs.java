/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Breno Xavier
 *
 * Part of the Stein SDK, licensed under the MIT License (see LICENSE).
 */

package dev.xavier.stein.sdk;

import dev.xavier.stein.sdk.Sdk.SdkException;

import org.objectweb.asm.commons.Remapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * The mixins of a mod at build time: the configs that steinmod.json lists in {@code "mixins"}, the
 * mixin classes they name, and what goes into the .steinmod for them — each config with {@code
 * "refmap"} set, and the refmap ({@code <id>.refmap.json}) that {@link MixinRefs} fills.
 *
 * <p>Checked here, with a message for the mod author: a config that is missing or outside the mod's
 * own package, a class it lists that is not a mixin (or does not exist), a mixin no config lists,
 * and every game name the mixins use.
 */
final class MixinConfigs {

    /** The Java version of mod classes: Mixin needs the same compatibility level. */
    static final String COMPATIBILITY = "JAVA_25";

    private final Map<String, MixinClass> mixins = new LinkedHashMap<>();
    private final Map<String, byte[]> files = new LinkedHashMap<>();
    private MixinRefs refs;

    private MixinConfigs() {}

    /**
     * Reads the mixin configs of the resources folder and the mixin classes among the compiled ones
     * (entry name -&gt; bytes, readable names). With no {@code "mixins"} in steinmod.json and no
     * mixin class, nothing to do: an empty instance.
     */
    static MixinConfigs read(Path res, Map<String, byte[]> classes)
            throws IOException, SdkException {
        MixinConfigs out = new MixinConfigs();
        for (Map.Entry<String, byte[]> e : classes.entrySet()) {
            MixinClass mc = MixinClass.read(e.getValue());
            if (mc != null) {
                out.mixins.put(mc.name, mc);
            }
        }
        Map<String, Object> manifest;
        try {
            manifest =
                    Json.object(
                            Json.parse(Files.readString(res.resolve("steinmod.json"))),
                            "steinmod.json");
        } catch (IllegalArgumentException e) {
            throw new SdkException("steinmod.json: " + e.getMessage());
        }
        List<String> configs;
        try {
            configs = Json.strings(manifest, "mixins");
        } catch (IllegalArgumentException e) {
            throw new SdkException("steinmod.json: " + e.getMessage());
        }
        if (configs.isEmpty() && out.mixins.isEmpty()) {
            return out;
        }
        String id = String.valueOf(manifest.get("id"));
        String entry = String.valueOf(manifest.get("entry"));
        String modPackage = entry.contains(".") ? entry.substring(0, entry.lastIndexOf('.')) : "";
        out.configs(res, configs, id, modPackage, classes.keySet());
        return out;
    }

    /** Whether the mod has mixins at all. */
    boolean any() {
        return !mixins.isEmpty();
    }

    /** The refmap's file name for a mod id. */
    static String refmapName(String id) {
        return id + ".refmap.json";
    }

    private void configs(
            Path res, List<String> names, String id, String modPackage, Set<String> classFiles)
            throws IOException, SdkException {
        List<String> errors = new ArrayList<>();
        Set<String> listed = new TreeSet<>();
        List<String> packages = new ArrayList<>();
        for (String name : names) {
            Path file = res.resolve(name);
            if (name.contains("/") || name.contains("\\") || !name.endsWith(".json")) {
                errors.add(
                        "steinmod.json: mixin config \""
                                + name
                                + "\" must be a .json file at the root of src/main/resources");
                continue;
            }
            if (!Files.isRegularFile(file)) {
                errors.add(
                        "steinmod.json lists the mixin config " + name + ", which does not exist");
                continue;
            }
            Map<String, Object> config;
            try {
                config =
                        Json.object(
                                Json.parse(Files.readString(file, StandardCharsets.UTF_8)), name);
            } catch (IllegalArgumentException e) {
                errors.add(name + ": " + e.getMessage());
                continue;
            }
            String pkg = config.get("package") instanceof String s ? s : "";
            if (pkg.isEmpty()) {
                errors.add(name + ": \"package\" is missing");
                continue;
            }
            if (modPackage.isEmpty() || !pkg.startsWith(modPackage + ".")) {
                errors.add(
                        name
                                + ": \"package\" must be a package of its own inside the mod's ("
                                + modPackage
                                + ".mixin, for example): Mixin refuses to load any other class"
                                + " from it");
                continue;
            }
            packages.add(pkg);
            for (String list : List.of("mixins", "client", "server")) {
                List<String> classes;
                try {
                    classes = Json.strings(config, list);
                } catch (IllegalArgumentException e) {
                    errors.add(name + ": " + e.getMessage());
                    continue;
                }
                for (String c : classes) {
                    String internal = (pkg + "." + c).replace('.', '/');
                    if (!classFiles.contains(internal + ".class")) {
                        errors.add(name + ": " + pkg + "." + c + " does not exist");
                    } else if (!mixins.containsKey(internal)) {
                        errors.add(name + ": " + pkg + "." + c + " has no @Mixin annotation");
                    } else {
                        listed.add(internal);
                    }
                }
            }
            String refmap = refmapName(id);
            Object before = config.get("refmap");
            if (before != null && !refmap.equals(before)) {
                System.err.println(
                        "warning: "
                                + name
                                + ": \"refmap\" is set by the build ("
                                + refmap
                                + "), not "
                                + before);
            }
            config.put("refmap", refmap);
            config.putIfAbsent("compatibilityLevel", COMPATIBILITY);
            files.put(name, Json.write(config).getBytes(StandardCharsets.UTF_8));
        }
        checkPackages(packages, listed, classFiles, errors);
        if (!errors.isEmpty()) {
            errors.forEach(e -> System.err.println("  " + e));
            throw new SdkException(errors.size() + " problem(s) with the mixin configs");
        }
    }

    /** Mixins must be listed, and the mixin packages must hold mixins only. */
    private void checkPackages(
            List<String> packages,
            Set<String> listed,
            Set<String> classFiles,
            List<String> errors) {
        for (String m : mixins.keySet()) {
            if (!listed.contains(m)) {
                errors.add(
                        m.replace('/', '.')
                                + " has @Mixin but no mixin config listed in steinmod.json names"
                                + " it");
            }
        }
        for (String file : classFiles) {
            String cls = file.substring(0, file.length() - ".class".length());
            String dotted = cls.replace('/', '.');
            boolean inside = packages.stream().anyMatch(p -> dotted.startsWith(p + "."));
            // Classes the compiler makes for a mixin (lambdas' holders, inner classes) stay.
            if (inside && !mixins.containsKey(cls) && !cls.contains("$")) {
                errors.add(
                        dotted
                                + " is in a mixin package but is not a mixin: move it out (Mixin"
                                + " refuses to load other classes from that package)");
            }
        }
    }

    /**
     * Checks every game name of the mixins and builds the refmap. {@code toObf} is the mod's
     * remapper (readable -&gt; obfuscated); returns it with the mixins' renames in front.
     */
    Remapper resolve(
            Path namedGame, Mappings map, Mappings.Hierarchy named, Remapper toObf, String id)
            throws IOException, SdkException {
        refs = new MixinRefs(GameIndex.of(namedGame), map, named, toObf);
        for (MixinClass mc : mixins.values()) {
            refs.add(mc);
        }
        refs.warnings.forEach(w -> System.err.println("warning: " + w));
        if (!refs.errors.isEmpty()) {
            refs.errors.forEach(e -> System.err.println("  " + e));
            throw new SdkException(
                    refs.errors.size() + " problem(s) in the mixins (names as the mod wrote them)");
        }
        files.put(refmapName(id), refs.refmapJson().getBytes(StandardCharsets.UTF_8));
        return refs.remapper(toObf);
    }

    /** What goes into the .steinmod in place of (or next to) the resources: configs, refmap. */
    Map<String, byte[]> files() {
        return files;
    }
}
