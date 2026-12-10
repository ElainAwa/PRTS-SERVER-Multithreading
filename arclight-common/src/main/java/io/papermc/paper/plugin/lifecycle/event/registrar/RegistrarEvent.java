/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.plugin.lifecycle.event.registrar;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface RegistrarEvent<R extends io.papermc.paper.plugin.lifecycle.event.registrar.Registrar> extends io.papermc.paper.plugin.lifecycle.event.LifecycleEvent {

    public R registrar();
}
