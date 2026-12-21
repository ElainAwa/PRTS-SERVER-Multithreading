/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import io.papermc.paper.plugin.lifecycle.event.LifecycleEvent;
import io.papermc.paper.plugin.lifecycle.event.LifecycleEventOwner;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEventType;
import io.papermc.paper.plugin.lifecycle.event.types.TagEventTypeProvider;

/**
 * Creates Paper lifecycle event types for the ServiceLoader adapter.
 */
public final class PaperLifecycleEventTypeProvider {

    private final PaperTagEventTypeProvider tags = new PaperTagEventTypeProvider();

    public PaperLifecycleEventTypeProvider() {
    }

    public <O extends LifecycleEventOwner, E extends LifecycleEvent> LifecycleEventType.Monitorable<O, E> monitor(
            String name,
            Class<? extends O> ownerType
    ) {
        PaperMonitorableLifecycleEventType<O, E> type = new PaperMonitorableLifecycleEventType<>(name, ownerType);
        PaperLifecycleEventRunner.INSTANCE.add(type);
        return type;
    }

    public <O extends LifecycleEventOwner, E extends LifecycleEvent> LifecycleEventType.Prioritizable<O, E> prioritized(
            String name,
            Class<? extends O> ownerType
    ) {
        PaperPrioritizedLifecycleEventType<O, E> type = new PaperPrioritizedLifecycleEventType<>(name, ownerType);
        PaperLifecycleEventRunner.INSTANCE.add(type);
        return type;
    }

    public TagEventTypeProvider tagProvider() {
        return this.tags;
    }
}
