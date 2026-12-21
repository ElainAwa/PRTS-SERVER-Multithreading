/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import io.papermc.paper.plugin.lifecycle.event.LifecycleEvent;
import io.papermc.paper.plugin.lifecycle.event.LifecycleEventOwner;
import io.papermc.paper.plugin.lifecycle.event.handler.LifecycleEventHandler;
import io.papermc.paper.plugin.lifecycle.event.handler.configuration.MonitorLifecycleEventHandlerConfiguration;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEventType;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;

final class PaperMonitorableLifecycleEventType<O extends LifecycleEventOwner, E extends LifecycleEvent>
        implements LifecycleEventType.Monitorable<O, E> {

    private final String name;
    private final Class<? extends O> ownerType;
    private final List<PaperLifecycleHandler<O, E>> handlers = new ArrayList<>();
    private int firstMonitor;

    PaperMonitorableLifecycleEventType(String name, Class<? extends O> ownerType) {
        this.name = name;
        this.ownerType = ownerType;
    }

    @Override
    public String name() {
        return this.name;
    }

    @Override
    public MonitorLifecycleEventHandlerConfiguration<O> newHandler(LifecycleEventHandler<? super E> handler) {
        return new Config(handler);
    }

    void register(O owner, Config config) {
        if (!this.ownerType.isInstance(owner)) {
            throw new IllegalArgumentException("Cannot register lifecycle event '" + this.name + "' on " + owner);
        }
        PaperLifecycleHandler<O, E> registered =
                new PaperLifecycleHandler<>(owner, config.handler, 0, config.monitor);
        if (config.monitor) {
            this.handlers.add(registered);
        } else {
            this.handlers.add(this.firstMonitor, registered);
            this.firstMonitor++;
        }
    }

    void forEach(Consumer<PaperLifecycleHandler<O, E>> consumer, Predicate<PaperLifecycleHandler<O, E>> predicate) {
        for (PaperLifecycleHandler<O, E> handler : List.copyOf(this.handlers)) {
            if (predicate.test(handler)) {
                consumer.accept(handler);
            }
        }
    }

    void removeMatching(Predicate<PaperLifecycleHandler<O, E>> predicate) {
        this.handlers.removeIf(predicate);
        this.firstMonitor = 0;
        for (PaperLifecycleHandler<O, E> handler : this.handlers) {
            if (!handler.monitor) {
                this.firstMonitor++;
            }
        }
    }

    final class Config implements MonitorLifecycleEventHandlerConfiguration<O> {

        final LifecycleEventHandler<? super E> handler;
        boolean monitor;

        Config(LifecycleEventHandler<? super E> handler) {
            this.handler = handler;
        }

        PaperMonitorableLifecycleEventType<O, E> type() {
            return PaperMonitorableLifecycleEventType.this;
        }

        @Override
        public MonitorLifecycleEventHandlerConfiguration<O> monitor() {
            this.monitor = true;
            return this;
        }
    }
}
