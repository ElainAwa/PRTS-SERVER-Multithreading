/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.prts.kernel;

import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModCircuitBreaker;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModDomain;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.RuntimeClassSafetyAnalyzer;
import net.minecraft.world.entity.Entity;
import net.neoforged.bus.ConsumerEventHandler;
import net.neoforged.bus.ListenerList;
import net.neoforged.bus.api.EventListener;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * Partitions NeoForge {@link EntityTickEvent.Post} listeners into ASM-verified worker-local
 * listeners (run directly on entity worker threads) and host-serial listeners (replayed on server
 * thread). Any runtime fault permanently demotes that listener back to host-serial execution.
 */
public final class EntityTickEventPartitioner {

    private static final Logger LOGGER = LoggerFactory.getLogger(EntityTickEventPartitioner.class);
    private static final String POST_EVENT_INTERNAL =
        "net/neoforged/neoforge/event/tick/EntityTickEvent$Post";
    private static final EventListener[] EMPTY = new EventListener[0];

    private record Partition(EventListener[] rawSnapshot, long demotionVer,
                             EventListener[] workerListeners, EventListener[] hostListeners) {
    }

    /** Diagnostic snapshot for partitioned EntityTickEvent.Post listeners. */
    public record Stats(int workerListeners, int hostListeners, int demotedListeners,
                        long workerInvocations) {
    }

    private static final Set<EventListener> DEMOTED =
        Collections.newSetFromMap(new ConcurrentHashMap<>());
    private static final AtomicLong DEMOTION_VERSION = new AtomicLong(1L);
    private static final AtomicLong WORKER_INVOCATIONS = new AtomicLong();

    private static volatile Field consumerField;
    private static volatile Field readableField;
    private static volatile Field handlerField;
    private static volatile boolean fieldsResolved;

    private static volatile ListenerList boundList;
    private static volatile EventListener boundSolo;
    private static volatile Consumer<Entity> prtsPostAccounting;
    private static volatile Partition cachedPartition;

    private EntityTickEventPartitioner() {
    }

    /** Binds the live NeoForge EntityTickEvent.Post listener list and PRTS accounting callback. */
    public static void bind(ListenerList list, EventListener soloListener,
                            Consumer<Entity> prtsAccounting) {
        boundList = list;
        boundSolo = soloListener;
        prtsPostAccounting = prtsAccounting;
        cachedPartition = null;
    }

    /** Unbinds listener partitioning when kernel ownership unsubscribes. */
    public static void unbind() {
        boundList = null;
        boundSolo = null;
        prtsPostAccounting = null;
        cachedPartition = null;
    }

    /** Executes worker-local EntityTickEvent.Post listeners on the calling worker thread. */
    public static void dispatchWorkerPost(Entity entity) {
        if (entity == null || !KernelSettings.modParallelFast()) {
            return;
        }
        Partition part = currentPartition();
        if (part == null || part.workerListeners.length == 0) {
            return;
        }
        EntityTickEvent.Post event = new EntityTickEvent.Post(entity);
        EventListener[] listeners = part.workerListeners;
        for (int i = 0; i < listeners.length; i++) {
            EventListener listener = listeners[i];
            try {
                listener.invoke(event);
            } catch (Throwable fault) {
                demoteListener(listener, fault);
            }
        }
        WORKER_INVOCATIONS.incrementAndGet();
    }

    /** True when at least one non-PRTS Post listener still requires server-thread replay. */
    public static boolean hasHostPostListeners() {
        if (!KernelSettings.modParallelFast()) {
            return true;
        }
        Partition part = currentPartition();
        return part == null || part.hostListeners.length > 0;
    }

    /** Replays only host-serial EntityTickEvent.Post listeners on the server thread. */
    public static void dispatchHostPost(Entity entity) {
        if (entity == null) {
            return;
        }
        if (!KernelSettings.modParallelFast()) {
            EventHooks.fireEntityTickPost(entity);
            return;
        }
        Partition part = currentPartition();
        if (part == null) {
            EventHooks.fireEntityTickPost(entity);
            return;
        }
        Consumer<Entity> accounting = prtsPostAccounting;
        if (accounting != null) {
            accounting.accept(entity);
        }
        EventListener[] host = part.hostListeners;
        if (host.length == 0) {
            return;
        }
        EntityTickEvent.Post event = new EntityTickEvent.Post(entity);
        for (int i = 0; i < host.length; i++) {
            host[i].invoke(event);
        }
    }

    /** Returns live diagnostic counts for worker vs host partitioned listeners. */
    public static Stats stats() {
        Partition part = currentPartition();
        if (part == null) {
            return new Stats(0, 0, DEMOTED.size(), WORKER_INVOCATIONS.get());
        }
        return new Stats(part.workerListeners.length, part.hostListeners.length,
            DEMOTED.size(), WORKER_INVOCATIONS.get());
    }

    static boolean isListenerWorkerSafe(EventListener listener) {
        if (listener == null || DEMOTED.contains(listener)) {
            return false;
        }
        ensureFields();
        if (listener instanceof ConsumerEventHandler) {
            return classifyConsumerHandler(listener);
        }
        if ("net.neoforged.bus.SubscribeEventListener".equals(listener.getClass().getName())) {
            return classifySubscribeListener(listener);
        }
        return false;
    }

