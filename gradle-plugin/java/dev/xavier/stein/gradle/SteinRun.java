/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Breno Xavier
 *
 * Part of the Stein SDK, licensed under the MIT License (see LICENSE).
 */

package dev.xavier.stein.gradle;

import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.FileSystemOperations;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.JavaExec;
import org.gradle.api.tasks.TaskAction;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

import javax.inject.Inject;

/**
 * {@code runClient} and {@code debugClient}: the game with Stein and this mod, from the player's
 * own installation, in a game folder of the project's (build/run by default). Its mods folder is
 * filled on every run: this mod, plus the .steinmod files of {@code stein.modsDir}.
 *
 * <p>From an IDE, running this task in debug mode attaches the IDE's debugger (IntelliJ and Eclipse
 * do this for Gradle's Java processes); {@code debugClient} instead waits for any debugger on port
 * 5005 ({@code -Pstein.debugPort}, {@code -Pstein.debugSuspend=true} to wait before the game
 * starts).
 */
public abstract class SteinRun extends JavaExec {

    /** The .steinmod this project builds. */
    @Internal
    public abstract RegularFileProperty getModFile();

    /** More .steinmod files to put in the game (optional). */
    @Internal
    public abstract DirectoryProperty getModsDir();

    /** The game folder (also the working directory). */
    @Internal
    public abstract DirectoryProperty getRunDir();

    @Inject
    protected abstract FileSystemOperations getFiles();

    public SteinRun() {
        setGroup("stein");
        // A game is never up to date.
        getOutputs().upToDateWhen(t -> false);
    }

    @TaskAction
    @Override
    public void exec() {
        File run = getRunDir().get().getAsFile();
        File mods = new File(run, "mods");
        try {
            Files.createDirectories(mods.toPath());
        } catch (IOException e) {
            throw new IllegalStateException("could not create " + mods, e);
        }
        // The mods folder is this task's: what an earlier run left (an older file name) goes.
        getFiles()
                .delete(
                        d ->
                                d.delete(
                                        (Object[])
                                                mods.listFiles(
                                                        f -> f.getName().endsWith(".steinmod"))));
        getFiles()
                .copy(
                        c -> {
                            c.from(getModFile());
                            if (getModsDir().isPresent()) {
                                c.from(getModsDir(), s -> s.include("*.steinmod"));
                            }
                            c.into(mods);
                        });
        setWorkingDir(run);
        getLogger().lifecycle("Stein: running the game in " + run);
        super.exec();
    }
}
