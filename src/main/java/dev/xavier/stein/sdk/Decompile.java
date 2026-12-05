/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Breno Xavier
 *
 * Part of the Stein SDK, licensed under the MIT License (see LICENSE).
 */

package dev.xavier.stein.sdk;

import dev.xavier.stein.sdk.Sdk.SdkException;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

/**
 * {@code sources}: the game with readable names, decompiled for reading in the IDE — on the mod
 * author's machine only, in the SDK's working folder, never in a .steinmod or a release.
 *
 * <p>The decompiler is Vineflower (Apache License 2.0), downloaded from Maven Central the first
 * time and checked against the sha256 below; it runs in its own process. The result sits next to
 * the jars mods compile against as {@code <jar>-sources.jar}, where IDEs look for sources.
 */
final class Decompile {

    static final String VINEFLOWER = "1.12.0";
    private static final String VINEFLOWER_URL =
            "https://repo1.maven.org/maven2/org/vineflower/vineflower/"
                    + VINEFLOWER
                    + "/vineflower-"
                    + VINEFLOWER
                    + ".jar";
    private static final String VINEFLOWER_SHA256 =
            "1dfcfe974395734fa467ce620661c7623d05ba83670de0529b1fbd63ff548b9d";

    /** The decompiled game, next to the readable-names jar. */
    static final String SOURCES = "minecraft-named-sources.jar";

    private Decompile() {}

    /**
     * Decompiles {@code named} (with the game's libraries, for the types it uses) into {@code
     * home}/minecraft-named-sources.jar; skipped when that is newer than the jar, unless forced.
     */
    static Path run(Path home, Path named, List<Path> libraries, boolean force)
            throws IOException, InterruptedException, SdkException {
        Path out = home.resolve(SOURCES);
        if (!force
                && Files.isRegularFile(out)
                && Files.getLastModifiedTime(out).compareTo(Files.getLastModifiedTime(named)) > 0) {
            System.out.println("sources already there: " + out);
            return out;
        }
        Path tool = vineflower(home);
        Path tmp = home.resolve(SOURCES + ".part");
        Files.deleteIfExists(tmp);
        List<String> cmd =
                new ArrayList<>(
                        List.of(
                                javaExe(),
                                "-Xmx2G",
                                "-jar",
                                tool.toString(),
                                "-s",
                                "--file",
                                "--use-lvt-names=false",
                                "--variable-renaming=jad",
                                "--rename-parameters",
                                "--indent-string=    "));
        for (Path lib : libraries) {
            cmd.add("-e=" + lib);
        }
        cmd.add(named.toString());
        cmd.add(tmp.toString());
        System.out.println("decompiling the game with Vineflower " + VINEFLOWER + "...");
        Process p = new ProcessBuilder(cmd).inheritIO().start();
        if (p.waitFor() != 0 || !Files.isRegularFile(tmp)) {
            throw new SdkException("the decompiler failed (exit " + p.exitValue() + ")");
        }
        Files.move(tmp, out, StandardCopyOption.REPLACE_EXISTING);
        System.out.println("sources: " + out);
        return out;
    }

    /** Puts the sources next to a compile jar as &lt;jar&gt;-sources.jar, when they are newer. */
    static void attach(Path home, Path jar) throws IOException {
        Path sources = home.resolve(SOURCES);
        if (!Files.isRegularFile(sources) || !Files.isRegularFile(jar)) {
            return;
        }
        String name = jar.getFileName().toString();
        Path to = jar.resolveSibling(name.substring(0, name.length() - 4) + "-sources.jar");
        if (to.equals(sources)) {
            return;
        }
        if (!Files.isRegularFile(to)
                || Files.getLastModifiedTime(to).compareTo(Files.getLastModifiedTime(sources))
                        < 0) {
            Files.copy(sources, to, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static Path vineflower(Path home)
            throws IOException, InterruptedException, SdkException {
        Path jar = home.resolve("tools/vineflower-" + VINEFLOWER + ".jar");
        if (Files.isRegularFile(jar) && VINEFLOWER_SHA256.equals(sha256(Files.readAllBytes(jar)))) {
            return jar;
        }
        HttpResponse<byte[]> r =
                HttpClient.newBuilder()
                        .followRedirects(HttpClient.Redirect.NORMAL)
                        .build()
                        .send(
                                HttpRequest.newBuilder(URI.create(VINEFLOWER_URL)).build(),
                                HttpResponse.BodyHandlers.ofByteArray());
        if (r.statusCode() != 200 || !VINEFLOWER_SHA256.equals(sha256(r.body()))) {
            throw new SdkException(
                    "could not download the decompiler (HTTP "
                            + r.statusCode()
                            + ", or a checksum mismatch): "
                            + VINEFLOWER_URL);
        }
        Files.createDirectories(jar.getParent());
        Files.write(jar, r.body());
        return jar;
    }

    private static String sha256(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The java running the SDK (a JDK 25), for the decompiler's process. */
    private static String javaExe() {
        return ProcessHandle.current()
                .info()
                .command()
                .orElse(Paths.get(System.getProperty("java.home"), "bin", "java").toString());
    }
}
