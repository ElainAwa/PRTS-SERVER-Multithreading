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
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;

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
        Files.createDirectories(output.getParent());
        try (JarFile jar = new JarFile(input.toFile()); JarOutputStream out = new JarOutputStream(Files.newOutputStream(output))) {
            var entries = jar.entries();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                JarEntry copy = new JarEntry(entry.getName());
                out.putNextEntry(copy);
                try (InputStream in = jar.getInputStream(entry)) {
                    byte[] bytes = in.readAllBytes();
                    if (entry.getName().endsWith(".class")) {
                        bytes = rewrite(bytes);
                    }
                    out.write(bytes);
                }
                out.closeEntry();
            }
        }
    }

    private static byte[] rewrite(byte[] bytes) {
        ClassReader reader = new ClassReader(bytes);
        ClassWriter writer = new ClassWriter(0);
        reader.accept(new Rewriter(writer), 0);
        return writer.toByteArray();
    }

    private static final class Rewriter extends ClassVisitor {

        private String name;

        private Rewriter(ClassVisitor visitor) {
            super(Opcodes.ASM9, visitor);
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
    }
}
