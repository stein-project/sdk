/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Breno Xavier
 *
 * Part of the Stein SDK, licensed under the MIT License (see LICENSE).
 */

package dev.xavier.stein.sdk;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;

import java.util.ArrayList;
import java.util.List;

/**
 * One compiled mixin class, as the build reads it (readable names): its targets and the members
 * whose names refer to the game — {@code @Shadow}, {@code @Overwrite}, accessors, invokers and the
 * injectors with their {@code method} selectors and {@code @At} targets.
 *
 * <p>Read with the ASM tree, before any renaming: Mixin's annotations are kept in the class file
 * (retention CLASS), so what the mod wrote is all here.
 */
final class MixinClass {

    static final String MIXIN = "Lorg/spongepowered/asm/mixin/Mixin;";
    static final String SHADOW = "Lorg/spongepowered/asm/mixin/Shadow;";
    static final String OVERWRITE = "Lorg/spongepowered/asm/mixin/Overwrite;";
    static final String ACCESSOR = "Lorg/spongepowered/asm/mixin/gen/Accessor;";
    static final String INVOKER = "Lorg/spongepowered/asm/mixin/gen/Invoker;";
    static final String AT = "Lorg/spongepowered/asm/mixin/injection/At;";
    static final String DESC = "Lorg/spongepowered/asm/mixin/injection/Desc;";
    static final String DEFINITION = "Lcom/llamalad7/mixinextras/expression/Definition;";
    private static final String INJECTION = "Lorg/spongepowered/asm/mixin/injection/";
    private static final String EXTRAS = "Lcom/llamalad7/mixinextras/";

    /** Internal name of the mixin class. */
    final String name;

    /** Targets as class literals ({@code @Mixin(GuiIngame.class)}), internal names. */
    final List<String> targets = new ArrayList<>();

    /** Targets written as text ({@code @Mixin(targets = "...")}), as written. */
    final List<String> targetStrings = new ArrayList<>();

    final boolean isInterface;

    /** Fields and methods that stand for a member of the target ({@code @Shadow}...). */
    final List<Member> members = new ArrayList<>();

    /** Methods with an injector annotation (or accessor/invoker), with their annotation. */
    final List<Annotated> annotated = new ArrayList<>();

    private MixinClass(String name, boolean isInterface) {
        this.name = name;
        this.isInterface = isInterface;
    }

    /** A field or method of the mixin that names a member of the target. */
    record Member(
            boolean field, String name, String desc, String kind, String prefix, boolean remap) {}

    /** A method with an annotation whose strings name the game: injector, accessor, invoker. */
    record Annotated(String method, String desc, AnnotationNode annotation) {}

    /** The mixin of these class bytes, or null if it is not one. */
    static MixinClass read(byte[] bytes) {
        ClassNode cn = new ClassNode();
        new ClassReader(bytes)
                .accept(
                        cn,
                        ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        AnnotationNode mixin = find(cn.invisibleAnnotations, cn.visibleAnnotations, MIXIN);
        if (mixin == null) {
            return null;
        }
        MixinClass mc = new MixinClass(cn.name, (cn.access & Opcodes.ACC_INTERFACE) != 0);
        for (Object t : list(value(mixin, "value"))) {
            mc.targets.add(((Type) t).getInternalName());
        }
        for (Object t : list(value(mixin, "targets"))) {
            mc.targetStrings.add((String) t);
        }
        for (FieldNode f : cn.fields) {
            AnnotationNode shadow = find(f.invisibleAnnotations, f.visibleAnnotations, SHADOW);
            if (shadow != null) {
                mc.members.add(
                        new Member(
                                true,
                                f.name,
                                f.desc,
                                "@Shadow",
                                text(shadow, "prefix", "shadow$"),
                                flag(shadow, "remap", true)));
            }
        }
        for (MethodNode m : cn.methods) {
            readMethod(mc, m);
        }
        return mc;
    }

    private static void readMethod(MixinClass mc, MethodNode m) {
        List<AnnotationNode> all = new ArrayList<>();
        if (m.invisibleAnnotations != null) {
            all.addAll(m.invisibleAnnotations);
        }
        if (m.visibleAnnotations != null) {
            all.addAll(m.visibleAnnotations);
        }
        for (AnnotationNode a : all) {
            switch (a.desc) {
                case SHADOW ->
                        mc.members.add(
                                new Member(
                                        false,
                                        m.name,
                                        m.desc,
                                        "@Shadow",
                                        text(a, "prefix", "shadow$"),
                                        flag(a, "remap", true)));
                case OVERWRITE ->
                        mc.members.add(
                                new Member(
                                        false,
                                        m.name,
                                        m.desc,
                                        "@Overwrite",
                                        "",
                                        flag(a, "remap", true)));
                case ACCESSOR, INVOKER -> mc.annotated.add(new Annotated(m.name, m.desc, a));
                default -> {
                    if (a.desc.startsWith(INJECTION) || a.desc.startsWith(EXTRAS)) {
                        mc.annotated.add(new Annotated(m.name, m.desc, a));
                    }
                }
            }
        }
    }

    /** The simple name with its package in dots, for messages. */
    String readable() {
        return name.replace('/', '.');
    }

    // ---- annotation values ----

    static AnnotationNode find(List<AnnotationNode> a, List<AnnotationNode> b, String desc) {
        for (List<AnnotationNode> l : List.of(orEmpty(a), orEmpty(b))) {
            for (AnnotationNode n : l) {
                if (n.desc.equals(desc)) {
                    return n;
                }
            }
        }
        return null;
    }

    private static List<AnnotationNode> orEmpty(List<AnnotationNode> l) {
        return l == null ? List.of() : l;
    }

    /** The value of an attribute, or null (attributes left at their default are not written). */
    static Object value(AnnotationNode a, String key) {
        if (a.values == null) {
            return null;
        }
        for (int i = 0; i + 1 < a.values.size(); i += 2) {
            if (key.equals(a.values.get(i))) {
                return a.values.get(i + 1);
            }
        }
        return null;
    }

    /** An array attribute (or a single value) as a list; absent is empty. */
    static List<?> list(Object v) {
        if (v == null) {
            return List.of();
        }
        return v instanceof List<?> l ? l : List.of(v);
    }

    static String text(AnnotationNode a, String key, String fallback) {
        Object v = value(a, key);
        return v instanceof String s ? s : fallback;
    }

    static boolean flag(AnnotationNode a, String key, boolean fallback) {
        Object v = value(a, key);
        return v instanceof Boolean b ? b : fallback;
    }
}
