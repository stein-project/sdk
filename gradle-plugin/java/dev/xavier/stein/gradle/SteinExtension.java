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
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;

/**
 * The {@code stein { }} block of the mod's build.gradle.
 *
 * <pre>
 *   stein {
 *       sdkVersion = "x.y.z"                       // the stein-sdk.jar release (default: the plugin's)
 *       minecraftDir = file("D:/Games/.minecraft") // if .minecraft is not in the usual place
 *       sdkJar = file("../stein-sdk.jar")          // a local stein-sdk.jar, nothing downloaded
 *       loaderApi = false                          // compile against the Loader core only
 *       installDir = file("D:/Games/.steinclient") // the Stein installation runClient starts
 *       runDir = file("run")                       // runClient's game folder (default build/run)
 *       modsDir = file("../other-mods")            // more .steinmod files for runClient
 *       runJvmArgs = ["-Xmx3G"]                    // more JVM arguments for runClient
 *       runArgs = ["--server", "localhost"]        // more game arguments for runClient
 *   }
 * </pre>
 *
 * <p>The game runClient starts is the player's own Stein installation on this machine (the one the
 * Stein Client or the installer made); {@code bridgeJar} and {@code loaderJars} swap in other
 * builds of the Stein Bridge and Loader.
 */
public abstract class SteinExtension {

    /**
     * The stein-sdk.jar version, downloaded from the SDK releases ({@code SdkTool.RELEASES}, then
     * v&lt;version&gt;/stein-sdk.jar).
     */
    public abstract Property<String> getSdkVersion();

    /** The .minecraft: where the setup takes the game from, and where installMod copies to. */
    public abstract DirectoryProperty getMinecraftDir();

    /** A local stein-sdk.jar; with it nothing is downloaded (also -Pstein.sdkJar=path). */
    public abstract RegularFileProperty getSdkJar();

    /**
     * The SDK working folder (default: STEIN_SDK_HOME or ~/.stein-sdk), where the setup assembles
     * the game.
     */
    public abstract DirectoryProperty getSdkHome();

    /**
     * Whether the Loader API goes on the compile classpath (default true). A mod made of mixins
     * only can compile against the Loader core alone; the player always has both installed.
     */
    public abstract Property<Boolean> getLoaderApi();

    /**
     * The folder with the Stein installation runClient starts (it has versions/1.8.9-SteinLoader;
     * also -Pstein.installDir=path). Default: the Stein Client's folder, then the .minecraft.
     */
    public abstract DirectoryProperty getInstallDir();

    /** runClient's game folder: worlds, options, logs and the mods folder it fills. */
    public abstract DirectoryProperty getRunDir();

    /** A folder of .steinmod files runClient also puts in the game (also -Pstein.mods=path). */
    public abstract DirectoryProperty getModsDir();

    /** More JVM arguments for runClient (also -Pstein.jvmArgs="-Da=b -Dc=d"). */
    public abstract ListProperty<String> getRunJvmArgs();

    /** More game arguments for runClient (also -Pstein.args="--server localhost"). */
    public abstract ListProperty<String> getRunArgs();

    /** The player name in runClient (default "Dev"; offline). */
    public abstract Property<String> getUsername();

    /** Another Stein Bridge jar for runClient (also -Pstein.bridgeJar=path). */
    public abstract RegularFileProperty getBridgeJar();

    /** Other Stein Loader jars for runClient (also -Pstein.loaderJars=a.jar,b.jar). */
    public abstract ConfigurableFileCollection getLoaderJars();
}
