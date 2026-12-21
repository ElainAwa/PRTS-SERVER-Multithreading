/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import io.papermc.paper.plugin.lifecycle.event.LifecycleEvent;
import io.papermc.paper.plugin.lifecycle.event.LifecycleEventOwner;
import io.papermc.paper.plugin.lifecycle.event.handler.LifecycleEventHandler;
import io.papermc.paper.plugin.lifecycle.event.handler.configuration.PrioritizedLifecycleEventHandlerConfiguration;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEventType;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;

final class PaperPrioritizedLifecycleEventType<O extends LifecycleEventOwner, E extends LifecycleEvent>
        implements LifecycleEventType.Prioritizable<O, E> {

    private static final Comparator<PaperLifecycleHandler<?, ?>> ORDER = (left, right) -> {
        if (left.monitor != right.monitor) {
            return left.monitor ? 1 : -1;
        }
        return Integer.compare(left.priority, right.priority);
    };

    private final String name;
    private final Class<? extends O> ownerType;
    private final List<PaperLifecycleHandler<O, E>> handlers = new ArrayList<>();

    PaperPrioritizedLifecycleEventType(String name, Class<? extends O> ownerType) {
        this.name = name;
        this.ownerType = ownerType;
    }

    @Override
    public String name() {
        return this.name;
    }

    @Override
    public PrioritizedLifecycleEventHandlerConfiguration<O> newHandler(LifecycleEventHandler<? super E> handler) {
        return new Config(handler);
    }

    void register(O owner, Config config) {
        if (!this.ownerType.isInstance(owner)) {
            throw new IllegalArgumentException("Cannot register lifecycle event '" + this.name + "' on " + owner);
        }
        this.handlers.add(new PaperLifecycleHandler<>(owner, config.handler, config.priority, config.monitor));
        this.handlers.sort(ORDER);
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
    }

    final class Config implements PrioritizedLifecycleEventHandlerConfiguration<O> {

        final LifecycleEventHandler<? super E> handler;
        int priority;
        boolean monitor;

        Config(LifecycleEventHandler<? super E> handler) {
            this.handler = handler;
        }

        PaperPrioritizedLifecycleEventType<O, E> type() {
            return PaperPrioritizedLifecycleEventType.this;
        }

        @Override
        public PrioritizedLifecycleEventHandlerConfiguration<O> priority(int priority) {
            this.priority = priority;
            this.monitor = false;
            return this;
        }

        @Override
        public PrioritizedLifecycleEventHandlerConfiguration<O> monitor() {
            this.monitor = true;
            return this;
        }
    }
}
