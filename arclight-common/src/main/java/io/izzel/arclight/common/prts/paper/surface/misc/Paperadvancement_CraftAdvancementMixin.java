/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.misc;

import io.izzel.arclight.common.prts.papersupport.PaperAdvancements;
import net.kyori.adventure.text.Component;
import org.bukkit.advancement.Advancement;
import org.bukkit.craftbukkit.v.advancement.CraftAdvancement;
import org.spongepowered.asm.mixin.Mixin;

import java.util.Collection;

@Mixin(value = org.bukkit.craftbukkit.v.advancement.CraftAdvancement.class, remap = false)
public abstract class Paperadvancement_CraftAdvancementMixin {

    private CraftAdvancement self() {
        return (CraftAdvancement) (Object) this;
    }

    public Component displayName() {
        return PaperAdvancements.displayName(this.self());
    }

    public Collection<Advancement> getChildren() {
        return PaperAdvancements.getChildren(this.self());
    }

    public Advancement getParent() {
        return PaperAdvancements.getParent(this.self());
    }

    public Advancement getRoot() {
        return PaperAdvancements.getRoot(this.self());
    }
}
