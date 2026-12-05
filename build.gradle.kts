// The Stein SDK build.
//
//   ./gradlew build          stein-sdk.jar, the template project zip and the guide in build/sdk; formatting check
//   ./gradlew templateTest   a mod author's path from scratch: SDK setup, then the template, the examples and the
//                            API test mod built with the command line
//   ./gradlew pluginTest     the template built with its own Gradle wrapper and the Gradle plugin from build/maven-repo
//   ./gradlew spotlessApply  formats the Java code (google-java-format, AOSP style)
//   ./gradlew publishPlugin  the Gradle plugin and the stein-api into build/maven-repo
//
// stein-sdk.jar carries the Loader's jars for compiling (loaderJars in gradle.properties: today stein-api.jar): from the
// loader repository next to this one when it is built (../loader, or -PloaderDir=...), otherwise the released ones
// (steinApiVersion). It also carries Mixin and MixinExtras, for compiling mods' mixins.
import java.nio.file.FileSystems
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

plugins {
    java
    alias(libs.plugins.spotless)
}

group = "dev.xavier.stein"
version = Regex("""String VERSION = "([^"]+)"""")
    .find(file("src/main/java/dev/xavier/stein/sdk/Sdk.java").readText())!!.groupValues[1]

java {
    toolchain.languageVersion = JavaLanguageVersion.of(25)
}

repositories {
    mavenCentral()
}

dependencies {
    implementation(libs.asm)
    implementation(libs.asm.commons)
    implementation(libs.asm.tree)
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release = 25
    options.compilerArgs.add("-nowarn")
    // What javac writes without -g: file names and line numbers, as the release builds always had.
    options.debugOptions.debugLevel = "source,lines"
}

// The Loader jars this SDK packs (loaderJars in gradle.properties, role=file): the Loader's own build when the loader
// repository sits next to this one, otherwise the released ones (steinApiVersion) from the public Maven repository, so
// a clone of this repository builds on its own. Each goes with its -sources.jar.
val loaderDir = file(findProperty("loaderDir") ?: "../loader")
val localApi = loaderDir.resolve("build/libs")
val loaderJars: List<Pair<String, String>> = providers.gradleProperty("loaderJars").get().split(",")
    .map { it.trim().split("=", limit = 2).let { (role, jar) -> role to jar } }
fun sourcesOf(jar: String) = jar.removeSuffix(".jar") + "-sources.jar"
val useLocalApi = loaderJars.all { (_, jar) -> localApi.resolve(jar).isFile && localApi.resolve(sourcesOf(jar)).isFile }
val steinApiVersion = providers.gradleProperty("steinApiVersion").get()

repositories {
    maven {
        name = "stein"
        url = uri("https://raw.githubusercontent.com/Stein-Project/sdk/maven")
        content { loaderJars.forEach { (_, jar) -> includeModule("dev.xavier.stein", jar.removeSuffix(".jar")) } }
    }
}

val steinApiRelease = configurations.detachedConfiguration(
    *loaderJars.flatMap { (_, jar) ->
        val module = "dev.xavier.stein:${jar.removeSuffix(".jar")}:$steinApiVersion"
        listOf(dependencies.create(module), dependencies.create("$module:sources"))
    }.toTypedArray(),
).apply {
    isTransitive = false
    // Our own artifact, published by the SDK release; verification-metadata.xml covers the third-party libraries.
    resolutionStrategy.disableDependencyVerification()
}

// Mixin and MixinExtras (MIT) for compiling mods' mixins, with their sources for the IDE, and ASM for the Opcodes
// constants mixins use in @At. Compile-time only: the game runs with the Loader's own copies.
val mixinLibs: Configuration = configurations.create("mixinLibs") { isTransitive = false }
val mixinSources: Configuration = configurations.create("mixinSources") { isTransitive = false }
dependencies {
    mixinLibs(libs.sponge.mixin)
    mixinLibs(libs.mixinextras)
    mixinLibs(libs.asm)
    for (lib in listOf(libs.sponge.mixin, libs.mixinextras)) {
        mixinSources(variantOf(lib) { classifier("sources") })
    }
}
/** The fixed name a library gets in the SDK's working folder (the IDE points at it across versions). */
fun libName(file: String): String {
    val base = Regex("""^(sponge-mixin|mixinextras-common|asm)-.*?(-sources)?\.jar$""").find(file)
        ?: error("unexpected library $file")
    return base.groupValues[1] + base.groupValues[2] + ".jar"
}

// The index of what stein-sdk.jar carries in stein/: "role file" per line. The SDK installs every file into its working
// folder and puts core, api and lib on the classpath (sources jars sit next to their jar, for the IDE).
val jarsIndex = layout.buildDirectory.file("stein-index/jars.txt")
val writeJarsIndex = tasks.register("writeJarsIndex") {
    val lines = loaderJars.flatMap { (role, jar) -> listOf("$role $jar", "sources ${sourcesOf(jar)}") } +
        listOf("lib sponge-mixin.jar", "sources sponge-mixin-sources.jar", "lib mixinextras-common.jar",
            "sources mixinextras-common-sources.jar", "lib asm.jar")
    inputs.property("lines", lines)
    outputs.file(jarsIndex)
    doLast { jarsIndex.get().asFile.apply { parentFile.mkdirs() }.writeText(lines.joinToString("\n", postfix = "\n")) }
}

val steinApiJars = tasks.register<Sync>("steinApiJars") {
    description = "Puts the Loader jars, Mixin and their sources in build/stein-api: what stein-sdk.jar carries."
    into(layout.buildDirectory.dir("stein-api"))
    if (useLocalApi) {
        from(localApi) { include(loaderJars.flatMap { (_, jar) -> listOf(jar, sourcesOf(jar)) }) }
    } else {
        from(steinApiRelease) {
            rename { f ->
                val jar = loaderJars.map { it.second }.first { f.startsWith(it.removeSuffix(".jar") + "-") }
                if (f.endsWith("-sources.jar")) sourcesOf(jar) else jar
            }
        }
        doFirst { logger.lifecycle("no Loader build in $loaderDir: packing the released Loader jars $steinApiVersion") }
    }
    from(mixinLibs) { rename { libName(it) } }
    from(mixinSources) { rename { libName(it) } }
    from(writeJarsIndex)
}
val steinApi = layout.buildDirectory.dir("stein-api")

// stein-sdk.jar: the SDK, ASM (BSD, licence alongside), the Loader's jars for compiling and Mixin, with sources. Nothing from Mojang or
// MCP: the SDK setup builds the game with readable names on the mod author's machine.
val sdkJar = tasks.register<Jar>("sdkJar") {
    group = "build"
    description = "Builds build/sdk/stein-sdk.jar, the mod author's tool."
    destinationDirectory = layout.buildDirectory.dir("sdk")
    archiveFileName = "stein-sdk.jar"
    manifest.attributes(
        "Main-Class" to "dev.xavier.stein.sdk.Sdk",
        "Implementation-Title" to "Stein SDK",
        "Implementation-Version" to project.version,
    )
    from(sourceSets.main.map { it.output })
    from(configurations.runtimeClasspath.map { cp -> cp.map { zipTree(it) } }) {
        exclude("module-info.class", "META-INF/MANIFEST.MF", "META-INF/versions/**")
    }
    from(files("LICENSE", "NOTICE")) {
        into("META-INF")
    }
    from("tools/asm-license.txt") {
        into("META-INF")
        rename { "ASM-LICENSE.txt" }
    }
    from(steinApiJars) {
        into("stein")
    }
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    doFirst {
        val dir = steinApi.get().asFile
        val missing = loaderJars.flatMap { (_, jar) -> listOf(jar, sourcesOf(jar)) }.filter { !dir.resolve(it).isFile }
        check(missing.isEmpty()) {
            "no $missing in build/stein-api: build the loader in $loaderDir, or check steinApiVersion"
        }
    }
}

val templateZip = tasks.register<Zip>("templateZip") {
    group = "build"
    description = "Packs the template project into build/sdk/stein-mod-template.zip."
    destinationDirectory = layout.buildDirectory.dir("sdk")
    archiveFileName = "stein-mod-template.zip"
    from("template") {
        exclude("build", ".gradle", "bin")
        // gradlew runs as is on Linux and macOS after unzipping.
        filesMatching("gradlew") {
            permissions { unix("rwxr-xr-x") }
        }
    }
    // Gradle leaves .gitignore files out of every copy; the template project ships its own.
    val gitignore = file("template/.gitignore")
    inputs.file(gitignore)
    doLast {
        val zip = archiveFile.get().asFile.toPath()
        FileSystems.newFileSystem(zip).use { fs ->
            Files.copy(gitignore.toPath(), fs.getPath(".gitignore"))
        }
    }
}

val guide = tasks.register<Copy>("guide") {
    description = "Copies the guide next to the SDK jar."
    from("README.md")
    into(layout.buildDirectory.dir("sdk"))
}

tasks.assemble {
    dependsOn(sdkJar, templateZip, guide)
}

// A mod author's path, from scratch: the SDK setup in its own folder (build/sdk-home), a build of the template project
// copied out of the repository, and a check of what came out — the example screen extends the game's GuiScreen (axu)
// and the methods it overrides have the game's names, otherwise the game would never call them; its mixin has its
// refmap. Then the examples, the API test mod (test/apitest) and the mixin test mod (test/mixintest), so a change in
// the API that breaks them shows up here; the mixin test's refmap and renamed shadows are checked name by name, and
// the mods in test/mixinerrors must fail with their messages. Last, "runtime" against a made-up installation and
// "sources" (the decompiler). The setup downloads Minecraft 1.8.9 from Mojang and the MCP mappings the first time.
val templateTest = tasks.register("templateTest") {
    group = "verification"
    description = "Sets up the SDK from scratch and builds the template, the examples and the API test mod with it."
    dependsOn(sdkJar, templateZip)
    val java = javaToolchains.launcherFor { languageVersion = JavaLanguageVersion.of(25) }
    val sdk = sdkJar.flatMap { it.archiveFile }
    val zip = templateZip.flatMap { it.archiveFile }
    val work = layout.buildDirectory.dir("sdk-test")
    val home = layout.buildDirectory.dir("sdk-home")
    val mods = (file("examples").listFiles { f -> f.isDirectory }.orEmpty().sorted() + file("test/apitest") +
        file("test/mixintest")).filter { it.resolve("src/main/resources/steinmod.json").isFile }
    val errors = file("test/mixinerrors")
    inputs.files((mods + errors).map { fileTree(it) { exclude("build/**", ".gradle/**", "bin/**") } })
    doLast {
        val javaBin = java.get().executablePath.asFile.absolutePath
        val sdkPath = sdk.get().asFile.absolutePath
        val project = work.get().dir("mymod").asFile
        work.get().asFile.deleteRecursively()
        project.mkdirs()
        ant.withGroovyBuilder { "unzip"("src" to zip.get().asFile, "dest" to project) }
        fun run(dir: File, vararg args: String, fails: Boolean = false): String {
            val p = ProcessBuilder(javaBin, *args).directory(dir).redirectErrorStream(true)
            p.environment()["STEIN_SDK_HOME"] = home.get().asFile.absolutePath
            val proc = p.start()
            val out = proc.inputStream.bufferedReader().readText()
            val ok = proc.waitFor() == 0
            check(ok != fails) { "java ${args.joinToString(" ")} in $dir ${if (fails) "built" else "failed"}:\n$out" }
            return out
        }
        run(project, "-jar", sdkPath, "setup")
        run(project, "-jar", sdkPath, "build")
        val mod = project.resolve("build/ExampleMod.steinmod")
        val javap = java.get().metadata.installationPath.file("bin/javap").asFile.absolutePath
        val sig = ProcessBuilder(javap, "-p", "-cp", mod.absolutePath, "com.example.examplemod.ExampleScreen")
            .redirectErrorStream(true).start().inputStream.bufferedReader().readText()
        for (want in listOf("extends axu", "public void b();", "protected void a(avs);",
                "public void a(int, int, float);")) {
            check(sig.contains(want)) { "ExampleScreen is missing '$want':\n$sig" }
        }
        checkEntries(mod, mapOf("examplemod.refmap.json" to listOf("\"showCrosshair\": \"Lavo;b()Z\""),
            "examplemod.mixins.json" to listOf("\"refmap\": \"examplemod.refmap.json\"")))
        logger.lifecycle("template built and translated to the game's names: $mod")
        for (dir in mods) {
            val target = work.get().dir(dir.name).asFile
            copyProject(dir, target)
            val out = run(target, "-jar", sdkPath, "build")
            logger.lifecycle(out.lines().last { it.startsWith("built ") })
        }
        val mixinMod = work.get().file("mixintest/build/MixinTest.steinmod").asFile
        checkMixinTest(mixinMod, javap)
        val bad = work.get().dir("mixinerrors").asFile
        copyProject(errors, bad)
        val refused = run(bad, "-jar", sdkPath, "build", fails = true)
        for (want in listOf("GuiIngame has no method showCrosshairs (did you mean showCrosshair()Z?)",
                "GuiIngame has no field notAField:I",
                "Minecraft has no method getRenderViewEntityy()Lnet/minecraft/entity/Entity;",
                "FontRenderer.drawString has 2 overloads",
                "mixins into Stein's own classes (dev.xavier.stein.*) are not allowed")) {
            check(refused.contains(want)) { "test/mixinerrors: no \"$want\" in:\n$refused" }
        }
        val config = bad.resolve("src/main/resources/mixinerrors.mixins.json")
        config.writeText(config.readText().replace("\"Mistakes\",", "\"Mistakes\", \"Missing\","))
        val missing = run(bad, "-jar", sdkPath, "build", fails = true)
        check(missing.contains("com.example.mixinerrors.mixin.Missing does not exist")) {
            "test/mixinerrors with a missing class:\n$missing"
        }
        logger.lifecycle("mixin mistakes refused with their messages")
        checkRuntime(work.get().dir("fake-mc").asFile) { args -> run(project, "-jar", sdkPath, *args) }
        run(project, "-jar", sdkPath, "sources")
        val sources = home.get().file("1.8.9/minecraft-named-open-sources.jar").asFile
        ZipFile(sources).use { z ->
            check(z.getEntry("net/minecraft/client/gui/GuiIngame.java") != null) { "no GuiIngame.java in $sources" }
        }
        logger.lifecycle("game decompiled for the IDE: $sources")
    }
}

/** Checks that each named entry of a jar has every given text. */
fun checkEntries(jar: File, want: Map<String, List<String>>) {
    ZipFile(jar).use { z ->
        for ((name, texts) in want) {
            val entry = z.getEntry(name) ?: error("$jar has no $name")
            val text = z.getInputStream(entry).bufferedReader().readText()
            for (t in texts) {
                check(text.contains(t)) { "$jar: $name has no $t:\n$text" }
            }
        }
    }
}

/**
 * The mixin test mod: every kind of name a mixin writes, with its obfuscated 1.8.9 name in the refmap (GuiIngame is
 * avo, Minecraft ave, FontRenderer avn), and the shadowed members renamed in the class.
 */
fun checkMixinTest(mod: File, javap: String) {
    val mixin = "com/example/mixintest/mixin/"
    checkEntries(mod, mapOf(
        "mixintest.mixins.json" to listOf("\"refmap\": \"mixintest.refmap.json\"", "\"compatibilityLevel\": \"JAVA_25\""),
        "mixintest.refmap.json" to listOf(
            "\"${mixin}GuiIngameMixin\": {\n      \"showCrosshair\": \"Lavo;b()Z\"",
            "\"remainingHighlightTicks\": \"r:I\"",
            "\"updateCounter\": \"n:I\"",
            "\"showCrosshair\": \"b()Z\"",
            "\"drawString(Ljava/lang/String;III)I\": \"Lavn;a(Ljava/lang/String;III)I\"",
            "\"getStringWidth\": \"Lavn;a(Ljava/lang/String;)I\"",
            "\"net.minecraft.client.Minecraft\": \"ave\"",
            "\"runTick\": \"Lave;s()V\"",
            "\"Lnet/minecraft/client/Minecraft;getRenderViewEntity()Lnet/minecraft/entity/Entity;\": \"Lave;ac()Lpk;\"",
            "\"Lnet/minecraft/client/Minecraft;thePlayer:Lnet/minecraft/client/entity/EntityPlayerSP;\": \"Lave;h:Lbew;\"",
        ),
    ))
    val sig = ProcessBuilder(javap, "-p", "-c", "-cp", mod.absolutePath, "com.example.mixintest.mixin.GuiIngameMixin")
        .redirectErrorStream(true).start().inputStream.bufferedReader().readText()
    for (want in listOf("private ave j;", "public abstract avn f();", "Field j:Lave;", "Method f:()Lavn;")) {
        check(sig.contains(want)) { "GuiIngameMixin is missing '$want':\n$sig" }
    }
    logger.lifecycle("mixin test: refmap and shadows have the game's names")
}

/**
 * "runtime" against a made-up Stein installation: a library for every system, one for another system only, a natives
 * jar, the Bridge swapped for another jar, and the patched game last.
 */
fun checkRuntime(mc: File, sdk: (Array<String>) -> String) {
    mc.deleteRecursively()
    val version = mc.resolve("versions/1.8.9-SteinLoader").apply { mkdirs() }
    fun jar(path: String, entry: String = "a.txt") = mc.resolve("libraries/$path").apply {
        parentFile.mkdirs()
        ZipOutputStream(outputStream()).use { it.putNextEntry(ZipEntry(entry)); it.closeEntry() }
    }
    jar("dev/xavier/stein/steinbridge/1/steinbridge-1.jar")
    jar("dev/xavier/stein/steinloader/1/steinloader-1.jar")
    jar("com/example/lib/1/lib-1.jar")
    val os = System.getProperty("os.name").lowercase().let {
        if (it.contains("win")) "windows" else if (it.contains("mac")) "osx" else "linux"
    }
    jar("com/example/nat/1/nat-1-natives-$os.jar", "native.lib")
    version.resolve("1.8.9-SteinLoader.jar").writeText("")
    val other = if (os == "windows") "linux" else "windows"
    version.resolve("1.8.9-SteinLoader.json").writeText("""
        {"id": "1.8.9-SteinLoader", "assets": "1.8", "mainClass": "dev.xavier.stein.bridge.launch.Main",
         "libraries": [
          {"name": "dev.xavier.stein:steinbridge:1"},
          {"name": "dev.xavier.stein:steinloader:1"},
          {"name": "com.example:lib:1", "downloads": {"artifact": {"path": "com/example/lib/1/lib-1.jar"}}},
          {"name": "com.example:other:1", "rules": [{"action": "allow", "os": {"name": "$other"}}]},
          {"name": "com.example:nat:1", "natives": {"$os": "natives-$os"}}
         ]}
    """.trimIndent())
    val bridge = mc.resolve("my-bridge.jar").apply { writeText("") }
    val natives = mc.resolve("natives")
    val out = sdk(arrayOf("runtime", "--install", mc.path, "--natives", natives.path, "--bridge", bridge.path)).lines()
    val cp = out.filter { it.startsWith("cp ") }.map { File(it.removePrefix("cp ")).name }
    check(cp == listOf("my-bridge.jar", "steinloader-1.jar", "lib-1.jar", "1.8.9-SteinLoader.jar")) { "runtime: $out" }
    check("main dev.xavier.stein.bridge.launch.Main" in out && "assetIndex 1.8" in out) { "runtime: $out" }
    check(natives.resolve("native.lib").isFile) { "runtime did not unpack the natives into $natives" }
    logger.lifecycle("runtime: the made-up installation reads as expected")
}

/** Copies a mod project, without what a build left in it. */
fun copyProject(from: File, to: File) {
    from.walkTopDown()
        .onEnter { it == from || it.name !in setOf("build", ".gradle", "bin") }
        .filter { it.isFile }
        .forEach { it.copyTo(to.resolve(it.relativeTo(from)), overwrite = true) }
}

val publishPlugin = tasks.register("publishPlugin") {
    group = "publishing"
    description = "Publishes the Gradle plugin and the stein-api into build/maven-repo (-PsteinRepo=... elsewhere)."
    dependsOn(gradle.includedBuild("stein-gradle").task(":publishAllPublicationsToSteinRepository"))
    val repo = file(findProperty("steinRepo") ?: "build/maven-repo")
    // Nothing from Mojang or MCP in what goes to maven: neither the plugin nor the API.
    doLast {
        val jars = repo.resolve("dev/xavier/stein").walkTopDown().filter { it.name.endsWith(".jar") }.toList()
        for (jar in jars) {
            ZipFile(jar).use { z ->
                val bad = z.entries().toList().map { it.name }.filter { Regex("1\\.8\\.9|minecraft").containsMatchIn(it) }
                check(bad.isEmpty()) { "$jar has game files inside: $bad" }
            }
        }
        logger.lifecycle("Gradle plugin: ${jars.size} jar(s) in $repo, none with game files")
    }
}

// What a mod author does with Gradle: the template project, unzipped, built by its own Gradle wrapper with the plugin
// it names in build.gradle — read from build/maven-repo instead of the public Maven repository, and with the new
// stein-sdk.jar (-Pstein.sdkJar) instead of a download. The plugin version the template asks for must be this SDK's.
val pluginTest = tasks.register("pluginTest") {
    group = "verification"
    description = "Builds the template project with its Gradle wrapper and the Gradle plugin from build/maven-repo."
    dependsOn(publishPlugin, sdkJar, templateZip)
    mustRunAfter(templateTest)
    val java = javaToolchains.launcherFor { languageVersion = JavaLanguageVersion.of(25) }
    val sdk = sdkJar.flatMap { it.archiveFile }
    val zip = templateZip.flatMap { it.archiveFile }
    val repo = file(findProperty("steinRepo") ?: "build/maven-repo")
    val work = layout.buildDirectory.dir("plugin-test")
    val home = layout.buildDirectory.dir("sdk-home")
    val windows = System.getProperty("os.name").lowercase().contains("win")
    doLast {
        val project = work.get().dir("mymod").asFile
        work.get().asFile.deleteRecursively()
        project.mkdirs()
        ant.withGroovyBuilder { "unzip"("src" to zip.get().asFile, "dest" to project) }
        val settings = project.resolve("settings.gradle")
        val public = Regex("""uri\("https://[^"]+/maven"\)""")
        check(public.containsMatchIn(settings.readText())) { "no Maven repository in the template's settings.gradle" }
        settings.writeText(settings.readText().replace(public, "uri(\"${repo.toURI()}\")"))
        val cmd = if (windows) listOf("cmd", "/c", project.resolve("gradlew.bat").absolutePath)
            else listOf("sh", project.resolve("gradlew").absolutePath)
        // runClient against a made-up installation whose "game" is a Main that prints what it was given.
        val fake = work.get().dir("fake-install").asFile
        fakeInstallation(fake, java.get().metadata.installationPath.asFile)
        val tasks = listOf("build", "genIntellijRuns", "genEclipseRuns", "runClient", "-Pstein.installDir=$fake",
            "-Pstein.debug=true", "-Pstein.debugPort=50505")
        val p = ProcessBuilder(cmd + tasks + listOf("--no-daemon", "--stacktrace", "-Pstein.sdkJar=${sdk.get().asFile}"))
            .directory(project).redirectErrorStream(true)
        p.environment()["STEIN_SDK_HOME"] = home.get().asFile.absolutePath
        p.environment()["JAVA_HOME"] = java.get().metadata.installationPath.asFile.absolutePath
        val proc = p.start()
        val out = proc.inputStream.bufferedReader().readText()
        check(proc.waitFor() == 0) { "the template's gradlew build failed:\n$out" }
        val mod = project.resolve("build/libs/ExampleMod.steinmod")
        check(mod.isFile) { "gradlew build made no $mod:\n$out" }
        ZipFile(mod).use { z ->
            val names = z.entries().toList().map { it.name }
            for (want in listOf("steinmod.json", "com/example/examplemod/ExampleMod.class")) {
                check(want in names) { "$mod has no $want: $names" }
            }
        }
        checkEntries(mod, mapOf("examplemod.refmap.json" to listOf("\"showCrosshair\": \"Lavo;b()Z\"")))
        logger.lifecycle("template built by its Gradle wrapper with the plugin: $mod")
        for (want in listOf("FAKE-MAIN", "--gameDir", "mods: ExampleMod.steinmod", "--assetIndex 1.8",
                "Listening for transport dt_socket at address: 50505")) {
            check(out.contains(want)) { "runClient did not show \"$want\":\n$out" }
        }
        logger.lifecycle("runClient started the made-up installation with the mod, debugger listening")
        for (f in listOf(".idea/runConfigurations/examplemod_runClient.xml", ".idea/runConfigurations/examplemod_attach.xml",
                "examplemod runClient.launch", "examplemod attach to debugClient.launch")) {
            check(project.resolve(f).isFile) { "no $f after genIntellijRuns / genEclipseRuns" }
        }
        logger.lifecycle("IDE run configurations written")
    }
}

/**
 * A Stein installation with nothing from the game: versions/1.8.9-SteinLoader with a "game" jar whose
 * dev.xavier.stein.bridge.launch.Main prints its arguments and the mods folder, for runClient to start.
 */
fun fakeInstallation(dir: File, jdk: File) {
    dir.deleteRecursively()
    val src = dir.resolve("src/dev/xavier/stein/bridge/launch/Main.java").apply { parentFile.mkdirs() }
    src.writeText("""
        package dev.xavier.stein.bridge.launch;
        public class Main {
            public static void main(String[] args) throws Exception {
                System.out.println("FAKE-MAIN " + String.join(" ", args));
                java.io.File[] mods = new java.io.File("mods").listFiles();
                StringBuilder sb = new StringBuilder("mods:");
                for (java.io.File f : mods == null ? new java.io.File[0] : mods) sb.append(' ').append(f.getName());
                System.out.println(sb);
            }
        }
    """.trimIndent())
    val classes = dir.resolve("classes")
    val javac = ProcessBuilder(jdk.resolve("bin/javac").path, "-d", classes.path, src.path).redirectErrorStream(true).start()
    check(javac.waitFor() == 0) { javac.inputStream.bufferedReader().readText() }
    val version = dir.resolve("versions/1.8.9-SteinLoader").apply { mkdirs() }
    ZipOutputStream(version.resolve("1.8.9-SteinLoader.jar").outputStream()).use { z ->
        z.putNextEntry(ZipEntry("dev/xavier/stein/bridge/launch/Main.class"))
        z.write(classes.resolve("dev/xavier/stein/bridge/launch/Main.class").readBytes())
        z.closeEntry()
    }
    version.resolve("1.8.9-SteinLoader.json").writeText("""{"id": "1.8.9-SteinLoader", "assets": "1.8", "libraries": []}""")
}

spotless {
    // LF everywhere, as committed (.editorconfig); Windows checkouts too.
    lineEndings = com.diffplug.spotless.LineEnding.UNIX
    java {
        target("src/**/*.java", "template/src/**/*.java", "examples/*/src/**/*.java", "test/*/src/**/*.java",
            "gradle-plugin/java/**/*.java")
        googleJavaFormat(libs.versions.google.java.format.get()).aosp().reorderImports(true)
    }
}
