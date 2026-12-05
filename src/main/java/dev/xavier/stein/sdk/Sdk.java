/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Breno Xavier
 *
 * Part of the Stein SDK, licensed under the MIT License (see LICENSE).
 */

package dev.xavier.stein.sdk;

import org.objectweb.asm.commons.Remapper;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;

/**
 * Stein SDK: what mod authors need to compile a .steinmod, with nothing from the machine here.
 *
 * <pre>
 *   java -jar stein-sdk.jar setup     [--mc folder]  prepares the game for compiling (once)
 *   java -jar stein-sdk.jar build     [project]      compiles the mod -&gt; build/&lt;Name&gt;.steinmod
 *   java -jar stein-sdk.jar install   [project]      builds and copies it to the game's mods folder
 *   java -jar stein-sdk.jar classpath [project]      the jars for the IDE (with the project's "access")
 *   java -jar stein-sdk.jar pack      &lt;classes&gt; &lt;resources&gt; &lt;out.steinmod&gt;
 *                                                    translates, checks and packs compiled classes
 *   java -jar stein-sdk.jar runtime   --natives &lt;dir&gt; [--install folder | --mc folder] [--bridge jar]
 *                                     [--loader jar]... [--game-properties file]
 *                                                    how to start the installed game (runClient)
 *   java -jar stein-sdk.jar sources   [--force]      the game decompiled, for reading in the IDE
 * </pre>
 *
 * <p>{@code build} and {@code classpath} take {@code --core-only}: the Loader core without the
 * Loader API, for a mod made of mixins only.
 *
 * <p>The build is the compile followed by the pack. Separately, they serve the Gradle plugin
 * (gradle-plugin): Gradle compiles with the classpath that {@code classpath} prints, and {@code
 * pack} does the rest — the same code as the build.
 *
 * <p>The setup uses the developer's own Minecraft 1.8.9 (or downloads it from Mojang's server, as
 * the launcher does) and the MCP mappings (from Forge's maven), and assembles ON THEIR MACHINE the
 * game with readable names and open members ({@link OpenJar}). Nothing from Mojang or MCP goes
 * inside this jar. The build compiles, translates the names back to the game's ({@link Mappings})
 * and checks that every reference to the game exists — the error shows up here, not in the game.
 *
 * <p>Messages in English: they are for mod authors, from anywhere.
 */
public final class Sdk {

    /**
     * SDK version (the release tooling reads it from here). The API bundled inside is versioned
     * separately.
     */
    public static final String VERSION = "0.3.0";

    static final String MC_VERSION = "1.8.9";
    private static final String MANIFEST =
            "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json";
    private static final String MCP_SRG =
            "https://maven.minecraftforge.net/de/oceanlabs/mcp/mcp/1.8.9/mcp-1.8.9-srg.zip";
    private static final String MCP_STABLE =
            "https://maven.minecraftforge.net/de/oceanlabs/mcp/mcp_stable/22-1.8.9/"
                    + "mcp_stable-22-1.8.9.zip";

    /** Java version of the mods: the game's. */
    private static final int RELEASE = 25;

    private final Path home;
    private final Path mc;

    /** Compile against the Loader core only, without the Loader API (--core-only). */
    private final boolean coreOnly;

    private Sdk(Path home, Path mc, boolean coreOnly) {
        this.home = home;
        this.mc = mc;
        this.coreOnly = coreOnly;
    }

