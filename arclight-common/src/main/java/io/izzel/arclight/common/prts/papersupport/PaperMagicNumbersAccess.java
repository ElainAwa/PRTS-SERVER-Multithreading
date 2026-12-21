/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import io.izzel.arclight.common.mod.util.remapper.ArclightRemapConfig;
import io.izzel.arclight.common.mod.util.remapper.ClassLoaderRemapper;
import io.izzel.arclight.common.mod.util.remapper.PluginTransformer;
import org.objectweb.asm.Handle;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodNode;

/**
 * Rewrites Paper plugin lookups of CraftMagicNumbers.INSTANCE onto the field this server actually declares.
 */
public final class PaperMagicNumbersAccess implements PluginTransformer {

    public static final PaperMagicNumbersAccess INSTANCE = new PaperMagicNumbersAccess();

    private static final String FIELD = "INSTANCE";
    private static final String PAPER_DESC = "Lorg/bukkit/UnsafeValues;";
    private static final String OWNER_SUFFIX = "/util/CraftMagicNumbers";

    private PaperMagicNumbersAccess() {
    }

    @Override
    public void handleClass(ClassNode node, ClassLoaderRemapper remapper, ArclightRemapConfig config) {
        if (!config.remap()) {
            return;
        }
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof FieldInsnNode field) {
                    rewrite(field);
                } else if (insn instanceof InvokeDynamicInsnNode dynamic) {
                    rewrite(dynamic);
                }
            }
        }
    }

    private static void rewrite(FieldInsnNode field) {
        if (FIELD.equals(field.name) && PAPER_DESC.equals(field.desc) && isMagicNumbers(field.owner)) {
            field.desc = serverDesc(field.owner);
        }
    }

    private static void rewrite(InvokeDynamicInsnNode dynamic) {
        dynamic.bsm = rewrite(dynamic.bsm);
        Object[] args = dynamic.bsmArgs;
        for (int i = 0; i < args.length; i++) {
            if (args[i] instanceof Handle handle) {
                args[i] = rewrite(handle);
            }
        }
    }

    private static Handle rewrite(Handle handle) {
        if (handle == null || !FIELD.equals(handle.getName()) || !PAPER_DESC.equals(handle.getDesc())
                || !isMagicNumbers(handle.getOwner())) {
            return handle;
        }
        return new Handle(handle.getTag(), handle.getOwner(), handle.getName(), serverDesc(handle.getOwner()),
            handle.isInterface());
    }

    private static boolean isMagicNumbers(String owner) {
        return owner != null && owner.startsWith("org/bukkit/craftbukkit/") && owner.endsWith(OWNER_SUFFIX);
    }

    private static String serverDesc(String owner) {
        return "L" + owner + ";";
    }
}
