/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.world;

import io.izzel.arclight.common.prts.papersupport.PaperKeyedApis;
import org.bukkit.craftbukkit.v.generator.structure.CraftStructure;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.generator.structure.Structure.class, remap = false)
public abstract class Papergenerator_structure_StructureMixin {

    public org.bukkit.NamespacedKey getKey() {
        return PaperKeyedApis.structureKey((CraftStructure) (Object) this);
    }
}
