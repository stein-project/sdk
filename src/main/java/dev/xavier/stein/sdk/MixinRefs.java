/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Breno Xavier
 *
 * Part of the Stein SDK, licensed under the MIT License (see LICENSE).
 */

package dev.xavier.stein.sdk;

import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.commons.Remapper;
import org.objectweb.asm.tree.AnnotationNode;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Takes the game names a mixin writes as text to the game's obfuscated names, checking each one.
 *
 * <p>Two outputs, because Mixin reads names in two ways:
 *
 * <ul>
 *   <li>the <b>refmap</b> ({@link #refmap}): the strings in annotations ({@code method =
 *       "showCrosshair"}, {@code @At(target = "...")}, accessor names, {@code targets}), mapped to
 *       the obfuscated names, per mixin class, in Mixin's own refmap format;
 *   <li><b>renames</b> ({@link #remapper}): {@code @Shadow} and {@code @Overwrite} members are
 *       matched by their own name and descriptor, so they (and every use of them inside the mixin)
 *       get the game's name in the bytecode, like the rest of the mod.
 * </ul>
 *
 * <p>Any name that the game does not have is an error with the name as the mod wrote it: a typo
 * shows up at build time, not as a mixin that silently does nothing in the game.
 */
final class MixinRefs {

    /** Accessor and invoker method names: Mixin infers the target from them. */
    private static final Pattern ACCESSOR_NAME =
            Pattern.compile("^(get|is|set|call|invoke|new|create)(([A-Z])(.*?))(_\\$md.*)?$");

    private final GameIndex game;
    private final Mappings map;
    private final Mappings.Hierarchy named;
    private final Remapper toObf;

    /** Mixin class -&gt; (string as written -&gt; obfuscated). */
    final Map<String, Map<String, String>> refmap = new TreeMap<>();

    /** "mixinClass.name:desc" (fields) or "mixinClass.name(desc)" (methods) -&gt; game name. */
    private final Map<String, String> renames = new HashMap<>();

    final List<String> errors = new ArrayList<>();
    final List<String> warnings = new ArrayList<>();

    MixinRefs(GameIndex game, Mappings map, Mappings.Hierarchy named, Remapper toObf) {
        this.game = game;
        this.map = map;
        this.named = named;
        this.toObf = toObf;
    }

    /** Checks one mixin class and adds its names to the refmap and the renames. */
    void add(MixinClass mc) {
        if (mc.targets.isEmpty() && mc.targetStrings.isEmpty()) {
            error(mc, "@Mixin", "", "names no target class");
            return;
        }
        List<String> targets = targets(mc);
        if (targets.isEmpty()) {
            return; // every target refused, with its own error
        }
        for (MixinClass.Member m : mc.members) {
            member(mc, targets, m);
        }
        for (MixinClass.Annotated a : mc.annotated) {
            annotated(mc, targets, a);
        }
    }

    /** The remapper of the mod's classes with the renames of shadows and overwrites in front. */
    Remapper remapper(Remapper base) {
        return new Remapper(Opcodes.ASM9) {
            @Override
            public String map(String internalName) {
                return base.map(internalName);
            }

            @Override
            public String mapFieldName(String owner, String name, String desc) {
                String r = renames.get(owner + "." + name + ":" + desc);
                return r != null ? r : base.mapFieldName(owner, name, desc);
            }

            @Override
            public String mapMethodName(String owner, String name, String desc) {
                String r = renames.get(owner + "." + name + desc);
                return r != null ? r : base.mapMethodName(owner, name, desc);
            }

            @Override
            public String mapInvokeDynamicMethodName(
                    String name, String desc, Handle bsm, Object... args) {
                return base.mapInvokeDynamicMethodName(name, desc, bsm, args);
            }
        };
    }

    // ---- targets ----

    /** Every target class, internal names; checks Stein's own classes and the JDK are not one. */
    private List<String> targets(MixinClass mc) {
        List<String> out = new ArrayList<>();
        List<String> all = new ArrayList<>(mc.targets);
        for (String s : mc.targetStrings) {
            String internal = s.replace('.', '/');
            all.add(internal);
            if (game.has(internal)) {
                String obf = obfClass(internal);
                put(mc, s, s.contains("/") ? obf : obf.replace('/', '.'));
            }
        }
        for (String t : all) {
            if (t.startsWith("dev/xavier/stein/")) {
                error(
                        mc,
                        "@Mixin",
                        t.replace('/', '.'),
                        "mixins into Stein's own classes (dev.xavier.stein.*) are not allowed;"
                                + " use the Loader's events for what Stein does");
            } else if (t.startsWith("java/") || t.startsWith("javax/")) {
                error(mc, "@Mixin", t.replace('/', '.'), "Java's own classes cannot be targets");
            } else {
                if (!game.has(t)) {
                    warnings.add(
                            mc.readable()
                                    + ": target "
                                    + t.replace('/', '.')
                                    + " is not a Minecraft "
                                    + Sdk.MC_VERSION
                                    + " class, so its names are not checked");
                }
                out.add(t);
            }
        }
        return out;
    }

    private String obfClass(String cls) {
        String o = map.obf(cls);
        return o != null ? o : cls;
    }

    // ---- @Shadow and @Overwrite ----

    private void member(MixinClass mc, List<String> targets, MixinClass.Member m) {
        if (!m.remap()) {
            return;
        }
        String real =
                !m.prefix().isEmpty() && m.name().startsWith(m.prefix())
                        ? m.name().substring(m.prefix().length())
                        : m.name();
        String what = m.kind() + (m.field() ? " field " : " method ") + real;
        if (targets.size() > 1) {
            error(
                    mc,
                    m.kind(),
                    real,
                    "a mixin with more than one target cannot have "
                            + m.kind()
                            + " members (their game names differ per class); use one mixin per"
                            + " target or remap = false");
            return;
        }
        String target = targets.get(0);
        if (!game.has(target)) {
            return;
        }
        String key = m.field() ? real + ":" + m.desc() : real + m.desc();
        for (String c : named.chain(target)) {
            Set<String> declared = m.field() ? game.fields(c) : game.methods(c);
            if (declared.contains(key)) {
                String obf =
                        m.field()
                                ? toObf.mapFieldName(target, real, m.desc())
                                : toObf.mapMethodName(target, real, m.desc());
                String renamed = m.name().equals(real) ? obf : m.prefix() + obf;
                renames.put(mc.name + "." + m.name() + (m.field() ? ":" : "") + m.desc(), renamed);
                return;
            }
        }
        error(mc, what, "", notFound(target, real, m.desc(), m.field()));
    }

    // ---- injectors, accessors, invokers ----

    private void annotated(MixinClass mc, List<String> targets, MixinClass.Annotated a) {
        AnnotationNode ann = a.annotation();
        String what = "@" + simple(ann.desc);
        switch (ann.desc) {
            case MixinClass.ACCESSOR -> accessor(mc, targets, a, true);
            case MixinClass.INVOKER -> accessor(mc, targets, a, false);
            case MixinClass.DEFINITION -> definition(mc, ann);
            default -> {
                boolean remap = MixinClass.flag(ann, "remap", true);
                if (remap) {
                    for (Object s : MixinClass.list(MixinClass.value(ann, "method"))) {
                        if (s instanceof String sel) {
                            selector(mc, targets, sel, what + " method");
                        }
                    }
                }
                nested(mc, ann.values, remap);
            }
        }
    }

    /** The {@code @At}, {@code @Definition} and {@code @Desc} inside an annotation's values. */
    private void nested(MixinClass mc, List<Object> values, boolean remap) {
        if (values == null) {
            return;
        }
        for (Object v : values) {
            if (v instanceof AnnotationNode n) {
                if (n.desc.equals(MixinClass.AT)) {
                    boolean r = MixinClass.flag(n, "remap", remap);
                    String target = MixinClass.text(n, "target", "");
                    if (r && !target.isEmpty()) {
                        ref(mc, target, "@At target");
                    }
                    nested(mc, n.values, r);
                } else if (n.desc.equals(MixinClass.DEFINITION)) {
                    definition(mc, n);
                } else if (n.desc.equals(MixinClass.DESC)) {
                    warnings.add(
                            mc.readable()
                                    + ": @Desc is not translated to the game's names; write the"
                                    + " target as text instead");
                } else {
                    nested(mc, n.values, remap);
                }
            } else if (v instanceof List<?> l) {
                nested(mc, new ArrayList<>(l), remap);
            }
        }
    }

    private void definition(MixinClass mc, AnnotationNode d) {
        if (!MixinClass.flag(d, "remap", true)) {
            return;
        }
        for (String key : List.of("method", "field")) {
            for (Object s : MixinClass.list(MixinClass.value(d, key))) {
                if (s instanceof String ref) {
                    ref(mc, ref, "@Definition " + key);
                }
            }
        }
    }

    private void accessor(
            MixinClass mc, List<String> targets, MixinClass.Annotated a, boolean field) {
        AnnotationNode ann = a.annotation();
        if (!MixinClass.flag(ann, "remap", true)) {
            return;
        }
        String what = (field ? "@Accessor " : "@Invoker ") + a.method();
        String written = MixinClass.text(ann, "value", "");
        String key = written;
        if (key.isEmpty()) {
            Matcher m = ACCESSOR_NAME.matcher(a.method());
            if (!m.matches()) {
                error(mc, what, "", "cannot tell the target from the method name; name it");
                return;
            }
            String part = m.group(2);
            boolean upper = part.toUpperCase(Locale.ROOT).equals(part);
            key = (upper ? m.group(3) : m.group(3).toLowerCase(Locale.ROOT)) + m.group(4);
            if (!field && (m.group(1).equals("new") || m.group(1).equals("create"))) {
                return; // a constructor: nothing to translate
            }
        }
        String name = key.contains(":") ? key.substring(0, key.indexOf(':')) : key;
        if (name.equals("<init>")) {
            return;
        }
        Type desc = Type.getMethodType(a.desc());
        String memberDesc =
                field
                        ? (desc.getReturnType() == Type.VOID_TYPE
                                        ? desc.getArgumentTypes()[0]
                                        : desc.getReturnType())
                                .getDescriptor()
                        : a.desc();
        String value = null;
        for (String t : targets) {
            if (!game.has(t)) {
                continue;
            }
            Set<String> declared = field ? game.fields(t) : game.methods(t);
            if (!declared.contains(field ? name + ":" + memberDesc : name + memberDesc)) {
                error(mc, what, key, notFound(t, name, memberDesc, field));
                return;
            }
            String v =
                    field
                            ? toObf.mapFieldName(t, name, memberDesc)
                                    + ":"
                                    + toObf.mapDesc(memberDesc)
                            : toObf.mapMethodName(t, name, memberDesc)
                                    + toObf.mapMethodDesc(memberDesc);
            if (value != null && !value.equals(v)) {
                error(mc, what, key, "the targets have different game names for it");
                return;
            }
            value = v;
        }
        if (value != null) {
            put(mc, key, value);
        }
    }

    // ---- selectors ----

    /** A selector or reference split as Mixin splits it: owner, name, quantifier, descriptor. */
    record Sel(String owner, String name, String quant, String desc, boolean field) {
        static Sel parse(String text) {
            String s = text.replaceAll("\\s", "");
            String desc = null;
            boolean field = false;
            int paren = s.indexOf('(');
            int colon = s.indexOf(':');
            if (paren >= 0) {
                desc = s.substring(paren);
                s = s.substring(0, paren);
            } else if (colon >= 0) {
                desc = s.substring(colon + 1);
                s = s.substring(0, colon);
                field = true;
            }
            String owner = null;
            int semi = s.indexOf(';');
            if (s.startsWith("L") && semi > 0) {
                owner = s.substring(1, semi);
                s = s.substring(semi + 1);
            } else if (s.lastIndexOf('.') >= 0) {
                owner = s.substring(0, s.lastIndexOf('.')).replace('.', '/');
                s = s.substring(s.lastIndexOf('.') + 1);
            }
            String quant = "";
            if (s.endsWith("*") || s.endsWith("+")) {
                quant = s.substring(s.length() - 1);
                s = s.substring(0, s.length() - 1);
            } else if (s.endsWith("}") && s.contains("{")) {
                quant = s.substring(s.indexOf('{'));
                s = s.substring(0, s.indexOf('{'));
            }
            return new Sel(owner, s, quant, desc, field);
        }
    }

    /** Whether Mixin reads the text as something other than a plain selector. */
    private boolean special(MixinClass mc, String s, String what) {
        if (s.endsWith("/") || s.startsWith("@") || s.contains("->")) {
            warnings.add(
                    mc.readable()
                            + ": "
                            + what
                            + " \""
                            + s
                            + "\" is a pattern; it is not translated to the game's names");
            return true;
        }
        return false;
    }

    /** An injector's {@code method}: a method declared by the target class. */
    private void selector(MixinClass mc, List<String> targets, String s, String what) {
        if (special(mc, s, what)) {
            return;
        }
        Sel sel = Sel.parse(s);
        if (sel.name().isEmpty() || sel.field()) {
            return;
        }
        List<String> classes = sel.owner() != null ? List.of(sel.owner()) : targets;
        Set<String> values = new LinkedHashSet<>();
        for (String c : classes) {
            if (!game.has(c)) {
                continue;
            }
            List<String> found = new ArrayList<>();
            for (String m : game.methods(c)) {
                String n = m.substring(0, m.indexOf('('));
                if (n.equals(sel.name()) && (sel.desc() == null || m.endsWith(sel.desc()))) {
                    found.add(m.substring(n.length()));
                }
            }
            String v = obfMethod(mc, c, sel, found, s, what, classes.size() == 1);
            if (v == null) {
                return;
            }
            values.add(v);
        }
        if (values.size() > 1) {
            error(
                    mc,
                    what,
                    s,
                    "the targets have different game names for it; use one mixin per target");
        } else if (values.size() == 1) {
            put(mc, s, values.iterator().next());
        }
    }

    /** The obfuscated selector of a method found in {@code c}; null after an error. */
    private String obfMethod(
            MixinClass mc,
            String c,
            Sel sel,
            List<String> found,
            String s,
            String what,
            boolean withOwner) {
        if (found.isEmpty()) {
            error(mc, what, s, notFound(c, sel.name(), sel.desc(), false));
            return null;
        }
        if (found.size() > 1 && sel.quant().isEmpty()) {
            error(
                    mc,
                    what,
                    s,
                    readable(c)
                            + "."
                            + sel.name()
                            + " has "
                            + found.size()
                            + " overloads "
                            + found
                            + ": add the descriptor, e.g. \""
                            + sel.name()
                            + found.get(0)
                            + "\"");
            return null;
        }
        Set<String> names = new LinkedHashSet<>();
        for (String d : found) {
            names.add(
                    sel.name().startsWith("<")
                            ? sel.name()
                            : toObf.mapMethodName(c, sel.name(), d));
        }
        if (names.size() > 1) {
            error(
                    mc,
                    what,
                    s,
                    "the overloads of "
                            + sel.name()
                            + " have different game names; select each one with its descriptor");
            return null;
        }
        String desc = found.size() == 1 ? toObf.mapMethodDesc(found.get(0)) : "";
        if (!sel.quant().isEmpty() && sel.desc() == null) {
            desc = "";
        }
        return (withOwner ? "L" + obfClass(c) + ";" : "")
                + names.iterator().next()
                + sel.quant()
                + desc;
    }

    /** A full reference ({@code @At} target): a member of any class, or a class. */
    private void ref(MixinClass mc, String s, String what) {
        if (special(mc, s, what)) {
            return;
        }
        Sel sel = Sel.parse(s);
        if (sel.owner() == null) {
            if (s.startsWith("(")) {
                put(mc, s, toObf.mapMethodDesc(s)); // NEW with a constructor descriptor
            } else if (sel.name().contains("/")) {
                String cls =
                        sel.name().startsWith("L") && sel.name().endsWith(";")
                                ? sel.name().substring(1, sel.name().length() - 1)
                                : sel.name();
                if (cls.startsWith("net/minecraft/") && !game.has(cls)) {
                    error(mc, what, s, readable(cls) + " is not a Minecraft class");
                } else if (game.has(cls)) {
                    put(mc, s, s.replace(cls, obfClass(cls)));
                }
            }
            return;
        }
        String owner = sel.owner();
        if (!game.has(owner)) {
            if (owner.startsWith("net/minecraft/")) {
                error(mc, what, s, readable(owner) + " is not a Minecraft class");
                return;
            }
            if (sel.desc() != null) {
                String d =
                        sel.field() ? toObf.mapDesc(sel.desc()) : toObf.mapMethodDesc(sel.desc());
                put(
                        mc,
                        s,
                        "L"
                                + owner
                                + ";"
                                + sel.name()
                                + sel.quant()
                                + (sel.field() ? ":" : "")
                                + d);
            }
            return;
        }
        Set<String> descs = new LinkedHashSet<>();
        boolean field = sel.field() || (sel.desc() == null && hasField(owner, sel.name()));
        for (String c : named.chain(owner)) {
            for (String m : field ? game.fields(c) : game.methods(c)) {
                int cut = field ? m.indexOf(':') : m.indexOf('(');
                if (m.substring(0, cut).equals(sel.name())) {
                    String d = m.substring(field ? cut + 1 : cut);
                    if (sel.desc() == null || d.equals(sel.desc())) {
                        descs.add(d);
                    }
                }
            }
        }
        if (descs.isEmpty()) {
            error(mc, what, s, notFound(owner, sel.name(), sel.desc(), field));
            return;
        }
        if (descs.size() > 1) {
            error(
                    mc,
                    what,
                    s,
                    readable(owner)
                            + "."
                            + sel.name()
                            + " has "
                            + descs.size()
                            + " overloads "
                            + descs
                            + ": add the descriptor");
            return;
        }
        String d = descs.iterator().next();
        String obfName =
                field
                        ? toObf.mapFieldName(owner, sel.name(), d)
                        : sel.name().startsWith("<")
                                ? sel.name()
                                : toObf.mapMethodName(owner, sel.name(), d);
        put(
                mc,
                s,
                "L"
                        + obfClass(owner)
                        + ";"
                        + obfName
                        + sel.quant()
                        + (field ? ":" + toObf.mapDesc(d) : toObf.mapMethodDesc(d)));
    }

    private boolean hasField(String owner, String name) {
        for (String c : named.chain(owner)) {
            for (String f : game.fields(c)) {
                if (f.startsWith(name + ":")) {
                    return true;
                }
            }
        }
        return false;
    }

    // ---- results and messages ----

    private void put(MixinClass mc, String key, String value) {
        if (key.equals(value)) {
            return;
        }
        String before = refmap.computeIfAbsent(mc.name, k -> new TreeMap<>()).put(key, value);
        if (before != null && !before.equals(value)) {
            error(mc, "\"" + key + "\"", "", "means two different game members in this mixin");
        }
    }

    private void error(MixinClass mc, String what, String text, String why) {
        errors.add(
                mc.readable()
                        + ": "
                        + what
                        + (text.isEmpty() ? "" : " \"" + text + "\"")
                        + ": "
                        + why);
    }

    /** "GuiIngame has no method foo()Z" plus the closest names it does have. */
    private String notFound(String cls, String name, String desc, boolean field) {
        StringBuilder sb =
                new StringBuilder(readable(cls))
                        .append(" has no ")
                        .append(field ? "field " : "method ")
                        .append(name);
        if (desc != null) {
            sb.append(field ? ":" : "").append(desc);
        }
        List<String> close = new ArrayList<>();
        for (String c : named.chain(cls)) {
            for (String m : field ? game.fields(c) : game.methods(c)) {
                String n = m.substring(0, m.indexOf(field ? ':' : '('));
                if (n.equals(name) ? desc != null : close(n, name)) {
                    close.add(n + (field ? " " : "") + m.substring(n.length()));
                }
            }
        }
        if (!close.isEmpty()) {
            sb.append(" (did you mean ").append(String.join(", ", close)).append("?)");
        }
        return sb.toString();
    }

    /** Names a typo away: the same ignoring case, or at most two edits apart. */
    private static boolean close(String a, String b) {
        if (a.equalsIgnoreCase(b)) {
            return true;
        }
        if (Math.abs(a.length() - b.length()) > 2) {
            return false;
        }
        int[] prev = new int[b.length() + 1];
        int[] cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) {
            prev[j] = j;
        }
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] t = prev;
            prev = cur;
            cur = t;
        }
        return prev[b.length()] <= 2;
    }

    private static String readable(String cls) {
        return cls.replace('/', '.');
    }

    private static String simple(String desc) {
        String s = desc.substring(1, desc.length() - 1);
        return s.substring(s.lastIndexOf('/') + 1);
    }

    /** The refmap file: Mixin's format, with every mapping under "mappings". */
    String refmapJson() {
        Map<String, Object> root = new java.util.LinkedHashMap<>();
        root.put("mappings", new TreeMap<>(refmap));
        return Json.write(root);
    }

    /** The renames, for the build's own check (tests). */
    Map<String, String> renames() {
        return renames;
    }
}
