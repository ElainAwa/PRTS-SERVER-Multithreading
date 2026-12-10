/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.plugin.bootstrap;

import io.papermc.paper.plugin.lifecycle.event.LifecycleEventManager;
import io.papermc.paper.plugin.lifecycle.event.LifecycleEventOwner;

/**
 * Context passed to a paper plugin bootstrap. This server does not construct one.
 */
public interface BootstrapContext extends PluginProviderContext, LifecycleEventOwner {

    LifecycleEventManager<BootstrapContext> getLifecycleManager();
}
