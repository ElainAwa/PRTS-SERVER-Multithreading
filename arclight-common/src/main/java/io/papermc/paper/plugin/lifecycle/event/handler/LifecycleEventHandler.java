/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.plugin.lifecycle.event.handler;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface LifecycleEventHandler<E extends io.papermc.paper.plugin.lifecycle.event.LifecycleEvent> {

    public void run(E arg0);
}
