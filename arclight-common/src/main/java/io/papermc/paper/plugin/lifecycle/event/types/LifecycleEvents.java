/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.plugin.lifecycle.event.types;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public final class LifecycleEvents {
    public static final io.papermc.paper.plugin.lifecycle.event.types.LifecycleEventType.Prioritizable<io.papermc.paper.plugin.lifecycle.event.LifecycleEventOwner, io.papermc.paper.plugin.lifecycle.event.registrar.ReloadableRegistrarEvent<io.papermc.paper.command.brigadier.Commands>> COMMANDS = null;
    public static final io.papermc.paper.plugin.lifecycle.event.types.TagEventTypeProvider TAGS = null;

    static <E extends io.papermc.paper.plugin.lifecycle.event.LifecycleEvent> io.papermc.paper.plugin.lifecycle.event.types.LifecycleEventType.Monitorable<org.bukkit.plugin.Plugin, E> plugin(java.lang.String arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    static <E extends io.papermc.paper.plugin.lifecycle.event.LifecycleEvent> io.papermc.paper.plugin.lifecycle.event.types.LifecycleEventType.Prioritizable<org.bukkit.plugin.Plugin, E> pluginPrioritized(java.lang.String arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    static <E extends io.papermc.paper.plugin.lifecycle.event.LifecycleEvent> io.papermc.paper.plugin.lifecycle.event.types.LifecycleEventType.Monitorable<io.papermc.paper.plugin.bootstrap.BootstrapContext, E> bootstrap(java.lang.String arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    static <E extends io.papermc.paper.plugin.lifecycle.event.LifecycleEvent> io.papermc.paper.plugin.lifecycle.event.types.LifecycleEventType.Prioritizable<io.papermc.paper.plugin.bootstrap.BootstrapContext, E> bootstrapPrioritized(java.lang.String arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    static <O extends io.papermc.paper.plugin.lifecycle.event.LifecycleEventOwner, E extends io.papermc.paper.plugin.lifecycle.event.LifecycleEvent, O2 extends O> io.papermc.paper.plugin.lifecycle.event.types.LifecycleEventType.Monitorable<O, E> monitor(java.lang.String arg0, java.lang.Class<O2> arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    static <O extends io.papermc.paper.plugin.lifecycle.event.LifecycleEventOwner, E extends io.papermc.paper.plugin.lifecycle.event.LifecycleEvent> io.papermc.paper.plugin.lifecycle.event.types.LifecycleEventType.Prioritizable<O, E> prioritized(java.lang.String arg0, java.lang.Class<? extends O> arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    private LifecycleEvents() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
