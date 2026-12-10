package io.izzel.arclight.gradle;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;
import java.util.stream.Stream;

/**
 * Adjusts three Spigot classes so paper-only sources can compile against them.
 * The patched jar is a compile input. The runtime jar is unchanged.
 */
public final class PatchPaperCompileJar {

    private static final String OWNER = "io/papermc/paper/plugin/lifecycle/event/LifecycleEventOwner";
    private static final String UPDATE = "()Ljava/util/concurrent/CompletableFuture<+Lorg/bukkit/profile/PlayerProfile;>;";

    private PatchPaperCompileJar() {
    }

    public static void patch(Path input, Path output) throws IOException {
        patch(input, output, null);
    }

    public static void patch(Path input, Path output, Path nestRoot) throws IOException {
        Map<String, List<Nested>> nested = readNested(nestRoot);
        Files.createDirectories(output.getParent());
        Set<String> written = new HashSet<>();
        try (JarFile jar = new JarFile(input.toFile()); JarOutputStream out = new JarOutputStream(Files.newOutputStream(output))) {
            var entries = jar.entries();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                written.add(entry.getName());
                JarEntry copy = new JarEntry(entry.getName());
                out.putNextEntry(copy);
                try (InputStream in = jar.getInputStream(entry)) {
                    byte[] bytes = in.readAllBytes();
                    if (entry.getName().endsWith(".class")) {
                        String internal = entry.getName().substring(0, entry.getName().length() - 6);
                        bytes = rewrite(bytes, nested.get(internal));
                    }
                    out.write(bytes);
                }
                out.closeEntry();
            }
            for (List<Nested> group : nested.values()) {
                for (Nested item : group) {
                    if (!written.add(item.entry)) {
                        continue;
                    }
                    out.putNextEntry(new JarEntry(item.entry));
                    out.write(item.bytes);
                    out.closeEntry();
                }
            }
        }
    }

    private static Map<String, List<Nested>> readNested(Path nestRoot) throws IOException {
        Map<String, List<Nested>> nested = new HashMap<>();
        if (nestRoot == null || !Files.isDirectory(nestRoot)) {
            return nested;
        }
        try (Stream<Path> walk = Files.walk(nestRoot)) {
            List<Path> files = walk.filter(path -> path.getFileName().toString().contains("$")
                    && path.getFileName().toString().endsWith(".class")).toList();
            for (Path path : files) {
                byte[] bytes = Files.readAllBytes(path);
                String entry = nestRoot.relativize(path).toString().replace('\\', '/');
                ClassReader reader = new ClassReader(bytes);
                String name = reader.getClassName();
                int dollar = name.lastIndexOf('$');
                if (dollar < 0) {
                    continue;
                }
                Nested item = new Nested(entry, bytes, name, name.substring(0, dollar), name.substring(dollar + 1),
                        reader.getAccess());
                nested.computeIfAbsent(item.outer, key -> new ArrayList<>()).add(item);
            }
        }
        return nested;
    }

    private static byte[] rewrite(byte[] bytes, List<Nested> extras) {
        ClassReader reader = new ClassReader(bytes);
        ClassWriter writer = new ClassWriter(0);
        reader.accept(new Rewriter(writer, extras), 0);
        return writer.toByteArray();
    }

    private record Nested(String entry, byte[] bytes, String name, String outer, String inner, int access) {
    }

    private static final class Rewriter extends ClassVisitor {

        private final List<Nested> extras;
        private final Set<String> inners = new HashSet<>();
        private String name;

        private Rewriter(ClassVisitor visitor, List<Nested> extras) {
            super(Opcodes.ASM9, visitor);
            this.extras = extras;
        }

        @Override
        public void visit(int version, int access, String name, String signature, String superName, String[] interfaces) {
            this.name = name;
            if ("org/bukkit/plugin/Plugin".equals(name)) {
                List<String> list = new ArrayList<>(Arrays.asList(interfaces == null ? new String[0] : interfaces));
                if (!list.contains(OWNER)) {
                    list.add(OWNER);
                }
                interfaces = list.toArray(String[]::new);
                if (signature != null && !signature.contains(OWNER)) {
                    signature = signature + "L" + OWNER + ";";
                }
            } else if ("org/bukkit/plugin/java/PluginClassLoader".equals(name)) {
                access |= Opcodes.ACC_PUBLIC;
            }
            super.visit(version, access, name, signature, superName, interfaces);
        }

        @Override
        public MethodVisitor visitMethod(int access, String method, String descriptor, String signature, String[] exceptions) {
            if ("org/bukkit/profile/PlayerProfile".equals(name) && "update".equals(method)
                    && "()Ljava/util/concurrent/CompletableFuture;".equals(descriptor)) {
                signature = UPDATE;
            }
            if ("org/bukkit/event/player/PlayerEvent".equals(name) && "<init>".equals(method)
                    && "(Lorg/bukkit/entity/Player;Z)V".equals(descriptor)) {
                access = (access & ~(Opcodes.ACC_PRIVATE | Opcodes.ACC_PROTECTED)) | Opcodes.ACC_PUBLIC;
            }
            return super.visitMethod(access, method, descriptor, signature, exceptions);
        }

        @Override
        public void visitInnerClass(String inner, String outer, String simple, int access) {
            inners.add(inner);
            super.visitInnerClass(inner, outer, simple, access);
        }

        @Override
        public void visitEnd() {
            if (extras != null) {
                for (Nested extra : extras) {
                    if (inners.add(extra.name)) {
                        super.visitInnerClass(extra.name, extra.outer, extra.inner, extra.access);
                    }
                }
            }
            super.visitEnd();
        }
    }
}
