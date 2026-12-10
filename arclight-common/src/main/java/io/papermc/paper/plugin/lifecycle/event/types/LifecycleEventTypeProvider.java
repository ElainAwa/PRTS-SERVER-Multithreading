/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.plugin.lifecycle.event.types;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
interface LifecycleEventTypeProvider {
    java.util.Optional<io.papermc.paper.plugin.lifecycle.event.types.LifecycleEventTypeProvider> INSTANCE = null;

    public static io.papermc.paper.plugin.lifecycle.event.types.LifecycleEventTypeProvider provider() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public <O extends io.papermc.paper.plugin.lifecycle.event.LifecycleEventOwner, E extends io.papermc.paper.plugin.lifecycle.event.LifecycleEvent> io.papermc.paper.plugin.lifecycle.event.types.LifecycleEventType.Monitorable<O, E> monitor(java.lang.String arg0, java.lang.Class<? extends O> arg1);

    public <O extends io.papermc.paper.plugin.lifecycle.event.LifecycleEventOwner, E extends io.papermc.paper.plugin.lifecycle.event.LifecycleEvent> io.papermc.paper.plugin.lifecycle.event.types.LifecycleEventType.Prioritizable<O, E> prioritized(java.lang.String arg0, java.lang.Class<? extends O> arg1);

    public io.papermc.paper.plugin.lifecycle.event.types.TagEventTypeProvider tagProvider();
}
