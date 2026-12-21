/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import io.izzel.arclight.common.prts.support.PaperLlamas;
import org.bukkit.craftbukkit.v.entity.CraftLlama;
import org.bukkit.entity.Llama;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftLlama.class, remap = false)
public abstract class Paperentity_CraftLlamaMixin {

    private CraftLlama self() {
        return (CraftLlama) (Object) this;
    }

    public Llama getCaravanHead() {
        return PaperLlamas.getCaravanHead(this.self());
    }

    public Llama getCaravanTail() {
        return PaperLlamas.getCaravanTail(this.self());
    }

    public boolean hasCaravanTail() {
        return PaperLlamas.hasCaravanTail(this.self());
    }

    public boolean inCaravan() {
        return PaperLlamas.inCaravan(this.self());
    }

    public void joinCaravan(Llama arg0) {
        PaperLlamas.joinCaravan(this.self(), arg0);
    }

    public void leaveCaravan() {
        PaperLlamas.leaveCaravan(this.self());
    }
}
