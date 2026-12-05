/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Breno Xavier
 *
 * Part of the Stein SDK, licensed under the MIT License (see LICENSE).
 */

package dev.xavier.stein.gradle;

import org.gradle.api.DefaultTask;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.TaskAction;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * {@code genIntellijRuns} and {@code genEclipseRuns}: run configurations for the IDE — one that
 * runs {@code runClient} through Gradle (debugging it from the IDE attaches the debugger to the
 * game), and one that attaches to {@code debugClient} on port 5005.
 *
 * <p>IntelliJ IDEA: .idea/runConfigurations in the root project. Eclipse (Buildship): .launch files
 * in the project folder.
 */
public abstract class SteinIdeRuns extends DefaultTask {

    /** "intellij" or "eclipse". */
    @Input
    public abstract Property<String> getIde();

    /** The Gradle project's name (Eclipse's project name with Buildship). */
    @Input
    public abstract Property<String> getProjectName();

    /** The project folder, relative to the root project's (empty for the root). */
    @Input
    public abstract Property<String> getProjectPath();

    @Internal
    public abstract DirectoryProperty getRootDir();

    @Internal
    public abstract DirectoryProperty getProjectDir();

    public SteinIdeRuns() {
        setGroup("stein");
        getOutputs().upToDateWhen(t -> false);
    }

    @TaskAction
    public void write() throws IOException {
        if (getIde().get().equals("eclipse")) {
            eclipse();
        } else {
            intellij();
        }
    }

    private void intellij() throws IOException {
        Path dir = getRootDir().get().getAsFile().toPath().resolve(".idea/runConfigurations");
        String name = getProjectName().get();
        String path =
                "$PROJECT_DIR$"
                        + (getProjectPath().get().isEmpty() ? "" : "/" + getProjectPath().get());
        String gradle =
                """
                <component name="ProjectRunConfigurationManager">
                  <configuration default="false" name="%s: runClient" type="GradleRunConfiguration" factoryName="Gradle">
                    <ExternalSystemSettings>
                      <option name="executionName" />
                      <option name="externalProjectPath" value="%s" />
                      <option name="externalSystemIdString" value="GRADLE" />
                      <option name="scriptParameters" value="" />
                      <option name="taskDescriptions">
                        <list />
                      </option>
                      <option name="taskNames">
                        <list>
                          <option value="runClient" />
                        </list>
                      </option>
                      <option name="vmOptions" />
                    </ExternalSystemSettings>
                    <ExternalSystemDebugServerProcess>false</ExternalSystemDebugServerProcess>
                    <ExternalSystemReattachDebugProcess>true</ExternalSystemReattachDebugProcess>
                    <DebugAllEnabled>false</DebugAllEnabled>
                    <RunAsTest>false</RunAsTest>
                    <method v="2" />
                  </configuration>
                </component>
                """
                        .formatted(xml(name), xml(path));
        String remote =
                """
                <component name="ProjectRunConfigurationManager">
                  <configuration default="false" name="%s: attach to debugClient" type="Remote">
                    <option name="USE_SOCKET_TRANSPORT" value="true" />
                    <option name="SERVER_MODE" value="false" />
                    <option name="SHMEM_ADDRESS" />
                    <option name="HOST" value="localhost" />
                    <option name="PORT" value="5005" />
                    <option name="AUTO_RESTART" value="false" />
                    <method v="2" />
                  </configuration>
                </component>
                """
                        .formatted(xml(name));
        String file = name.replaceAll("[^A-Za-z0-9]", "_");
        write(dir.resolve(file + "_runClient.xml"), gradle);
        write(dir.resolve(file + "_attach.xml"), remote);
        getLogger().lifecycle("IntelliJ IDEA run configurations in " + dir);
    }

    private void eclipse() throws IOException {
        Path dir = getProjectDir().get().getAsFile().toPath();
        String name = getProjectName().get();
        String gradle =
                """
                <?xml version="1.0" encoding="UTF-8" standalone="no"?>
                <launchConfiguration type="org.eclipse.buildship.core.launch.runconfiguration">
                <listAttribute key="arguments"/>
                <booleanAttribute key="build_scans_enabled" value="false"/>
                <stringAttribute key="gradle_distribution" value="GRADLE_DISTRIBUTION(WRAPPER)"/>
                <listAttribute key="jvm_arguments"/>
                <booleanAttribute key="offline_mode" value="false"/>
                <booleanAttribute key="override_workspace_settings" value="false"/>
                <booleanAttribute key="show_console_view" value="true"/>
                <booleanAttribute key="show_execution_view" value="true"/>
                <listAttribute key="tasks">
                <listEntry value="runClient"/>
                </listAttribute>
                <stringAttribute key="working_dir" value="${workspace_loc:/%s}"/>
                </launchConfiguration>
                """
                        .formatted(xml(name));
        String remote =
                """
                <?xml version="1.0" encoding="UTF-8" standalone="no"?>
                <launchConfiguration type="org.eclipse.jdt.launching.remoteJavaApplication">
                <booleanAttribute key="org.eclipse.jdt.launching.ALLOW_TERMINATE" value="true"/>
                <mapAttribute key="org.eclipse.jdt.launching.CONNECT_MAP">
                <mapEntry key="hostname" value="localhost"/>
                <mapEntry key="port" value="5005"/>
                </mapAttribute>
                <stringAttribute key="org.eclipse.jdt.launching.PROJECT_ATTR" value="%s"/>
                <stringAttribute key="org.eclipse.jdt.launching.VM_CONNECTOR_ID" value="org.eclipse.jdt.launching.socketAttachConnector"/>
                </launchConfiguration>
                """
                        .formatted(xml(name));
        write(dir.resolve(name + " runClient.launch"), gradle);
        write(dir.resolve(name + " attach to debugClient.launch"), remote);
        getLogger().lifecycle("Eclipse launch configurations in " + dir);
    }

    private static void write(Path file, String text) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, text, StandardCharsets.UTF_8);
    }

    private static String xml(String s) {
        return s.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;");
    }
}
