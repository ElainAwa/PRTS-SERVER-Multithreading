/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.bukkit;

import com.google.common.base.Preconditions;
import io.izzel.arclight.common.bridge.bukkit.CraftMenuTypeBridge;
import io.izzel.arclight.common.bridge.core.world.inventory.AbstractContainerMenuBridge;
import io.izzel.arclight.common.prts.papersupport.PaperAdventure;
import net.kyori.adventure.text.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;
import org.bukkit.craftbukkit.v.entity.CraftHumanEntity;
import org.bukkit.craftbukkit.v.inventory.CraftMenuType;
import org.bukkit.craftbukkit.v.inventory.util.CraftMenus;
import org.bukkit.entity.HumanEntity;
import org.bukkit.inventory.InventoryView;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(value = CraftMenuType.class, remap = false)
public abstract class CraftMenuTypeMixin<V extends InventoryView> implements CraftMenuTypeBridge {

    @Shadow
    @Final
    private MenuType<?> handle;

    @Override
    public InventoryView bridge$create(HumanEntity player, Component title) {
        Preconditions.checkArgument(player != null, "The given player must not be null");
        Preconditions.checkArgument(player instanceof CraftHumanEntity, "The given player must be a CraftHumanEntity");
        CraftHumanEntity craftHuman = (CraftHumanEntity) player;
        Preconditions.checkArgument(
            craftHuman.getHandle() instanceof ServerPlayer,
            "The given player must be an ServerPlayer"
        );
        ServerPlayer serverPlayer = (ServerPlayer) craftHuman.getHandle();
        CraftMenuType<?> menuType = (CraftMenuType<?>) (Object) this;
        AbstractContainerMenu container = CraftMenus.getMenuTypeData(menuType).menuBuilder()
            .build(serverPlayer, this.handle);
        if (title != null) {
            ((AbstractContainerMenuBridge) container).bridge$setTitle(PaperAdventure.toVanilla(title));
        }
        try {
            container.getClass().getField("checkReachable").setBoolean(container, false);
        } catch (ReflectiveOperationException ignored) {
            // Field contributed by the platform container-menu patch.
        }
        return ((AbstractContainerMenuBridge) container).bridge$getBukkitView();
    }
}
