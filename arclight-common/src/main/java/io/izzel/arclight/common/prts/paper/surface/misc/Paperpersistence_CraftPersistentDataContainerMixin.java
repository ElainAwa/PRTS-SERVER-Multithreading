/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.misc;

import io.izzel.arclight.common.prts.papersupport.PaperSimpleApis;
import org.bukkit.craftbukkit.v.persistence.CraftPersistentDataContainer;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.persistence.CraftPersistentDataContainer.class, remap = false)
public abstract class Paperpersistence_CraftPersistentDataContainerMixin {

    public void readFromBytes(byte[] arg0, boolean arg1) throws java.io.IOException {
        PaperSimpleApis.readPersistentBytes((CraftPersistentDataContainer) (Object) this, arg0, arg1);
    }

    public byte[] serializeToBytes() throws java.io.IOException {
        return PaperSimpleApis.serializePersistentBytes((CraftPersistentDataContainer) (Object) this);
    }
}