    public static void main(String[] args) {
        if (Runtime.version().feature() < RELEASE) {
            fail(
                    "Java "
                            + RELEASE
                            + " or newer is required (this is "
                            + Runtime.version().feature()
                            + ")");
        }
        String cmd = args.length == 0 ? "help" : args[0];
        Options o = new Options();
        List<Path> paths = new ArrayList<>();
        for (int i = 1; i < args.length; i++) {
            String a = args[i];
            String next = i + 1 < args.length ? args[i + 1] : null;
            switch (a) {
                case "--core-only" -> o.coreOnly = true;
                case "--force" -> o.force = true;
                case "--mc",
                        "--install",
                        "--natives",
                        "--bridge",
                        "--loader",
                        "--game-properties" -> {
                    if (next == null) {
                        fail(a + " needs a value");
                    }
                    o.set(a, Paths.get(next).toAbsolutePath());
                    i++;
                }
                default -> paths.add(Paths.get(a).toAbsolutePath());
            }
        }
        Path project =
                paths.isEmpty() ? Paths.get("").toAbsolutePath() : paths.get(paths.size() - 1);
        Path home = resolveHome();
        Sdk sdk = new Sdk(home, o.mc != null ? o.mc : defaultMinecraft(), o.coreOnly);
        try {
            switch (cmd) {
                case "setup" -> sdk.setup();
                case "build" -> sdk.build(project);
                case "install" -> sdk.install(sdk.build(project));
                case "classpath" ->
                        sdk.classpath(paths.isEmpty() ? null : project)
                                .forEach(System.out::println);
                case "pack" -> {
                    if (paths.size() != 3) {
                        throw new SdkException(
                                "usage: pack <classesDir> <resourcesDir> <out.steinmod>");
                    }
                    int n = sdk.pack(paths.get(0), paths.get(1), paths.get(2));
                    System.out.println("packed " + paths.get(2) + " (" + n + " classes)");
                }
                case "runtime" -> {
                    if (o.natives == null) {
                        throw new SdkException("usage: runtime --natives <dir> [--mc dir]");
                    }
                    GameRuntime.describe(
                                    o.install,
                                    o.mc,
                                    o.natives,
                                    o.bridge,
                                    o.loader,
                                    o.gameProperties)
                            .forEach(System.out::println);
                }
                case "sources" -> sdk.sources(o.force);
                default -> usage();
            }
        } catch (SdkException e) {
            fail(e.getMessage());
        } catch (IOException | InterruptedException e) {
            fail(e.toString());
        }
    }

    /** The command line's options. */
    private static final class Options {
        boolean coreOnly;
        boolean force;
        Path mc;
        Path install;
        Path natives;
        Path bridge;
        Path gameProperties;
        final List<Path> loader = new ArrayList<>();

        void set(String option, Path value) {
            switch (option) {
                case "--mc" -> mc = value;
                case "--install" -> install = value;
                case "--natives" -> natives = value;
                case "--bridge" -> bridge = value;
                case "--game-properties" -> gameProperties = value;
                default -> loader.add(value); // --loader, once per jar
            }
        }
    }

    /** The SDK's working folder for this Minecraft version (STEIN_SDK_HOME or ~/.stein-sdk). */
    private static Path resolveHome() {
        String env = System.getenv("STEIN_SDK_HOME");
        return (env != null
                        ? Paths.get(env)
                        : Paths.get(System.getProperty("user.home"), ".stein-sdk"))
                .resolve(MC_VERSION);
    }

    private static void usage() {
        System.out.println(
                "Stein SDK "
                        + VERSION
                        + " (experimental API) — build Stein Loader mods for Minecraft "
                        + MC_VERSION);
        System.out.println("  setup [--mc dir]     prepare the game for compiling (once)");
        System.out.println("  build [project]      compile the mod -> build/<Name>.steinmod");
        System.out.println("  install [project]    build, then copy into the game's mods folder");
        System.out.println(
                "  classpath [project]  the jars to compile against (with the project's"
                        + " \"access\")");
        System.out.println("  pack <classes> <resources> <out.steinmod>");
        System.out.println(
                "                       translate, check and pack classes compiled"
                        + " elsewhere (Gradle)");
        System.out.println(
                "  runtime --natives <dir> [--install dir | --mc dir] [--bridge jar] [--loader jar]..."
                        + " [--game-properties file]");
        System.out.println(
                "                       how to start the installed game with Stein (runClient)");
        System.out.println(
                "  sources [--force]    decompile the game for reading in the IDE (local only)");
        System.out.println(
                "  --core-only          (build, classpath) the Loader core without the Loader API");
    }

    private static void fail(String message) {
        System.err.println("error: " + message);
        System.exit(1);
    }

