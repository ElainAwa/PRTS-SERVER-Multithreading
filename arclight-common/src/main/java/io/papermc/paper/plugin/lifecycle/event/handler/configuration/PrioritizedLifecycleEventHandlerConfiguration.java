/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.plugin.lifecycle.event.handler.configuration;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface PrioritizedLifecycleEventHandlerConfiguration<O extends io.papermc.paper.plugin.lifecycle.event.LifecycleEventOwner> extends io.papermc.paper.plugin.lifecycle.event.handler.configuration.LifecycleEventHandlerConfiguration<O> {

    public io.papermc.paper.plugin.lifecycle.event.handler.configuration.PrioritizedLifecycleEventHandlerConfiguration<O> priority(int arg0);

    public io.papermc.paper.plugin.lifecycle.event.handler.configuration.PrioritizedLifecycleEventHandlerConfiguration<O> monitor();
}
