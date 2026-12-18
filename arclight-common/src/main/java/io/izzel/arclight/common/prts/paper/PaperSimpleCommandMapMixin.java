/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper;

import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.CreateConstructor;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.ShadowConstructor;
import org.bukkit.Server;
import org.bukkit.command.Command;
import org.bukkit.command.SimpleCommandMap;
import org.spongepowered.asm.mixin.Mixin;

import java.util.HashMap;
import java.util.Map;

// CraftBukkit still constructs SimpleCommandMap with only the server. Paper requires the command map as well.
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@Mixin(value = SimpleCommandMap.class, remap = false)
public abstract class PaperSimpleCommandMapMixin {

    @ShadowConstructor
    public void paper$constructor(Server server, Map<String, Command> knownCommands) {
        throw new RuntimeException();
    }

    @CreateConstructor
    public void paper$constructor(Server server) {
        paper$constructor(server, new HashMap<>());
    }
}