    /** Error for whoever uses the SDK: the message is enough, no stack trace. */
    static final class SdkException extends Exception {
        SdkException(String message) {
            super(message);
        }
    }

    static Path defaultMinecraft() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        String user = System.getProperty("user.home");
        if (os.contains("win")) {
            String appdata = System.getenv("APPDATA");
            return Paths.get(appdata != null ? appdata : user, ".minecraft");
        }
        if (os.contains("mac")) {
            return Paths.get(user, "Library", "Application Support", "minecraft");
        }
        return Paths.get(user, ".minecraft");
    }

    // ---- setup ----

    private Path named() {
        return home.resolve("minecraft-named.jar");
    }

    private Path namedOpen() {
        return home.resolve("minecraft-named-open.jar");
    }

    private void setup() throws IOException, InterruptedException, SdkException {
        Files.createDirectories(home);
        String versionJson = versionJson();
        Path client = clientJar(versionJson);
        List<Path> libs = libraries(versionJson);
        Path srg = home.resolve("mcp/joined.srg");
        Path fieldsCsv = home.resolve("mcp/fields.csv");
        Path methodsCsv = home.resolve("mcp/methods.csv");
        if (!Files.isRegularFile(srg)
                || !Files.isRegularFile(fieldsCsv)
                || !Files.isRegularFile(methodsCsv)) {
            Files.createDirectories(srg.getParent());
            Path srgZip = download(MCP_SRG, home.resolve("mcp/mcp-srg.zip"), sha1Of(MCP_SRG));
            Path stableZip =
                    download(MCP_STABLE, home.resolve("mcp/mcp-stable.zip"), sha1Of(MCP_STABLE));
            unzip(srgZip, "joined.srg", srg);
            unzip(stableZip, "fields.csv", fieldsCsv);
            unzip(stableZip, "methods.csv", methodsCsv);
        }
        System.out.println("mappings: MCP " + MC_VERSION + " (srg) + stable_22");

        Mappings map = Mappings.load(srg, fieldsCsv, methodsCsv);
        Mappings.Hierarchy obf = new Mappings.Hierarchy();
        obf.addJar(client);
        Mappings.remapJar(client, named(), map.toNamed(obf));
        int opened = OpenJar.open(named(), namedOpen(), Set.of());
        System.out.println(
                "game remapped to readable names ("
                        + map.classes()
                        + " classes), "
                        + opened
                        + " members opened for compiling");

        installApi();
        Files.writeString(
                home.resolve("libraries.txt"),
                String.join("\n", libs.stream().map(Path::toString).toList()));
        Files.writeString(home.resolve("client.txt"), client.toString());
        System.out.println("ready: " + home);
        System.out.println("IDE: add these jars as libraries (java -jar stein-sdk.jar classpath):");
        classpath(null).forEach(p -> System.out.println("  " + p));
    }

    /**
     * The game decompiled with readable names, next to the compile jar for the IDE ({@link
     * Decompile}). Never leaves this machine.
     */
    private void sources(boolean force) throws IOException, InterruptedException, SdkException {
        requireSetup();
        List<Path> libs = new ArrayList<>();
        for (String l : Files.readAllLines(home.resolve("libraries.txt"))) {
            if (!l.isBlank()) {
                libs.add(Paths.get(l));
            }
        }
        Decompile.run(home, named(), libs, force);
        Decompile.attach(home, namedOpen());
    }

    private void requireSetup() throws SdkException {
        if (!Files.isRegularFile(home.resolve("libraries.txt"))) {
            throw new SdkException("run 'java -jar stein-sdk.jar setup' first");
        }
    }

    private Path versionFile(String extension) {
        return mc.resolve("versions/" + MC_VERSION + "/" + MC_VERSION + "." + extension);
    }

    /** The manifest entry of a version: its url and sha1. */
    private static Pattern versionEntry(String id) {
        return Pattern.compile(
                "\\{\"id\":\\s*\""
                        + Pattern.quote(id)
                        + "\"[^}]*?\"url\":\\s*\"([^\"]+)\""
                        + "[^}]*?\"sha1\":\\s*\"([0-9a-f]{40})\"");
    }

    /** The 1.8.9.json: the installation's, or Mojang's server's. */
    private String versionJson() throws IOException, InterruptedException, SdkException {
        Path local = versionFile("json");
        if (Files.isRegularFile(local)) {
            return Files.readString(local);
        }
        Path cached = home.resolve(MC_VERSION + ".json");
        if (!Files.isRegularFile(cached)) {
            String manifest = new String(fetch(MANIFEST), StandardCharsets.UTF_8);
            Matcher m = versionEntry(MC_VERSION).matcher(manifest);
            if (!m.find()) {
                throw new SdkException(
                        "Minecraft " + MC_VERSION + " is not in Mojang's version manifest");
            }
            download(m.group(1), cached, m.group(2));
        }
        return Files.readString(cached);
    }

    /** The game jar: the installation's (checked by the json's sha1), or downloaded from Mojang. */
    private Path clientJar(String json) throws IOException, InterruptedException, SdkException {
        String client = object(json, "client");
        String sha1 = field(client, "sha1");
        Path local = versionFile("jar");
        if (Files.isRegularFile(local) && sha1.equals(sha1(local))) {
            System.out.println("minecraft: " + local);
            return local;
        }
        Path jar =
                download(
                        field(client, "url"),
                        home.resolve("minecraft-" + MC_VERSION + ".jar"),
                        sha1);
        System.out.println("minecraft: downloaded from Mojang");
        return jar;
    }

    /**
     * The game's libraries for compiling (no natives): the installation's, or downloaded. One
     * version per name.
     */
    private List<Path> libraries(String json)
            throws IOException, InterruptedException, SdkException {
        Map<String, Path> out = new LinkedHashMap<>();
        Matcher a = Pattern.compile("\"artifact\":\\s*\\{([^}]*)\\}").matcher(json);
        while (a.find()) {
            String art = a.group(1);
            String path = field(art, "path");
            String ga = path.substring(0, path.lastIndexOf('/', path.lastIndexOf('/') - 1));
            if (out.containsKey(ga) || path.contains("-natives-")) {
                continue;
            }
            Path local = mc.resolve("libraries").resolve(path);
            out.put(
                    ga,
                    Files.isRegularFile(local)
                            ? local
                            : download(
                                    field(art, "url"),
                                    home.resolve("libraries").resolve(path),
                                    field(art, "sha1")));
        }
        System.out.println("libraries: " + out.size());
        return new ArrayList<>(out.values());
    }

    /**
     * What this stein-sdk.jar carries for compiling (stein/jars.txt): "role file" per line. Roles:
     * {@code core} and {@code api} (the Loader), {@code lib} (Mixin, MixinExtras, ASM) and {@code
     * sources} (next to their jar, for the IDE).
     */
    private static List<String[]> carried() throws IOException, SdkException {
        try (InputStream in = Sdk.class.getResourceAsStream("/stein/jars.txt")) {
            if (in == null) {
                throw new SdkException("this stein-sdk.jar is missing stein/jars.txt");
            }
            List<String[]> out = new ArrayList<>();
            for (String line : new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\\R")) {
                if (!line.isBlank()) {
                    out.add(line.trim().split(" ", 2));
                }
            }
            return out;
        }
    }

    /**
     * The jars of this SDK version (the Loader's for compiling, Mixin, their sources) in the
     * working folder. Not only in the setup: whoever updates the SDK would compile against the old
     * API until running the setup again, without warning — and so would the IDE, which points to
     * these files. Rewrites only what changed.
     */
    private void installApi() throws IOException, SdkException {
        for (String[] entry : carried()) {
            String r = entry[1];
            byte[] now;
            try (InputStream in = Sdk.class.getResourceAsStream("/stein/" + r)) {
                if (in == null) {
                    throw new SdkException("this stein-sdk.jar is missing " + r);
                }
                now = in.readAllBytes();
            }
            Path to = home.resolve(r);
            if (Files.isRegularFile(to) && Arrays.equals(Files.readAllBytes(to), now)) {
                continue;
            }
            boolean update = Files.exists(to);
            Files.write(to, now);
            if (update) {
                System.out.println(r + " updated to the one in this SDK");
            }
        }
    }

    /**
     * The jars for compiling. With a project that asks for "access" in steinmod.json, the game jar
     * is the one opened only for it (in &lt;project&gt;/build/stein), not the shared one — it is
     * what Gradle and the IDE need to see in order to compile the same as the build. {@code
     * coreOnly} leaves the Loader API out (a mod made of mixins only); a Loader from before the
     * split has no core jar, and its one jar always goes in.
     */
    private List<Path> classpath(Path project) throws IOException, SdkException {
        requireSetup();
        installApi();
        List<Path> cp = new ArrayList<>();
        Path game = project != null ? compileJar(project) : namedOpen();
        Decompile.attach(home, game); // the sources, once "sources" has run
        cp.add(game);
        List<String[]> carried = carried();
        boolean split = carried.stream().anyMatch(e -> e[0].equals("core"));
        for (String[] e : carried) {
            boolean wanted =
                    switch (e[0]) {
                        case "core", "lib" -> true;
                        case "api" -> !coreOnly || !split;
                        default -> false;
                    };
            if (wanted) {
                cp.add(home.resolve(e[1]));
            }
        }
        for (String l : Files.readAllLines(home.resolve("libraries.txt"))) {
            if (!l.isBlank()) {
                cp.add(Paths.get(l));
            }
        }
        return cp;
    }

    /**
     * The game jar for compiling the project: the protected one that the mod asks for in "access"
     * opens only in its own jar. Without "access", the shared one. Rebuilt only when the request
     * (or the game assembled by the setup) changes: the IDE points to this file.
     */
    private Path compileJar(Path project) throws IOException {
        Path manifest = project.resolve("src/main/resources/steinmod.json");
        Set<String> asked = Files.isRegularFile(manifest) ? OpenJar.access(manifest) : Set.of();
        if (asked.isEmpty()) {
            return namedOpen();
        }
        Path work = project.resolve("build/stein");
        Path open = work.resolve("minecraft-compile.jar");
        Path stamp = work.resolve("access.txt");
        String want =
                Files.getLastModifiedTime(named()).toMillis()
                        + "\n"
                        + String.join("\n", new TreeSet<>(asked));
        if (Files.isRegularFile(open)
                && Files.isRegularFile(stamp)
                && Files.readString(stamp).equals(want)) {
            return open;
        }
        Files.createDirectories(work);
        OpenJar.open(named(), open, asked);
        Files.writeString(stamp, want);
        return open;
    }

    // ---- build ----

    /**
     * The steinmod.json of the resources folder, checked; returns the mod file's name
     * (&lt;Name&gt;.steinmod).
     */
    private static String manifest(Path res) throws IOException, SdkException {
        String json = readManifest(res);
        String id = field(json, "id");
        String name = field(json, "name");
        if (id.isEmpty() || field(json, "entry").isEmpty() || field(json, "loader").isEmpty()) {
            throw new SdkException("steinmod.json needs \"id\", \"entry\" and \"loader\"");
        }
        return (name.isEmpty() ? id : name).replaceAll("[^A-Za-z0-9._-]", "") + ".steinmod";
    }

    /** The text of the resources folder's steinmod.json. */
    private static String readManifest(Path res) throws IOException, SdkException {
        Path manifest = res.resolve("steinmod.json");
        if (!Files.isRegularFile(manifest)) {
            throw new SdkException("no steinmod.json in " + res);
        }
        return Files.readString(manifest);
    }

    private Path build(Path project) throws IOException, SdkException, InterruptedException {
        Path src = project.resolve("src/main/java");
        Path res = project.resolve("src/main/resources");
        if (!Files.isRegularFile(res.resolve("steinmod.json"))) {
            throw new SdkException("no src/main/resources/steinmod.json in " + project);
        }
        String file = manifest(res);
        Path work = project.resolve("build/stein");
        deleteTree(work.resolve("classes"));
        Files.createDirectories(work.resolve("classes"));
        List<Path> cp = classpath(project);
        Path libs = project.resolve("libs");
        if (Files.isDirectory(libs)) {
            try (Stream<Path> s = Files.list(libs)) {
                s.filter(p -> p.toString().endsWith(".jar")).sorted().forEach(cp::add);
            }
        }
        compile(src, work.resolve("classes"), cp);

        Path target = project.resolve("build").resolve(file);
        int n = pack(work.resolve("classes"), res, target);
        System.out.println("built " + target + " (" + n + " classes)");
        return target;
    }

    /**
     * Already compiled classes (with readable names) -&gt; the .steinmod: translates to the game's
     * names ({@link Mappings}), checks every reference to the game ({@link ReferenceCheck}) and
     * packages with the resources. It is what the build does after javac, and what the Gradle
     * plugin calls after compileJava. Returns how many classes there were.
     */
    private int pack(Path classesDir, Path res, Path target) throws IOException, SdkException {
        requireSetup();
        manifest(res);
        if (!Files.isDirectory(classesDir)) {
            throw new SdkException("no compiled classes in " + classesDir);
        }

        // Readable names -> the game's.
        Mappings map =
                Mappings.load(
                        home.resolve("mcp/joined.srg"),
                        home.resolve("mcp/fields.csv"),
                        home.resolve("mcp/methods.csv"));
        Mappings.Hierarchy named = new Mappings.Hierarchy();
        named.addJar(named());
        Map<String, byte[]> classes = new TreeMap<>();
        try (Stream<Path> s = Files.walk(classesDir)) {
            for (Path p : s.filter(p -> p.toString().endsWith(".class")).toList()) {
                byte[] b = Files.readAllBytes(p);
                named.add(b);
                classes.put(entryName(classesDir, p), b);
            }
        }
        if (classes.isEmpty()) {
            throw new SdkException("no .class files in " + classesDir);
        }
        Remapper toObf = map.toObf(named);
        // Mixins: their configs and classes checked, and every game name they write as text
        // resolved into the refmap; their shadows renamed along with the rest of the class.
        MixinConfigs mixins = MixinConfigs.read(res, classes);
        if (mixins.any()) {
            toObf = mixins.resolve(named(), map, named, toObf, field(readManifest(res), "id"));
        }
        Map<String, byte[]> out = new LinkedHashMap<>();
        for (Map.Entry<String, byte[]> e : classes.entrySet()) {
            out.put(e.getKey(), Mappings.remap(e.getValue(), toObf, named));
        }
        ReferenceCheck.check(
                out, Paths.get(Files.readString(home.resolve("client.txt")).trim()), map);

        List<Path> resources;
        try (Stream<Path> s = Files.walk(res)) {
            resources = s.filter(Files::isRegularFile).sorted().toList();
        }
        if (target.getParent() != null) {
            Files.createDirectories(target.getParent());
        }
        try (JarOutputStream jar = new JarOutputStream(Files.newOutputStream(target))) {
            for (Map.Entry<String, byte[]> e : out.entrySet()) {
                writeEntry(jar, e.getKey(), e.getValue());
            }
            Map<String, byte[]> generated = mixins.files();
            for (Path p : resources) {
                String name = entryName(res, p);
                if (!generated.containsKey(name)) {
                    writeEntry(jar, name, Files.readAllBytes(p));
                }
            }
            for (Map.Entry<String, byte[]> e : generated.entrySet()) {
                writeEntry(jar, e.getKey(), e.getValue());
            }
        }
        return out.size();
    }

    /** Jar entry name of a file under root: relative, with '/'. */
    private static String entryName(Path root, Path file) {
        return root.relativize(file).toString().replace('\\', '/');
    }

    private static void writeEntry(JarOutputStream jar, String name, byte[] data)
            throws IOException {
        jar.putNextEntry(new JarEntry(name));
        jar.write(data);
        jar.closeEntry();
    }

    private void compile(Path src, Path out, List<Path> cp) throws IOException, SdkException {
        JavaCompiler javac = ToolProvider.getSystemJavaCompiler();
        if (javac == null) {
            throw new SdkException("no Java compiler: run the SDK with a JDK, not a JRE");
        }
        List<String> files;
        try (Stream<Path> s = Files.walk(src)) {
            files = s.filter(p -> p.toString().endsWith(".java")).map(Path::toString).toList();
        }
        if (files.isEmpty()) {
            throw new SdkException("no .java files in " + src);
        }
        List<String> args =
                new ArrayList<>(
                        List.of(
                                "--release",
                                String.valueOf(RELEASE),
                                "-proc:none",
                                "-encoding",
                                "UTF-8",
                                "-nowarn",
                                "-d",
                                out.toString(),
                                "-cp",
                                String.join(
                                        File.pathSeparator,
                                        cp.stream().map(Path::toString).toList())));
        args.addAll(files);
        int rc = javac.run(null, null, null, args.toArray(new String[0]));
        if (rc != 0) {
            throw new SdkException("compilation failed");
        }
    }

    private void install(Path mod) throws IOException {
        Path mods = mc.resolve("mods");
        Files.createDirectories(mods);
        Files.copy(mod, mods.resolve(mod.getFileName()), StandardCopyOption.REPLACE_EXISTING);
        System.out.println("installed into " + mods);
    }

    // ---- utilities ----

    /** The object {"...": {...}} named key in the json (without nesting inside it). */
    private static String object(String json, String key) throws SdkException {
        Matcher m =
                Pattern.compile("\"" + Pattern.quote(key) + "\":\\s*\\{([^}]*)\\}").matcher(json);
        if (!m.find()) {
            throw new SdkException("\"" + key + "\" not found");
        }
        return m.group(1);
    }

    /** The text value of key ("" if there is none). */
    static String field(String json, String key) {
        Matcher m =
                Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*\"([^\"]*)\"")
                        .matcher(json);
        return m.find() ? m.group(1) : "";
    }

    private static final HttpClient HTTP =
            HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).build();

    private static byte[] fetch(String url) throws IOException, InterruptedException, SdkException {
        HttpResponse<byte[]> r =
                HTTP.send(
                        HttpRequest.newBuilder(URI.create(url)).build(),
                        HttpResponse.BodyHandlers.ofByteArray());
        if (r.statusCode() != 200) {
            throw new SdkException("download failed (" + r.statusCode() + "): " + url);
        }
        return r.body();
    }

    /** The .sha1 that maven publishes next to the file. */
    private static String sha1Of(String url)
            throws IOException, InterruptedException, SdkException {
        return new String(fetch(url + ".sha1"), StandardCharsets.US_ASCII).trim().split("\\s")[0];
    }

    /**
     * Downloads to target, checked by sha1; if it is already there with the right sha1, does not
     * download.
     */
    private static Path download(String url, Path target, String sha1)
            throws IOException, InterruptedException, SdkException {
        if (Files.isRegularFile(target) && sha1.equals(sha1(target))) {
            return target;
        }
        byte[] data = fetch(url);
        String got = HexFormat.of().formatHex(sha1Digest().digest(data));
        if (!got.equals(sha1)) {
            throw new SdkException("checksum mismatch for " + url);
        }
        Files.createDirectories(target.getParent());
        Files.write(target, data);
        return target;
    }

    private static String sha1(Path file) throws IOException {
        return HexFormat.of().formatHex(sha1Digest().digest(Files.readAllBytes(file)));
    }

    private static MessageDigest sha1Digest() {
        try {
            return MessageDigest.getInstance("SHA-1");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void unzip(Path zip, String name, Path target) throws IOException, SdkException {
        try (ZipFile z = new ZipFile(zip.toFile())) {
            ZipEntry e =
                    z.stream()
                            .filter(
                                    x ->
                                            x.getName().equals(name)
                                                    || x.getName().endsWith("/" + name))
                            .findFirst()
                            .orElse(null);
            if (e == null) {
                throw new SdkException(name + " not found in " + zip.getFileName());
            }
            try (InputStream in = z.getInputStream(e)) {
                Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
            }
        }
    }

    private static void deleteTree(Path dir) throws IOException {
        if (!Files.exists(dir)) {
            return;
        }
        try (Stream<Path> s = Files.walk(dir)) {
            for (Path p : s.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(p);
            }
        }
    }
}
