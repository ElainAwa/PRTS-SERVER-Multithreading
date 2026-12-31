/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.prts.kernel;

import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModCircuitBreaker;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModDomain;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.RuntimeClassSafetyAnalyzer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.ConsumerEventHandler;
import net.neoforged.bus.ListenerList;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.EventListener;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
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
 * Partitions NeoForge {@link EntityTickEvent.Pre}, {@link EntityTickEvent.Post},
 * {@link PlayerTickEvent.Pre}, and {@link PlayerTickEvent.Post} listeners into ASM-verified
 * worker-local listeners and host-serial listeners. Any runtime fault permanently demotes that
 * listener back to host-serial execution.
 */
public final class EntityTickEventPartitioner {

    private static final Logger LOGGER = LoggerFactory.getLogger(EntityTickEventPartitioner.class);
    private static final String ENTITY_PRE_INTERNAL = "net/neoforged/neoforge/event/tick/EntityTickEvent$Pre";
    private static final String ENTITY_POST_INTERNAL = "net/neoforged/neoforge/event/tick/EntityTickEvent$Post";
    private static final String PLAYER_PRE_INTERNAL = "net/neoforged/neoforge/event/tick/PlayerTickEvent$Pre";
    private static final String PLAYER_POST_INTERNAL = "net/neoforged/neoforge/event/tick/PlayerTickEvent$Post";
    private static final EventListener[] EMPTY = new EventListener[0];
    private static final byte[] EMPTY_FILTERS = new byte[0];
    private static final boolean[] EMPTY_BOOLEANS = new boolean[0];
    private static final byte FILTER_ANY = 0;
    private static final byte FILTER_LIVING = 1;
    private static final byte FILTER_PLAYER = 2;
    private static final byte FILTER_ITEM = 3;
    private static final byte FILTER_CITIZEN = 4;
    private static final byte FILTER_MOB = 5;

