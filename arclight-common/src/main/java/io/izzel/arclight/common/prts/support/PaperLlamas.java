/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import io.izzel.arclight.common.bridge.core.entity.EntityBridge;
import io.izzel.arclight.common.bridge.core.world.entity.animal.horse.LlamaBridge;
import net.minecraft.world.entity.animal.horse.Llama;
import org.bukkit.craftbukkit.v.entity.CraftLlama;

public final class PaperLlamas {

    private PaperLlamas() {
    }

    public static boolean inCaravan(CraftLlama llama) {
        return llama.getHandle().inCaravan();
    }

    public static void joinCaravan(CraftLlama llama, org.bukkit.entity.Llama other) {
        llama.getHandle().joinCaravan(((CraftLlama) other).getHandle());
    }

    public static void leaveCaravan(CraftLlama llama) {
        llama.getHandle().leaveCaravan();
    }

    public static boolean hasCaravanTail(CraftLlama llama) {
        return llama.getHandle().hasCaravanTail();
    }

    public static org.bukkit.entity.Llama getCaravanHead(CraftLlama llama) {
        Llama head = llama.getHandle().getCaravanHead();
        return head == null ? null : (org.bukkit.entity.Llama) ((EntityBridge) head).bridge$getBukkitEntity();
    }

    public static org.bukkit.entity.Llama getCaravanTail(CraftLlama llama) {
        Llama tail = ((LlamaBridge) llama.getHandle()).bridge$getCaravanTail();
        return tail == null ? null : (org.bukkit.entity.Llama) ((EntityBridge) tail).bridge$getBukkitEntity();
    }
}
