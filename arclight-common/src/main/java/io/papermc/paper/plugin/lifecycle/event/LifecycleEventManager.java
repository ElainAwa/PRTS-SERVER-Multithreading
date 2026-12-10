/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.plugin.lifecycle.event;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface LifecycleEventManager<O extends io.papermc.paper.plugin.lifecycle.event.LifecycleEventOwner> {

    public default <E extends io.papermc.paper.plugin.lifecycle.event.LifecycleEvent> void registerEventHandler(io.papermc.paper.plugin.lifecycle.event.types.LifecycleEventType<? super O, ? extends E, ?> arg0, io.papermc.paper.plugin.lifecycle.event.handler.LifecycleEventHandler<? super E> arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void registerEventHandler(io.papermc.paper.plugin.lifecycle.event.handler.configuration.LifecycleEventHandlerConfiguration<? super O> arg0);
}