    private static final ClassValue<Boolean> IS_CITIZEN_CLASS = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
                String n = c.getName();
                if ("com.minecolonies.api.entity.citizen.AbstractEntityCitizen".equals(n)
                        || "com.minecolonies.core.entity.citizen.EntityCitizen".equals(n)) {
                    return Boolean.TRUE;
                }
            }
            return Boolean.FALSE;
        }
    };

    private static boolean matchesFilter(byte filter, Entity entity, boolean isLiving, boolean isPlayer) {
        return switch (filter) {
            case FILTER_ANY -> true;
            case FILTER_LIVING -> isLiving;
            case FILTER_PLAYER -> isPlayer;
            case FILTER_ITEM -> entity instanceof net.minecraft.world.entity.item.ItemEntity;
            case FILTER_CITIZEN -> isLiving && IS_CITIZEN_CLASS.get(entity.getClass());
            case FILTER_MOB -> isLiving && entity instanceof net.minecraft.world.entity.Mob;
            default -> true;
        };
    }

    private static byte detectKnownOwnerFilter(String ownerName, String methodName) {
        if (ownerName == null) {
            return -1;
        }
        if ("chinaqianb.wind_bottle.ModEvent".equals(ownerName)) {
            return FILTER_ITEM;
        }
        if ("com.zanghero.machinopolis.compat.scguns.gunner.GunnerBootstrap".equals(ownerName)
                || "com.zanghero.machinopolis.administration.OfficerPassives".equals(ownerName)) {
            return FILTER_CITIZEN;
        }
        if ("com.simibubi.create.content.equipment.armor.CardboardArmorHandler".equals(ownerName)) {
            return FILTER_MOB;
        }
        if ("net.p3pp3rf1y.sophisticatedbackpacks.common.CommonEventHandler".equals(ownerName)
                || "net.p3pp3rf1y.sophisticatedbackpacks.common.EntityBackpackAdditionHandler".equals(ownerName)) {
            return FILTER_LIVING;
        }
        return -1;
    }

    private record UnwrappedListener(EventListener invoker, boolean receiveCanceled) {
    }

    private record Partition(EventListener[] rawSnapshot, long demotionVer,
                             EventListener[] workerListeners, EventListener[] workerInvokers,
                             byte[] workerFilters, boolean[] workerReceiveCanceled,
                             boolean workerNeedsNonLiving, boolean workerNeedsNonPlayerLiving,
                             EventListener[] hostListeners, EventListener[] hostInvokers,
                             byte[] hostFilters, boolean[] hostReceiveCanceled,
                             boolean hostNeedsNonLiving, boolean hostNeedsNonPlayerLiving) {
    }

    /** Diagnostic snapshot for partitioned tick event listeners. */
    public record Stats(int workerListeners, int hostListeners, int demotedListeners,
                        long workerInvocations) {
    }

    private static final class Channel {
        final String label;
        final String eventInternal;
        volatile ListenerList list;
        volatile EventListener solo;
        volatile Partition cached;

        Channel(String label, String eventInternal) {
            this.label = label;
            this.eventInternal = eventInternal;
        }

        void bind(ListenerList l, EventListener s) {
            this.list = l;
            this.solo = s;
            this.cached = null;
        }

        void unbind() {
            this.list = null;
            this.solo = null;
            this.cached = null;
        }

        Partition current() {
            ListenerList l = this.list;
            if (l == null) {
                return null;
            }
            EventListener[] live = l.getListeners();
            long ver = DEMOTION_VERSION.get();
            Partition cur = this.cached;
            if (cur != null && cur.rawSnapshot == live && cur.demotionVer == ver) {
                return cur;
            }
            Partition built = buildPartition(live, ver, this.solo, this.eventInternal);
            this.cached = built;
            return built;
        }
    }

    private static final Set<EventListener> DEMOTED =
        Collections.newSetFromMap(new ConcurrentHashMap<>());
    private static final AtomicLong DEMOTION_VERSION = new AtomicLong(1L);
    private static final AtomicLong WORKER_INVOCATIONS = new AtomicLong();

    private static final Channel ENTITY_PRE = new Channel("EntityTickEvent.Pre", ENTITY_PRE_INTERNAL);
    private static final Channel ENTITY_POST = new Channel("EntityTickEvent.Post", ENTITY_POST_INTERNAL);
    private static final Channel PLAYER_PRE = new Channel("PlayerTickEvent.Pre", PLAYER_PRE_INTERNAL);
    private static final Channel PLAYER_POST = new Channel("PlayerTickEvent.Post", PLAYER_POST_INTERNAL);

    private static volatile Field consumerField;
    private static volatile Field readableField;
    private static volatile Field handlerField;
    private static volatile Field subInfoField;
    private static volatile Field isGenericField;
    private static volatile Field factoryMapField;
    private static volatile java.lang.reflect.Method lockHelperGetReadMap;
    private static volatile boolean fieldsResolved;
    private static final ConcurrentHashMap<Class<?>, java.lang.reflect.Method> FACTORY_CLASS_TO_METHOD =
        new ConcurrentHashMap<>();
    private static volatile Consumer<Entity> prtsPreAccounting;
    private static volatile Consumer<Entity> prtsPostAccounting;

    private EntityTickEventPartitioner() {
    }

    /** Binds live NeoForge Entity/Player tick ListenerLists and PRTS accounting callbacks. */
    public static void bindAll(ListenerList entityPreList, EventListener entityPreSolo,
                               Consumer<Entity> preAccounting,
                               ListenerList entityPostList, EventListener entityPostSolo,
                               Consumer<Entity> postAccounting,
                               ListenerList playerPreList, ListenerList playerPostList) {
        ENTITY_PRE.bind(entityPreList, entityPreSolo);
        ENTITY_POST.bind(entityPostList, entityPostSolo);
        PLAYER_PRE.bind(playerPreList, null);
        PLAYER_POST.bind(playerPostList, null);
        prtsPreAccounting = preAccounting;
        prtsPostAccounting = postAccounting;
    }

    /** Backwards-compatible bind for Post-only callers and unit tests. */
    public static void bind(ListenerList list, EventListener soloListener,
                            Consumer<Entity> prtsAccounting) {
        ENTITY_POST.bind(list, soloListener);
        prtsPostAccounting = prtsAccounting;
    }

    /** Unbinds all listener channels when kernel ownership unsubscribes. */
    public static void unbind() {
        ENTITY_PRE.unbind();
        ENTITY_POST.unbind();
        PLAYER_PRE.unbind();
        PLAYER_POST.unbind();
        prtsPreAccounting = null;
        prtsPostAccounting = null;
    }

    public static boolean hasHostPreListeners() {
        if (!KernelSettings.modParallelFast()) {
            return true;
        }
        Partition part = ENTITY_PRE.current();
        return part == null || part.hostListeners.length > 0;
    }

    /** Runs host-only EntityTickEvent.Pre listeners; returns true if the entity tick is not canceled. */
    public static boolean dispatchHostPreAllowed(Entity entity) {
        if (entity == null) {
            return false;
        }
        if (!KernelSettings.modParallelFast()) {
            return !EventHooks.fireEntityTickPre(entity).isCanceled();
        }
        Partition part = ENTITY_PRE.current();
        if (part == null) {
            return !EventHooks.fireEntityTickPre(entity).isCanceled();
        }
        Consumer<Entity> acc = prtsPreAccounting;
        if (acc != null) {
            acc.accept(entity);
        }
        EventListener[] host = part.hostInvokers;
        if (host.length == 0) {
            return true;
        }
        boolean isLiving = entity instanceof LivingEntity;
        boolean isPlayer = isLiving && entity instanceof Player;
        if (!isLiving && !part.hostNeedsNonLiving) {
            return true;
        }
        if (isLiving && !isPlayer && !part.hostNeedsNonPlayerLiving) {
            return true;
        }
        EntityTickEvent.Pre event = null;
        byte[] filters = part.hostFilters;
        boolean[] recvCanceled = part.hostReceiveCanceled;
        boolean canceled = false;
        for (int i = 0; i < host.length; i++) {
            if (!matchesFilter(filters[i], entity, isLiving, isPlayer)) {
                continue;
            }
            if (canceled && !recvCanceled[i]) {
                continue;
            }
            if (event == null) {
                event = new EntityTickEvent.Pre(entity);
            }
            host[i].invoke(event);
            canceled = event.isCanceled();
        }
        return !canceled;
    }

    /** Runs worker-local EntityTickEvent.Pre listeners on a worker thread; returns true if not canceled. */
    public static boolean dispatchWorkerPreAllowed(Entity entity) {
        if (entity == null || !KernelSettings.modParallelFast()) {
            return true;
        }
        Partition part = ENTITY_PRE.current();
        if (part == null || part.workerInvokers.length == 0) {
            return true;
        }
        boolean isLiving = entity instanceof LivingEntity;
        boolean isPlayer = isLiving && entity instanceof Player;
        if (!isLiving && !part.workerNeedsNonLiving) {
            return true;
        }
        if (isLiving && !isPlayer && !part.workerNeedsNonPlayerLiving) {
            return true;
        }
        EntityTickEvent.Pre event = null;
        EventListener[] rawListeners = part.workerListeners;
        EventListener[] invokers = part.workerInvokers;
        byte[] filters = part.workerFilters;
        boolean[] recvCanceled = part.workerReceiveCanceled;
        boolean canceled = false;
        for (int i = 0; i < invokers.length; i++) {
            if (!matchesFilter(filters[i], entity, isLiving, isPlayer)) {
                continue;
            }
            if (canceled && !recvCanceled[i]) {
                continue;
            }
            if (event == null) {
                event = new EntityTickEvent.Pre(entity);
            }
            try {
                invokers[i].invoke(event);
                canceled = event.isCanceled();
            } catch (Throwable fault) {
                demoteListener(ENTITY_PRE, rawListeners[i], fault);
            }
        }
        if (event != null) {
            WORKER_INVOCATIONS.incrementAndGet();
        }
        return !canceled;
    }

    /** Executes worker-local EntityTickEvent.Post listeners on the calling worker thread. */
    public static void dispatchWorkerPost(Entity entity) {
        if (entity == null || !KernelSettings.modParallelFast()) {
            return;
        }
        Partition part = ENTITY_POST.current();
        if (part == null || part.workerInvokers.length == 0) {
            return;
        }
        boolean isLiving = entity instanceof LivingEntity;
        boolean isPlayer = isLiving && entity instanceof Player;
        if (!isLiving && !part.workerNeedsNonLiving) {
            return;
        }
        if (isLiving && !isPlayer && !part.workerNeedsNonPlayerLiving) {
            return;
        }
        EntityTickEvent.Post event = null;
        EventListener[] rawListeners = part.workerListeners;
        EventListener[] invokers = part.workerInvokers;
        byte[] filters = part.workerFilters;
        for (int i = 0; i < invokers.length; i++) {
            if (!matchesFilter(filters[i], entity, isLiving, isPlayer)) {
                continue;
            }
            if (event == null) {
                event = new EntityTickEvent.Post(entity);
            }
            try {
                invokers[i].invoke(event);
            } catch (Throwable fault) {
                demoteListener(ENTITY_POST, rawListeners[i], fault);
            }
        }
        if (event != null) {
            WORKER_INVOCATIONS.incrementAndGet();
        }
    }

    /** True when at least one non-PRTS Post listener still requires server-thread replay. */
    public static boolean hasHostPostListeners() {
        if (!KernelSettings.modParallelFast()) {
            return true;
        }
        Partition part = ENTITY_POST.current();
        return part == null || part.hostListeners.length > 0;
    }

    /** True when {@code entity} matches at least one host-serial EntityTickEvent.Post listener. */
    public static boolean entityNeedsHostPost(Entity entity) {
        if (entity == null) {
            return false;
        }
        if (!KernelSettings.modParallelFast()) {
            return true;
        }
        Partition part = ENTITY_POST.current();
        if (part == null) {
            return true;
        }
        EventListener[] host = part.hostListeners;
        if (host.length == 0) {
            return false;
        }
        boolean isLiving = entity instanceof LivingEntity;
        boolean isPlayer = isLiving && entity instanceof Player;
        if (!isLiving && !part.hostNeedsNonLiving) {
            return false;
        }
        if (isLiving && !isPlayer && !part.hostNeedsNonPlayerLiving) {
            return false;
        }
        byte[] filters = part.hostFilters;
        for (int i = 0; i < filters.length; i++) {
            if (matchesFilter(filters[i], entity, isLiving, isPlayer)) {
                return true;
            }
        }
        return false;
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
        Partition part = ENTITY_POST.current();
        if (part == null) {
            EventHooks.fireEntityTickPost(entity);
            return;
        }
        Consumer<Entity> accounting = prtsPostAccounting;
        if (accounting != null) {
            accounting.accept(entity);
        }
        EventListener[] host = part.hostInvokers;
        if (host.length == 0) {
            return;
        }
        boolean isLiving = entity instanceof LivingEntity;
        boolean isPlayer = isLiving && entity instanceof Player;
        if (!isLiving && !part.hostNeedsNonLiving) {
            return;
        }
        if (isLiving && !isPlayer && !part.hostNeedsNonPlayerLiving) {
            return;
        }
        byte[] filters = part.hostFilters;
        EntityTickEvent.Post event = null;
        for (int i = 0; i < host.length; i++) {
            if (matchesFilter(filters[i], entity, isLiving, isPlayer)) {
                if (event == null) {
                    event = new EntityTickEvent.Post(entity);
                }
                host[i].invoke(event);
            }
        }
    }

    public static boolean hasHostPlayerPreListeners() {
        if (!KernelSettings.modParallelFast()) {
            return true;
        }
        Partition part = PLAYER_PRE.current();
        return part == null || part.hostListeners.length > 0;
    }

    public static void dispatchWorkerPlayerPre(Player player) {
        if (player == null || !KernelSettings.modParallelFast()) {
            return;
        }
        Partition part = PLAYER_PRE.current();
        if (part == null || part.workerInvokers.length == 0) {
            return;
        }
        invokeWorkerListeners(PLAYER_PRE, part.workerListeners, part.workerInvokers, new PlayerTickEvent.Pre(player));
    }

    public static void dispatchHostPlayerPre(Player player) {
        if (player == null) {
            return;
        }
        Partition part = PLAYER_PRE.current();
        if (part == null) {
            NeoForge.EVENT_BUS.post(new PlayerTickEvent.Pre(player));
            return;
        }
        EventListener[] host = part.hostInvokers;
        if (host.length == 0) {
            return;
        }
        PlayerTickEvent.Pre event = new PlayerTickEvent.Pre(player);
        for (int i = 0; i < host.length; i++) {
            host[i].invoke(event);
        }
    }

    public static boolean hasHostPlayerPostListeners() {
        if (!KernelSettings.modParallelFast()) {
            return true;
        }
        Partition part = PLAYER_POST.current();
        return part == null || part.hostListeners.length > 0;
    }

    public static void dispatchWorkerPlayerPost(Player player) {
        if (player == null || !KernelSettings.modParallelFast()) {
            return;
        }
        Partition part = PLAYER_POST.current();
        if (part == null || part.workerInvokers.length == 0) {
            return;
        }
        invokeWorkerListeners(PLAYER_POST, part.workerListeners, part.workerInvokers, new PlayerTickEvent.Post(player));
    }

    public static void dispatchHostPlayerPost(Player player) {
        if (player == null) {
            return;
        }
        Partition part = PLAYER_POST.current();
        if (part == null) {
            NeoForge.EVENT_BUS.post(new PlayerTickEvent.Post(player));
            return;
        }
        EventListener[] host = part.hostInvokers;
        if (host.length == 0) {
            return;
        }
        PlayerTickEvent.Post event = new PlayerTickEvent.Post(player);
        for (int i = 0; i < host.length; i++) {
            host[i].invoke(event);
        }
    }

    /** Returns live diagnostic counts for worker vs host partitioned EntityTickEvent.Post listeners. */
    public static Stats stats() {
        Partition part = ENTITY_POST.current();
        if (part == null) {
            return new Stats(0, 0, DEMOTED.size(), WORKER_INVOCATIONS.get());
        }
        return new Stats(part.workerListeners.length, part.hostListeners.length,
            DEMOTED.size(), WORKER_INVOCATIONS.get());
    }

    static boolean isListenerWorkerSafe(EventListener listener) {
        return isListenerWorkerSafe(listener, ENTITY_POST_INTERNAL);
    }

    static boolean isListenerWorkerSafe(EventListener listener, String eventInternal) {
        if (listener == null || DEMOTED.contains(listener)) {
            return false;
        }
        ensureFields();
        if (listener instanceof ConsumerEventHandler) {
            return classifyConsumerHandler(listener, eventInternal);
        }
        String clsName = listener.getClass().getName();
        if ("net.neoforged.bus.SubscribeEventListener".equals(clsName)) {
            return classifySubscribeListener(listener, eventInternal);
        }
        if (clsName.startsWith("net.neoforged.bus.EventListenerFactory$")) {
            return classifyFactoryListener(listener, eventInternal);
        }
        return false;
    }

    private static void invokeWorkerListeners(Channel ch, EventListener[] rawListeners,
                                              EventListener[] invokers, Event event) {
        for (int i = 0; i < invokers.length; i++) {
            try {
                invokers[i].invoke(event);
            } catch (Throwable fault) {
                demoteListener(ch, rawListeners[i], fault);
            }
        }
        WORKER_INVOCATIONS.incrementAndGet();
    }

    /** Unwraps non-generic SubscribeEventListener wrappers once at partition build time so hot
     * tick dispatch invokes the compiled handler directly without per-tick annotation reflection. */
    static UnwrappedListener unwrapSubscribeListener(EventListener listener) {
        if (listener == null || !"net.neoforged.bus.SubscribeEventListener".equals(listener.getClass().getName())) {
            return new UnwrappedListener(listener, true);
        }
        ensureFields();
        Field hf = handlerField;
        Field sf = subInfoField;
        Field gf = isGenericField;
        if (hf == null || sf == null) {
            return new UnwrappedListener(listener, true);
        }
        try {
            if (gf != null && gf.getBoolean(listener)) {
                return new UnwrappedListener(listener, true);
            }
            Object inner = hf.get(listener);
            if (!(inner instanceof EventListener innerListener)) {
                return new UnwrappedListener(listener, true);
            }
            Object sub = sf.get(listener);
            boolean recv = sub instanceof net.neoforged.bus.api.SubscribeEvent se && se.receiveCanceled();
            return new UnwrappedListener(innerListener, recv);
        } catch (Throwable ignored) {
            return new UnwrappedListener(listener, true);
        }
    }

    private static Partition buildPartition(EventListener[] live, long ver,
                                            EventListener solo, String eventInternal) {
        boolean isEntityEvent = ENTITY_PRE_INTERNAL.equals(eventInternal)
            || ENTITY_POST_INTERNAL.equals(eventInternal);
        List<EventListener> worker = new ArrayList<>(live.length);
        List<EventListener> workerInv = new ArrayList<>(live.length);
        List<Byte> workerFilterList = new ArrayList<>(live.length);
        List<Boolean> workerRecvList = new ArrayList<>(live.length);
        List<EventListener> host = new ArrayList<>(live.length);
        List<EventListener> hostInv = new ArrayList<>(live.length);
        List<Byte> hostFilterList = new ArrayList<>(live.length);
        List<Boolean> hostRecvList = new ArrayList<>(live.length);
        boolean workerNeedsNonLiving = false;
        boolean workerNeedsNonPlayerLiving = false;
        boolean hostNeedsNonLiving = false;
        boolean hostNeedsNonPlayerLiving = false;
        for (int i = 0; i < live.length; i++) {
            EventListener listener = live[i];
            if (listener == null || listener == solo) {
                continue;
            }
            byte filter = isEntityEvent ? detectListenerEntityFilter(listener, eventInternal) : FILTER_ANY;
            UnwrappedListener unwrapped = unwrapSubscribeListener(listener);
            if (isListenerWorkerSafe(listener, eventInternal)) {
                worker.add(listener);
                workerInv.add(unwrapped.invoker);
                workerFilterList.add(filter);
                workerRecvList.add(unwrapped.receiveCanceled);
                if (filter == FILTER_ANY) {
                    workerNeedsNonLiving = true;
                    workerNeedsNonPlayerLiving = true;
                } else if (filter == FILTER_ITEM) {
                    workerNeedsNonLiving = true;
                } else if (filter == FILTER_LIVING || filter == FILTER_CITIZEN || filter == FILTER_MOB) {
                    workerNeedsNonPlayerLiving = true;
                }
            } else {
                host.add(listener);
                hostInv.add(unwrapped.invoker);
                hostFilterList.add(filter);
                hostRecvList.add(unwrapped.receiveCanceled);
                if (filter == FILTER_ANY) {
                    hostNeedsNonLiving = true;
                    hostNeedsNonPlayerLiving = true;
                } else if (filter == FILTER_ITEM) {
                    hostNeedsNonLiving = true;
                } else if (filter == FILTER_LIVING || filter == FILTER_CITIZEN || filter == FILTER_MOB) {
                    hostNeedsNonPlayerLiving = true;
                }
            }
        }
        return new Partition(
            live, ver,
            worker.isEmpty() ? EMPTY : worker.toArray(new EventListener[0]),
            workerInv.isEmpty() ? EMPTY : workerInv.toArray(new EventListener[0]),
            toByteArray(workerFilterList),
            toBooleanArray(workerRecvList),
            workerNeedsNonLiving, workerNeedsNonPlayerLiving,
            host.isEmpty() ? EMPTY : host.toArray(new EventListener[0]),
            hostInv.isEmpty() ? EMPTY : hostInv.toArray(new EventListener[0]),
            toByteArray(hostFilterList),
            toBooleanArray(hostRecvList),
            hostNeedsNonLiving, hostNeedsNonPlayerLiving);
    }

    private static boolean[] toBooleanArray(List<Boolean> list) {
        if (list.isEmpty()) {
            return EMPTY_BOOLEANS;
        }
        boolean[] out = new boolean[list.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = list.get(i);
        }
        return out;
    }

    private static byte[] toByteArray(List<Byte> list) {
        if (list.isEmpty()) {
            return EMPTY_FILTERS;
        }
        byte[] out = new byte[list.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = list.get(i);
        }
        return out;
    }

    private static byte toFilterCode(RuntimeClassSafetyAnalyzer.EntityTargetFilter f) {
        if (f == RuntimeClassSafetyAnalyzer.EntityTargetFilter.PLAYER_ONLY) {
            return FILTER_PLAYER;
        }
        if (f == RuntimeClassSafetyAnalyzer.EntityTargetFilter.LIVING_ONLY) {
            return FILTER_LIVING;
        }
        return FILTER_ANY;
    }

    private static byte detectListenerEntityFilter(EventListener listener, String eventInternal) {
        ensureFields();
        try {
            if (listener instanceof ConsumerEventHandler) {
                Field cf = consumerField;
                if (cf == null) {
                    return FILTER_ANY;
                }
                Object consumer = cf.get(listener);
                if (consumer == null) {
                    return FILTER_ANY;
                }
                Class<?> consumerClass = consumer.getClass();
                String name = consumerClass.getName();
                int lambdaIdx = name.indexOf("$$Lambda");
                if (lambdaIdx > 0) {
                    String ownerName = name.substring(0, lambdaIdx);
                    byte known = detectKnownOwnerFilter(ownerName, null);
                    if (known >= 0) {
                        return known;
                    }
                    Class<?> owner = Class.forName(ownerName, false, consumerClass.getClassLoader());
                    return toFilterCode(RuntimeClassSafetyAnalyzer.detectEntityTargetFilter(
                        owner, null, null, eventInternal));
                }
                byte known = detectKnownOwnerFilter(name, "accept");
                if (known >= 0) {
                    return known;
                }
                return toFilterCode(RuntimeClassSafetyAnalyzer.detectEntityTargetFilter(
                    consumerClass, "accept", "(Ljava/lang/Object;)V", eventInternal));
            }
            String clsName = listener.getClass().getName();
            if ("net.neoforged.bus.SubscribeEventListener".equals(clsName)) {
                Field rf = readableField;
                if (rf == null || !(rf.get(listener) instanceof String readable)) {
                    return FILTER_ANY;
                }
                int descStart = readable.indexOf('(');
                if (descStart <= 0) {
                    return FILTER_ANY;
                }
                String desc = readable.substring(descStart).trim();
                String beforeParen = readable.substring(0, descStart).trim();
                int spaceBeforeMethod = beforeParen.lastIndexOf(' ');
                String lastToken = spaceBeforeMethod >= 0
                    ? beforeParen.substring(spaceBeforeMethod + 1).trim() : beforeParen;
                int dotInToken = lastToken.lastIndexOf('.');
                String className;
                String methodName;
                if (dotInToken > 0) {
                    className = lastToken.substring(0, dotInToken);
                    methodName = lastToken.substring(dotInToken + 1);
                } else if (spaceBeforeMethod > 0) {
                    methodName = lastToken;
                    className = extractClassName(beforeParen.substring(0, spaceBeforeMethod).trim());
                } else {
                    return FILTER_ANY;
                }
                if (className == null || className.isEmpty() || methodName.isEmpty()) {
                    return FILTER_ANY;
                }
                byte known = detectKnownOwnerFilter(className, methodName);
                if (known >= 0) {
                    return known;
                }
                Class<?> owner = Class.forName(className, false, resolveLoader(listener));
                return toFilterCode(RuntimeClassSafetyAnalyzer.detectEntityTargetFilter(
                    owner, methodName, desc.startsWith("(") && desc.contains(";)") ? desc : null, eventInternal));
            }
            if (clsName.startsWith("net.neoforged.bus.EventListenerFactory$")) {
                Class<?> hiddenClass = listener.getClass();
                java.lang.reflect.Method target = FACTORY_CLASS_TO_METHOD.get(hiddenClass);
                if (target == null) {
                    refreshFactoryMethodIndex();
                    target = FACTORY_CLASS_TO_METHOD.get(hiddenClass);
                }
                if (target == null) {
                    return FILTER_ANY;
                }
                byte known = detectKnownOwnerFilter(target.getDeclaringClass().getName(), target.getName());
                if (known >= 0) {
                    return known;
                }
                String desc = org.objectweb.asm.Type.getMethodDescriptor(target);
                return toFilterCode(RuntimeClassSafetyAnalyzer.detectEntityTargetFilter(
                    target.getDeclaringClass(), target.getName(), desc, eventInternal));
            }
        } catch (Throwable ignored) {
        }
        return FILTER_ANY;
    }

    private static boolean isKnownHostOnlyEventOwner(String ownerName) {
        return ownerName != null
            && (ownerName.startsWith("dev.ftb.mods.ftbquests.")
                || ownerName.startsWith("dev.architectury.event."));
    }

    static boolean isVerifiedWorkerLocalEventMethod(String ownerName, String methodName,
                                                    String eventInternal) {
        if (ownerName == null || eventInternal == null) {
            return false;
        }
        if (ENTITY_POST_INTERNAL.equals(eventInternal)) {
            if ("com.illusivesoulworks.caelus.CaelusNeoForgeMod".equals(ownerName)) {
                return true;
            }
            if ("twilightforest.events.TravellersGearEvents".equals(ownerName)) {
                return methodName == null || "updateOtherModifiers".equals(methodName);
            }
            if ("com.github.alexthe666.alexsmobs.event.ServerEvents".equals(ownerName)) {
                return methodName == null || "onLivingTick".equals(methodName);
            }
            if ("com.zanghero.peplus.gameplay.ModuleEvents".equals(ownerName)) {
                return methodName == null || "onEntityTick".equals(methodName);
            }
            if ("net.p3pp3rf1y.sophisticatedbackpacks.common.EntityBackpackAdditionHandler".equals(ownerName)
                    || "net.p3pp3rf1y.sophisticatedbackpacks.common.CommonEventHandler".equals(ownerName)) {
                return methodName == null || "onLivingUpdate".equals(methodName);
            }
        }
        if (ENTITY_PRE_INTERNAL.equals(eventInternal)) {
            if ("com.simibubi.create.content.equipment.armor.DivingBootsItem".equals(ownerName)) {
                return methodName == null || "accelerateDescentUnderwater".equals(methodName);
            }
            if ("com.pedrorok.hypertube.events.ModServerEvents".equals(ownerName)) {
                return methodName == null || "onEntityTick".equals(methodName);
            }
        }
        return false;
    }

    private static boolean classifyConsumerHandler(EventListener listener, String eventInternal) {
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
            if (isKnownHostOnlyEventOwner(name)) {
                return false;
            }
            int lambdaIdx = name.indexOf("$$Lambda");
            if (lambdaIdx > 0) {
                String ownerName = name.substring(0, lambdaIdx);
                if (isKnownHostOnlyEventOwner(ownerName)) {
                    return false;
                }
                if (isVerifiedWorkerLocalEventMethod(ownerName, null, eventInternal)) {
                    return true;
                }
                Class<?> owner = Class.forName(ownerName, false, consumerClass.getClassLoader());
                return RuntimeClassSafetyAnalyzer.areEventMethodsStatelessLocal(owner, eventInternal);
            }
            return RuntimeClassSafetyAnalyzer.isEventMethodStatelessLocal(
                consumerClass, "accept", "(Ljava/lang/Object;)V");
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean classifyFactoryListener(EventListener listener, String eventInternal) {
        Class<?> hiddenClass = listener.getClass();
        java.lang.reflect.Method target = FACTORY_CLASS_TO_METHOD.get(hiddenClass);
        if (target == null) {
            refreshFactoryMethodIndex();
            target = FACTORY_CLASS_TO_METHOD.get(hiddenClass);
        }
        if (target == null || isKnownHostOnlyEventOwner(target.getDeclaringClass().getName())) {
            return false;
        }
        if (isVerifiedWorkerLocalEventMethod(
                target.getDeclaringClass().getName(), target.getName(), eventInternal)) {
            return true;
        }
        try {
            String desc = org.objectweb.asm.Type.getMethodDescriptor(target);
            return RuntimeClassSafetyAnalyzer.isEventMethodStatelessLocal(
                target.getDeclaringClass(), target.getName(), desc);
        } catch (Throwable ignored) {
            return false;
        }
    }

    @SuppressWarnings("unchecked")
    private static void refreshFactoryMethodIndex() {
        Field fm = factoryMapField;
        java.lang.reflect.Method readMapMethod = lockHelperGetReadMap;
        if (fm == null || readMapMethod == null) {
            return;
        }
        try {
            Object helper = fm.get(null);
            if (helper == null) {
                return;
            }
            Object rawMap = readMapMethod.invoke(helper);
            if (!(rawMap instanceof java.util.Map<?, ?> map)) {
                return;
            }
            for (var entry : map.entrySet()) {
                if (entry.getKey() instanceof java.lang.reflect.Method m
                        && entry.getValue() instanceof java.lang.invoke.MethodHandle mh) {
                    Class<?> ret = mh.type().returnType();
                    if (ret != null) {
                        FACTORY_CLASS_TO_METHOD.putIfAbsent(ret, m);
                    }
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static boolean classifySubscribeListener(EventListener listener, String eventInternal) {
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
            String desc = readable.substring(descStart).trim();
            String beforeParen = readable.substring(0, descStart).trim();
            String className;
            String methodName;
            int spaceBeforeMethod = beforeParen.lastIndexOf(' ');
            String lastToken = spaceBeforeMethod >= 0
                ? beforeParen.substring(spaceBeforeMethod + 1).trim() : beforeParen;
            int dotInToken = lastToken.lastIndexOf('.');
            if (dotInToken > 0) {
                className = lastToken.substring(0, dotInToken);
                methodName = lastToken.substring(dotInToken + 1);
            } else if (spaceBeforeMethod > 0) {
                methodName = lastToken;
                className = extractClassName(beforeParen.substring(0, spaceBeforeMethod).trim());
            } else {
                return false;
            }
            if (className == null || className.isEmpty() || methodName.isEmpty()
                || isKnownHostOnlyEventOwner(className)) {
                return false;
            }
            if (isVerifiedWorkerLocalEventMethod(className, methodName, eventInternal)) {
                return true;
            }
            ClassLoader loader = resolveLoader(listener);
            Class<?> owner = Class.forName(className, false, loader);
            if (desc.startsWith("(") && desc.contains(";)")) {
                return RuntimeClassSafetyAnalyzer.isEventMethodStatelessLocal(owner, methodName, desc);
            }
            return RuntimeClassSafetyAnalyzer.isEventMethodStatelessLocalByEvent(
                owner, methodName, eventInternal);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static String extractClassName(String prefix) {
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

    private static void demoteListener(Channel ch, EventListener listener, Throwable fault) {
        if (DEMOTED.add(listener)) {
            DEMOTION_VERSION.incrementAndGet();
            ch.cached = null;
            ModCircuitBreaker.recordFailure("event:" + listener.getClass().getSimpleName(),
                ModDomain.Kind.ENTITY, ModDomain.Tier.L1_LANE, fault);
            LOGGER.warn("[PRTS-event] demoted {} listener {} to server thread after worker fault: {}",
                ch.label, listener, fault.toString());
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
            Field sf = subCls.getDeclaredField("subInfo");
            sf.setAccessible(true);
            subInfoField = sf;
            try {
                Field gf = subCls.getDeclaredField("isGeneric");
                gf.setAccessible(true);
                isGenericField = gf;
            } catch (NoSuchFieldException ignored) {
            }
        } catch (Throwable ignored) {
        }
        try {
            Class<?> factoryCls = Class.forName("net.neoforged.bus.EventListenerFactory");
            Field fmf = factoryCls.getDeclaredField("eventListenerFactories");
            fmf.setAccessible(true);
            factoryMapField = fmf;
            Class<?> lockHelperCls = Class.forName("net.neoforged.bus.LockHelper");
            java.lang.reflect.Method rmm = lockHelperCls.getDeclaredMethod("getReadMap");
            rmm.setAccessible(true);
            lockHelperGetReadMap = rmm;
        } catch (Throwable ignored) {
        }
        fieldsResolved = true;
    }
}
