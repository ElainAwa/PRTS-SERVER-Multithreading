/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.bukkit.command.Command;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import java.util.Map;

// Paper methods on org.bukkit.command.SimpleCommandMap.
// getKnownCommands returns the map the server already uses.
@Mixin(value = org.bukkit.command.SimpleCommandMap.class, remap = false)
public abstract class PaperSimpleCommandMapApiMixin {

    @Shadow
    protected Map<String, Command> knownCommands;

    public Map<String, Command> getKnownCommands() {
        return this.knownCommands;
    }
}
