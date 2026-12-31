/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.prts.kernel;

import io.izzel.arclight.common.prts.config.PrtsCommand;
import io.izzel.arclight.common.prts.kernel.observe.KernelCommandExtension;
import io.izzel.arclight.common.prts.perf.PrtsPerfCommand;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/** Registers the PRTS Brigadier and Bukkit command trees on command rebuilds. */
public final class PrtsCommandRegistration {

    private PrtsCommandRegistration() {
    }

    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        PrtsCommand.registerExtension(KernelCommandExtension.extension());
        PrtsCommand.registerPerfNode(PrtsPerfCommand.provider());
        PrtsCommand.register(event.getDispatcher());
        PrtsCommand.registerInCommandMap();
    }
}
