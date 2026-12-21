/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import io.papermc.paper.plugin.lifecycle.event.LifecycleEvent;
import io.papermc.paper.plugin.lifecycle.event.LifecycleEventOwner;
import io.papermc.paper.plugin.lifecycle.event.handler.LifecycleEventHandler;

final class PaperLifecycleHandler<O extends LifecycleEventOwner, E extends LifecycleEvent> {

    final O owner;
    final LifecycleEventHandler<? super E> handler;
    final int priority;
    final boolean monitor;

    PaperLifecycleHandler(O owner, LifecycleEventHandler<? super E> handler, int priority, boolean monitor) {
        this.owner = owner;
        this.handler = handler;
        this.priority = priority;
        this.monitor = monitor;
    }
}
