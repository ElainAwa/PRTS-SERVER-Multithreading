/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import io.izzel.arclight.common.paper.PaperJoinMessages;
import net.kyori.adventure.text.Component;
import org.bukkit.event.block.SignChangeEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import java.util.ArrayList;
import java.util.List;

// Paper line methods on SignChangeEvent read and write the stored strings.
@Mixin(value = SignChangeEvent.class, remap = false)
public abstract class PaperSignChangeEventApiMixin {

    @Shadow
    public abstract String[] getLines();

    @Shadow
    public abstract String getLine(int index) throws IndexOutOfBoundsException;

    @Shadow
    public abstract void setLine(int index, String line) throws IndexOutOfBoundsException;

    /** Returns the sign lines as Adventure components. */
    public List<Component> lines() {
        String[] lines = this.getLines();
        if (lines == null) {
            return null;
        }
        List<Component> components = new ArrayList<>(lines.length);
        for (String line : lines) {
            components.add(PaperJoinMessages.read(line));
        }
        return components;
    }

    /** Returns one sign line as an Adventure component. */
    public Component line(int index) throws IndexOutOfBoundsException {
        return PaperJoinMessages.read(this.getLine(index));
    }

    /** Replaces one sign line from an Adventure component. */
    public void line(int index, Component line) throws IndexOutOfBoundsException {
        this.setLine(index, PaperJoinMessages.write(line));
    }
}
