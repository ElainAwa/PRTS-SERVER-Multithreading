/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import org.bukkit.craftbukkit.v.inventory.CraftMetaBlockState;
import org.bukkit.craftbukkit.v.inventory.CraftMetaItem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.Set;

/** Keeps {@code minecraft:block_entity_data} on a meta that does not model it: the base meta
 * collects its subclasses' declared keys, so the component is dropped on a CraftItemStack round
 * trip unless the handled-tag query answers false outside the block state meta. */
@Mixin(value = CraftMetaItem.class, remap = false)
public abstract class PrtsCraftMetaItemBlockEntityDataMixin {

    @WrapOperation(method = "<init>(Lnet/minecraft/core/component/DataComponentPatch;)V",
        at = @At(value = "INVOKE", target = "Ljava/util/Set;contains(Ljava/lang/Object;)Z"))
    private boolean prts$keepBlockEntityData(Set<DataComponentType<?>> handled, Object componentType,
                                             Operation<Boolean> original) {
        if (componentType == DataComponents.BLOCK_ENTITY_DATA
            && !(((Object) this) instanceof CraftMetaBlockState)) {
            return false;
        }
        return original.call(handled, componentType);
    }
}
