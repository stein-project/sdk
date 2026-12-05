/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Breno Xavier
 *
 * Part of the Stein SDK, licensed under the MIT License (see LICENSE).
 */

package dev.xavier.stein.gradle;

import org.gradle.api.Project;
import org.gradle.plugins.ide.eclipse.model.Classpath;
import org.gradle.plugins.ide.eclipse.model.ClasspathEntry;
import org.gradle.plugins.ide.eclipse.model.EclipseModel;
import org.gradle.plugins.ide.eclipse.model.Library;

import java.io.File;

/**
 * With the {@code eclipse} plugin applied, every library the mod compiles against that has a
 * &lt;jar&gt;-sources.jar next to it (the game after genSources, the Loader API, Mixin) gets it as
 * its source attachment. IntelliJ IDEA finds those on its own.
 */
final class EclipseSources {

    private EclipseSources() {}

    static void configure(Project project) {
        project.getPluginManager()
                .withPlugin(
                        "eclipse",
                        p -> {
                            EclipseModel eclipse =
                                    project.getExtensions().getByType(EclipseModel.class);
                            eclipse.getClasspath()
                                    .getFile()
                                    .whenMerged(
                                            cp -> {
                                                for (ClasspathEntry e :
                                                        ((Classpath) cp).getEntries()) {
                                                    attach((Classpath) cp, e);
                                                }
                                            });
                        });
    }

    private static void attach(Classpath cp, ClasspathEntry entry) {
        if (!(entry instanceof Library lib) || lib.getSourcePath() != null) {
            return;
        }
        String path = lib.getPath();
        if (!path.endsWith(".jar")) {
            return;
        }
        File sources = new File(path.substring(0, path.length() - 4) + "-sources.jar");
        if (sources.isFile()) {
            lib.setSourcePath(cp.fileReference(sources));
        }
    }
}
