/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import io.papermc.paper.plugin.lifecycle.event.LifecycleEventManager;
import io.papermc.paper.plugin.lifecycle.event.handler.configuration.LifecycleEventHandlerConfiguration;
import org.bukkit.plugin.Plugin;

import java.util.function.BooleanSupplier;

/** Allows a Bukkit plugin to finish construction without firing Paper lifecycle events. */
public final class PaperPluginLifecycleManager implements LifecycleEventManager<Plugin> {

    private final BooleanSupplier registrationOpen;

    public PaperPluginLifecycleManager(BooleanSupplier registrationOpen) {
        this.registrationOpen = registrationOpen;
    }

    @Override
    public void registerEventHandler(LifecycleEventHandlerConfiguration<? super Plugin> handler) {
        if (this.registrationOpen != null && !this.registrationOpen.getAsBoolean()) {
            throw new IllegalStateException("Plugin lifecycle registration is closed");
        }
    }
}
