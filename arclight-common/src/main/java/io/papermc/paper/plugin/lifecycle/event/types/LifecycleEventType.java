/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.plugin.lifecycle.event.types;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface LifecycleEventType<O extends io.papermc.paper.plugin.lifecycle.event.LifecycleEventOwner, E extends io.papermc.paper.plugin.lifecycle.event.LifecycleEvent, C extends io.papermc.paper.plugin.lifecycle.event.handler.configuration.LifecycleEventHandlerConfiguration<O>> {

    public java.lang.String name();

    public C newHandler(io.papermc.paper.plugin.lifecycle.event.handler.LifecycleEventHandler<? super E> arg0);

    public interface Prioritizable<O extends io.papermc.paper.plugin.lifecycle.event.LifecycleEventOwner, E extends io.papermc.paper.plugin.lifecycle.event.LifecycleEvent> extends io.papermc.paper.plugin.lifecycle.event.types.LifecycleEventType<O, E, io.papermc.paper.plugin.lifecycle.event.handler.configuration.PrioritizedLifecycleEventHandlerConfiguration<O>> {
    }

    public interface Monitorable<O extends io.papermc.paper.plugin.lifecycle.event.LifecycleEventOwner, E extends io.papermc.paper.plugin.lifecycle.event.LifecycleEvent> extends io.papermc.paper.plugin.lifecycle.event.types.LifecycleEventType<O, E, io.papermc.paper.plugin.lifecycle.event.handler.configuration.MonitorLifecycleEventHandlerConfiguration<O>> {
    }
}