    private static Partition currentPartition() {
        ListenerList list = boundList;
        if (list == null) {
            return null;
        }
        EventListener[] live = list.getListeners();
        long ver = DEMOTION_VERSION.get();
        Partition cur = cachedPartition;
        if (cur != null && cur.rawSnapshot == live && cur.demotionVer == ver) {
            return cur;
        }
        Partition built = buildPartition(live, ver, boundSolo);
        cachedPartition = built;
        return built;
    }

    private static Partition buildPartition(EventListener[] live, long ver, EventListener solo) {
        List<EventListener> worker = new ArrayList<>(live.length);
        List<EventListener> host = new ArrayList<>(live.length);
        for (int i = 0; i < live.length; i++) {
            EventListener listener = live[i];
            if (listener == null || listener == solo) {
                continue;
            }
            if (isListenerWorkerSafe(listener)) {
                worker.add(listener);
            } else {
                host.add(listener);
            }
        }
        return new Partition(
            live, ver,
            worker.isEmpty() ? EMPTY : worker.toArray(new EventListener[0]),
            host.isEmpty() ? EMPTY : host.toArray(new EventListener[0]));
    }

    private static boolean classifyConsumerHandler(EventListener listener) {
        Field cf = consumerField;
        if (cf == null) {
            return false;
        }
        try {
            Object consumer = cf.get(listener);
            if (consumer == null) {
                return false;
            }
            Class<?> consumerClass = consumer.getClass();
            String name = consumerClass.getName();
            int lambdaIdx = name.indexOf("$$Lambda");
            if (lambdaIdx > 0) {
                String ownerName = name.substring(0, lambdaIdx);
                Class<?> owner = Class.forName(ownerName, false, consumerClass.getClassLoader());
                return RuntimeClassSafetyAnalyzer.areEventMethodsStatelessLocal(owner, POST_EVENT_INTERNAL);
            }
            return RuntimeClassSafetyAnalyzer.isEventMethodStatelessLocal(
                consumerClass, "accept", "(Ljava/lang/Object;)V");
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean classifySubscribeListener(EventListener listener) {
        Field rf = readableField;
        if (rf == null) {
            return false;
        }
        try {
            Object raw = rf.get(listener);
            if (!(raw instanceof String readable)) {
                return false;
            }
            int descStart = readable.indexOf('(');
            if (descStart <= 0) {
                return false;
            }
            String desc = readable.substring(descStart);
            int spaceBeforeMethod = readable.lastIndexOf(' ', descStart);
            if (spaceBeforeMethod <= 0) {
                return false;
            }
            String methodName = readable.substring(spaceBeforeMethod + 1, descStart).trim();
            String prefix = readable.substring(0, spaceBeforeMethod).trim();
            String className = extractClassName(prefix);
            if (className == null || className.isEmpty() || methodName.isEmpty()) {
                return false;
            }
            ClassLoader loader = resolveLoader(listener);
            Class<?> owner = Class.forName(className, false, loader);
            return RuntimeClassSafetyAnalyzer.isEventMethodStatelessLocal(owner, methodName, desc);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static String extractClassName(String prefix) {
        // SubscribeEventListener.readable formats target as "@SubscribeEvent: class foo.Bar"
        // or "@SubscribeEvent: foo.Bar@hex" depending on static vs instance registration.
        int classIdx = prefix.lastIndexOf("class ");
        String candidate = classIdx >= 0 ? prefix.substring(classIdx + 6).trim() : prefix;
        int colonIdx = candidate.lastIndexOf(':');
        if (colonIdx >= 0) {
            candidate = candidate.substring(colonIdx + 1).trim();
        }
        int atIdx = candidate.indexOf('@');
        if (atIdx > 0) {
            candidate = candidate.substring(0, atIdx).trim();
        }
        int spIdx = candidate.lastIndexOf(' ');
        if (spIdx >= 0) {
            candidate = candidate.substring(spIdx + 1).trim();
        }
        return candidate;
    }

    private static ClassLoader resolveLoader(EventListener listener) {
        Field hf = handlerField;
        if (hf != null) {
            try {
                Object handler = hf.get(listener);
                if (handler != null && handler.getClass().getClassLoader() != null) {
                    return handler.getClass().getClassLoader();
                }
            } catch (Throwable ignored) {
            }
        }
        ClassLoader ctx = Thread.currentThread().getContextClassLoader();
        return ctx != null ? ctx : listener.getClass().getClassLoader();
    }

    private static void demoteListener(EventListener listener, Throwable fault) {
        if (DEMOTED.add(listener)) {
            DEMOTION_VERSION.incrementAndGet();
            cachedPartition = null;
            ModCircuitBreaker.recordFailure("event:" + listener.getClass().getSimpleName(),
                ModDomain.Kind.ENTITY, ModDomain.Tier.L1_LANE, fault);
            LOGGER.warn("[PRTS-event] demoted EntityTickEvent.Post listener {} to server thread after worker fault: {}",
                listener, fault.toString());
        }
    }

    private static void ensureFields() {
        if (fieldsResolved) {
            return;
        }
        try {
            Field cf = ConsumerEventHandler.class.getDeclaredField("consumer");
            cf.setAccessible(true);
            consumerField = cf;
        } catch (Throwable ignored) {
        }
        try {
            Class<?> subCls = Class.forName("net.neoforged.bus.SubscribeEventListener");
            Field rf = subCls.getDeclaredField("readable");
            rf.setAccessible(true);
            readableField = rf;
            Field hf = subCls.getDeclaredField("handler");
            hf.setAccessible(true);
            handlerField = hf;
        } catch (Throwable ignored) {
        }
        fieldsResolved = true;
    }
}
