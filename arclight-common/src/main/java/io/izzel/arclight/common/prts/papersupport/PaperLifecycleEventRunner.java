/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import io.papermc.paper.command.brigadier.Commands;
import io.papermc.paper.plugin.lifecycle.event.LifecycleEvent;
import io.papermc.paper.plugin.lifecycle.event.LifecycleEventOwner;
import io.papermc.paper.plugin.lifecycle.event.registrar.ReloadableRegistrarEvent;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

final class PaperLifecycleEventRunner {

    static final PaperLifecycleEventRunner INSTANCE = new PaperLifecycleEventRunner();

    private static final Logger LOGGER = Logger.getLogger("PaperLifecycle");

    private final List<Object> eventTypes = new ArrayList<>();
    private boolean commandsFired;

    private PaperLifecycleEventRunner() {
    }

    void add(Object eventType) {
        this.eventTypes.add(eventType);
    }

    void register(LifecycleEventOwner owner, Object configuration) {
        if (configuration instanceof PaperPrioritizedLifecycleEventType.Config config) {
            @SuppressWarnings("unchecked")
            PaperPrioritizedLifecycleEventType<LifecycleEventOwner, LifecycleEvent> type =
                    (PaperPrioritizedLifecycleEventType<LifecycleEventOwner, LifecycleEvent>) config.type();
            type.register(owner, config);
            return;
        }
        if (configuration instanceof PaperMonitorableLifecycleEventType.Config config) {
            @SuppressWarnings("unchecked")
            PaperMonitorableLifecycleEventType<LifecycleEventOwner, LifecycleEvent> type =
                    (PaperMonitorableLifecycleEventType<LifecycleEventOwner, LifecycleEvent>) config.type();
            type.register(owner, config);
            return;
        }
        throw new IllegalArgumentException("Unknown lifecycle handler configuration: " + configuration);
    }

    void firePluginCommands() {
        ReloadableRegistrarEvent.Cause cause = this.commandsFired
                ? ReloadableRegistrarEvent.Cause.RELOAD
                : ReloadableRegistrarEvent.Cause.INITIAL;
        this.commandsFired = true;
        PaperBrigadierCommands.INSTANCE.prepareFire();
        PaperReloadableRegistrarEvent<Commands> event =
                new PaperReloadableRegistrarEvent<>(PaperBrigadierCommands.INSTANCE, LifecycleEventOwner.class, cause);
        this.call(LifecycleEvents.COMMANDS, event, LifecycleEventOwner.class);
        PaperBrigadierCommands.INSTANCE.invalidate();
    }

    void unregister(Plugin plugin) {
        String name = plugin.getPluginMeta().getName();
        for (Object eventType : this.eventTypes) {
            if (eventType instanceof PaperPrioritizedLifecycleEventType<?, ?> type) {
                type.removeMatching(handler -> samePlugin(handler.owner, name));
            } else if (eventType instanceof PaperMonitorableLifecycleEventType<?, ?> type) {
                type.removeMatching(handler -> samePlugin(handler.owner, name));
            }
        }
    }

    @SuppressWarnings("unchecked")
    private <O extends LifecycleEventOwner, E extends LifecycleEvent> void call(
            Object eventType,
            E event,
            Class<O> ownerClass
    ) {
        if (eventType instanceof PaperPrioritizedLifecycleEventType<?, ?> type) {
            ((PaperPrioritizedLifecycleEventType<O, E>) type).forEach(
                    handler -> run(type.name(), handler, event),
                    handler -> ownerClass.isInstance(handler.owner)
            );
            return;
        }
        if (eventType instanceof PaperMonitorableLifecycleEventType<?, ?> type) {
            ((PaperMonitorableLifecycleEventType<O, E>) type).forEach(
                    handler -> run(type.name(), handler, event),
                    handler -> ownerClass.isInstance(handler.owner)
            );
        }
    }

    private static <O extends LifecycleEventOwner, E extends LifecycleEvent> void run(
            String eventName,
            PaperLifecycleHandler<O, E> handler,
            E event
    ) {
        if (event instanceof PaperReloadableRegistrarEvent<?> registrarEvent) {
            registrarEvent.setOwner(handler.owner);
        }
        try {
            handler.handler.run(event);
        } catch (Throwable ex) {
            LOGGER.log(Level.SEVERE, "Could not run '" + eventName + "' lifecycle event handler from "
                    + handler.owner.getPluginMeta().getDisplayName(), ex);
        } finally {
            if (event instanceof PaperReloadableRegistrarEvent<?> registrarEvent) {
                registrarEvent.setOwner(null);
            }
        }
    }

    private static boolean samePlugin(LifecycleEventOwner owner, String name) {
        return owner.getPluginMeta().getName().equals(name);
    }
}
