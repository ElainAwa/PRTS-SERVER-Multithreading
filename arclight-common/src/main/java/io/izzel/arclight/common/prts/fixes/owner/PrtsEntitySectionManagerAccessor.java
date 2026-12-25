/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.owner;

import net.minecraft.world.level.entity.EntityAccess;
import net.minecraft.world.level.entity.EntitySection;
import net.minecraft.world.level.entity.EntitySectionStorage;
import net.minecraft.world.level.entity.PersistentEntitySectionManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(PersistentEntitySectionManager.class)
public interface PrtsEntitySectionManagerAccessor<T extends EntityAccess> {

    @Accessor("sectionStorage")
    EntitySectionStorage<T> prts$sectionStorage();

    @Invoker("removeSectionIfEmpty")
    void prts$removeSectionIfEmpty(long sectionKey, EntitySection<T> section);
}
