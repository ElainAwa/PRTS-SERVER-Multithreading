/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.plugin.lifecycle.event.types;

import io.izzel.arclight.common.prts.papersupport.PaperLifecycleEventTypeProvider;
import io.papermc.paper.plugin.lifecycle.event.LifecycleEvent;
import io.papermc.paper.plugin.lifecycle.event.LifecycleEventOwner;

/**
 * Loads the lifecycle event type implementation through Paper's ServiceLoader hook.
 */
public final class ArclightLifecycleEventTypeProvider implements LifecycleEventTypeProvider {

    private final PaperLifecycleEventTypeProvider delegate = new PaperLifecycleEventTypeProvider();

    public ArclightLifecycleEventTypeProvider() {
    }

    @Override
    public <O extends LifecycleEventOwner, E extends LifecycleEvent> LifecycleEventType.Monitorable<O, E> monitor(
            String name,
            Class<? extends O> ownerType
    ) {
        return this.delegate.monitor(name, ownerType);
    }

    @Override
    public <O extends LifecycleEventOwner, E extends LifecycleEvent> LifecycleEventType.Prioritizable<O, E> prioritized(
            String name,
            Class<? extends O> ownerType
    ) {
        return this.delegate.prioritized(name, ownerType);
    }

    @Override
    public TagEventTypeProvider tagProvider() {
        return this.delegate.tagProvider();
    }
}
