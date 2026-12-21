/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.entity;

import io.izzel.arclight.common.prts.papersupport.PaperMobHelpers;
import org.bukkit.craftbukkit.v.entity.CraftLlama;
import org.bukkit.entity.Llama;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftLlama.class, remap = false)
public abstract class Paperentity_CraftLlamaMixin {

    private CraftLlama self() {
        return (CraftLlama) (Object) this;
    }

    public Llama getCaravanHead() {
        return PaperMobHelpers.Llamas.getCaravanHead(this.self());
    }

    public Llama getCaravanTail() {
        return PaperMobHelpers.Llamas.getCaravanTail(this.self());
    }

    public boolean hasCaravanTail() {
        return PaperMobHelpers.Llamas.hasCaravanTail(this.self());
    }

    public boolean inCaravan() {
        return PaperMobHelpers.Llamas.inCaravan(this.self());
    }

    public void joinCaravan(Llama arg0) {
        PaperMobHelpers.Llamas.joinCaravan(this.self(), arg0);
    }

    public void leaveCaravan() {
        PaperMobHelpers.Llamas.leaveCaravan(this.self());
    }
}
