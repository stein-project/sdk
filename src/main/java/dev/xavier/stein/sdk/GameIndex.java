/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Breno Xavier
 *
 * Part of the Stein SDK, licensed under the MIT License (see LICENSE).
 */

package dev.xavier.stein.sdk;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * The members each class of the game declares, with readable names: what a mixin's selectors are
 * checked against. Fields as "name:desc", methods as "name" + desc, in class-file order.
 */
final class GameIndex {

    private final Map<String, Set<String>> fields = new HashMap<>();
    private final Map<String, Set<String>> methods = new HashMap<>();

    /** Reads every class of the jar (the game with readable names). */
    static GameIndex of(Path jar) throws IOException {
        GameIndex index = new GameIndex();
        try (JarFile j = new JarFile(jar.toFile())) {
            for (JarEntry e : j.stream().toList()) {
                if (e.getName().endsWith(".class")) {
                    try (InputStream in = j.getInputStream(e)) {
                        index.add(in.readAllBytes());
                    }
                }
            }
        }
        return index;
    }

    private void add(byte[] bytes) {
        ClassReader r = new ClassReader(bytes);
        Set<String> f = new LinkedHashSet<>();
        Set<String> m = new LinkedHashSet<>();
        r.accept(
                new ClassVisitor(Opcodes.ASM9) {
                    @Override
                    public FieldVisitor visitField(
                            int access, String name, String desc, String sig, Object value) {
                        f.add(name + ":" + desc);
                        return null;
                    }

                    @Override
                    public MethodVisitor visitMethod(
                            int access, String name, String desc, String sig, String[] ex) {
                        m.add(name + desc);
                        return null;
                    }
                },
                ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        fields.put(r.getClassName(), f);
        methods.put(r.getClassName(), m);
    }

    /** Whether the game has this class. */
    boolean has(String cls) {
        return methods.containsKey(cls);
    }

    /** Fields the class declares ("name:desc"); empty for a class outside the game. */
    Set<String> fields(String cls) {
        return fields.getOrDefault(cls, Set.of());
    }

    /** Methods the class declares ("name(desc)ret"); empty for a class outside the game. */
    Set<String> methods(String cls) {
        return methods.getOrDefault(cls, Set.of());
    }
}
