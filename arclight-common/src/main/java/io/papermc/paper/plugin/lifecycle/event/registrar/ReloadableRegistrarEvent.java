/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.plugin.lifecycle.event.registrar;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface ReloadableRegistrarEvent<R extends io.papermc.paper.plugin.lifecycle.event.registrar.Registrar> extends io.papermc.paper.plugin.lifecycle.event.registrar.RegistrarEvent<R> {

    public io.papermc.paper.plugin.lifecycle.event.registrar.ReloadableRegistrarEvent.Cause cause();

    public enum Cause {
        INITIAL,
        RELOAD;

    }
}
