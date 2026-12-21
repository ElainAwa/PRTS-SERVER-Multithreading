/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.block;

import io.izzel.arclight.common.bridge.bukkit.CraftBlockEntityStateBridge;
import io.izzel.arclight.common.bridge.bukkit.CraftBlockStateBridge;
import io.izzel.arclight.common.prts.papersupport.PaperSigns;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import org.bukkit.craftbukkit.v.block.CraftSign;
import org.bukkit.craftbukkit.v.block.sign.CraftSignSide;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(value = org.bukkit.craftbukkit.v.block.CraftSign.class, remap = false)
public abstract class Paperblock_CraftSignMixin {

    @Shadow
    private CraftSignSide front;

    private CraftSign<?> self() {
        return (CraftSign<?>) (Object) this;
    }

    public java.util.UUID getAllowedEditorUniqueId() {
        ((CraftBlockStateBridge) (Object) this.self()).bridge$ensureNoWorldGeneration();
        return PaperSigns.getAllowedEditorUniqueId(this.tile());
    }

    public org.bukkit.block.sign.Side getInteractableSideFor(double arg0, double arg1) {
        ((CraftBlockStateBridge) (Object) this.self()).bridge$requirePlaced();
        return PaperSigns.getInteractableSideFor(this.snapshot(), arg0, arg1);
    }

    public net.kyori.adventure.text.Component line(int arg0) {
        return PaperSigns.line(this.front, arg0);
    }

    public void line(int arg0, net.kyori.adventure.text.Component arg1) {
        PaperSigns.line(this.front, arg0, arg1);
    }

    public java.util.List lines() {
        return PaperSigns.lines(this.front);
    }

    public void setAllowedEditorUniqueId(java.util.UUID arg0) {
        ((CraftBlockStateBridge) (Object) this.self()).bridge$ensureNoWorldGeneration();
        PaperSigns.setAllowedEditorUniqueId(this.tile(), arg0);
    }

    private SignBlockEntity tile() {
        return (SignBlockEntity) ((CraftBlockEntityStateBridge) (Object) this.self()).bridge$getTileEntity();
    }

    private SignBlockEntity snapshot() {
        return (SignBlockEntity) ((CraftBlockEntityStateBridge) (Object) this.self()).bridge$getSnapshot();
    }
}
