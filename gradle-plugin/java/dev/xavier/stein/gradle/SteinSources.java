/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Breno Xavier
 *
 * Part of the Stein SDK, licensed under the MIT License (see LICENSE).
 */

package dev.xavier.stein.gradle;

import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.TaskAction;

import java.util.ArrayList;
import java.util.List;

/**
 * {@code genSources}: "java -jar stein-sdk.jar sources" — the game with readable names decompiled
 * (Vineflower) for reading in the IDE, next to the jar the mod compiles against as its
 * -sources.jar. Stays in the SDK's working folder on this machine; never goes into a .steinmod.
 * Re-import the Gradle project afterwards so the IDE picks the sources up.
 */
public abstract class SteinSources extends SdkTask {

    /** Decompile again even when the sources are newer than the game jar (-Pstein.force=true). */
    @Input
    public abstract Property<Boolean> getForce();

    public SteinSources() {
        setGroup("stein");
        setDescription(
                "Decompiles the game with readable names for reading in the IDE (local only).");
        getOutputs().upToDateWhen(t -> false);
    }

    @TaskAction
    public void sources() {
        List<String> args = new ArrayList<>(List.of("sources"));
        if (getForce().getOrElse(false)) {
            args.add("--force");
        }
        sdk(args);
    }
}
