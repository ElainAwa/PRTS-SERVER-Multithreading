/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.modcompat;

import io.izzel.arclight.common.prts.kernel.auth.OwnerUnitPermit;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.RegisteredListener;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static io.izzel.arclight.common.prts.kernel.domain.modcompat.ModDomain.Kind.*;
import static io.izzel.arclight.common.prts.kernel.domain.modcompat.ModDomain.Tier.*;
import static org.junit.jupiter.api.Assertions.*;

class ModPolicyTest {
    @AfterEach
    void clear() {
        ModCircuitBreaker.resetForTests();
        ModIdentityResolver.resetForTests();
        ModEventAndPluginRouter.resetForTests();
    }

    @Test
    void reloadReplacesOperatorGrantsAndKeepsManualGrants(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("topology.yml");
        int builtins = ModTopologyRuleRegistry.ruleCount();
        ModEventAndPluginRouter.admitPlugin("Manual");
        Files.writeString(file, """
            admitted-plugins: [TestPlugin]
            safe-shared-libraries: [examplelib]
            l0-pinned-packages: [example.block]
            rules:
              lane:
                package-prefix: example.machine.
                tier: L1_LANE
            """);
        try {
            ModTopologyRuleRegistry.reloadFromYaml(file);
            ModTopologyRuleRegistry.reloadFromYaml(file);
            assertEquals(builtins + 1, ModTopologyRuleRegistry.ruleCount());
            assertTrue(ModTopologyRuleRegistry.isPinnedL0Package("example.block.Machine"));
            assertTrue(ModEventAndPluginRouter.isPluginAdmitted("TESTPLUGIN"));
            assertTrue(ModIdentityResolver.isWhitelistedSharedLibrary("examplelib", null));
            Files.writeString(file, "rules: [");
            ModTopologyRuleRegistry.reloadFromYaml(file);
            assertEquals(builtins + 1, ModTopologyRuleRegistry.ruleCount());
            assertTrue(ModEventAndPluginRouter.isPluginAdmitted("testplugin"));
            Files.delete(file);
            ModTopologyRuleRegistry.reloadFromYaml(file);
            assertEquals(builtins, ModTopologyRuleRegistry.ruleCount());
            assertFalse(ModTopologyRuleRegistry.isPinnedL0Package("example.block.Machine"));
            assertFalse(ModEventAndPluginRouter.isPluginAdmitted("testplugin"));
            assertFalse(ModIdentityResolver.isWhitelistedSharedLibrary("examplelib", null));
            assertTrue(ModEventAndPluginRouter.isPluginAdmitted("manual"));
        } finally {
            ModTopologyRuleRegistry.resetForTests();
        }
    }

    @Test
    void networkIdsTrackIdentityAcrossMutations() {
        var first = new java.util.ArrayList<Integer>();
        var other = new java.util.ArrayList<Integer>();
        long id = ModTopologyRuleRegistry.stableObjectId(first);
        long otherId = ModTopologyRuleRegistry.stableObjectId(other);
        first.add(42);
        assertAll(
            () -> assertNotEquals(id, otherId),
            () -> assertEquals(id, ModTopologyRuleRegistry.stableObjectId(first)));
    }

    @Test
    void firstConcurrentNetworkLookupPublishesOneId() throws Exception {
        Object network = new Object() {
            @Override
            public int hashCode() {
                throw new AssertionError("Network lookup must not call mod code");
            }
        };
        var barrier = new java.util.concurrent.CyclicBarrier(8);
        try (var executor = Executors.newFixedThreadPool(8)) {
            var calls = new java.util.ArrayList<java.util.concurrent.Future<Long>>();
            for (int i = 0; i < 8; i++) {
                calls.add(executor.submit(() -> {
                    barrier.await(5, java.util.concurrent.TimeUnit.SECONDS);
                    return ModTopologyRuleRegistry.stableObjectId(network);
                }));
            }
            long expected = calls.getFirst().get();
            for (var call : calls) {
                assertEquals(expected, call.get().longValue());
            }
        }
    }

    public UUID getFrequency() {
        return new UUID(0, 7);
    }

    @Test
    void crossDimensionValueKeysUseTheSameMutex() {
        assertTrue(ModTopologyRuleRegistry.hasZeroAccessorChain(getClass()));
        ModTopologyRuleRegistry.registerRule(new ModTopologyRuleRegistry.Rule(
            "frequency", getClass().getName(), "", new String[]{"getFrequency()"},
            "test", 1, true, "", L1_5_TOPOLOGY));
        try {
            assertFalse(ModTopologyRuleRegistry.hasZeroAccessorChain(getClass()));
            String key = ModTopologyRuleRegistry.resolve(this, "world", null, 0, CENTRAL_HUB).processMutexKey();
            assertEquals("topo:test:" + getFrequency(), key);
            assertEquals(key, ModTopologyRuleRegistry.resolve(this, "nether", null, 0, CENTRAL_HUB).processMutexKey());
        } finally {
            ModTopologyRuleRegistry.resetForTests();
        }
    }

    @Test
    void mostRecentlyRegisteredRuleWinsAcrossReloads(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("topology.yml");
        Files.writeString(file, """
            rules:
              test:
                base-class: %s
                fixed-key: yaml
                tier: L1_LANE
            """.formatted(getClass().getName()));
        try {
            ModTopologyRuleRegistry.reloadFromYaml(file);
            assertEquals("lane:yaml", lane());
            ModTopologyRuleRegistry.registerRule(new ModTopologyRuleRegistry.Rule(
                "manual", getClass().getName(), "", new String[0], "test", 1, true, "manual", L1_LANE));
            assertEquals("lane:manual", lane());
            assertTrue(ModTopologyRuleRegistry.hasZeroAccessorChain(getClass()));
            ModTopologyRuleRegistry.reloadFromYaml(file);
            assertEquals("lane:yaml", lane());
            Files.delete(file);
            ModTopologyRuleRegistry.reloadFromYaml(file);
            assertEquals("lane:manual", lane());
        } finally {
            ModTopologyRuleRegistry.resetForTests();
        }
    }

    private String lane() {
        return ModTopologyRuleRegistry.resolve(this, "world", null, 0, CENTRAL_HUB).topologyKey();
    }

    @Test
    void concurrentReportsShareOneEntryPerDomain() throws Exception {
        try (var executor = Executors.newFixedThreadPool(8)) {
            var calls = new java.util.ArrayList<java.util.concurrent.Future<?>>();
            for (int i = 0; i < 3; i++) {
                for (var domain : List.of(BLOCK_ENTITY, ENTITY, RANDOM_TICK)) {
                    calls.add(executor.submit(() -> ModCircuitBreaker.recordFailure("test", domain,
                        L1_LANE, new RuntimeException())));
                }
            }
            for (var call : calls) {
                call.get();
            }
        }
        assertEquals(3, ModCircuitBreaker.snapshot().totalDemotions());
        assertEquals(L0_MAIN, ModCircuitBreaker.effectiveTier("test", ENTITY, L2_REGION));
        assertEquals(L2_REGION, ModCircuitBreaker.effectiveTier("test", CENTRAL_HUB, L2_REGION));
    }

    @Test
    void probesKeepIndependentCooldowns() {
        for (String group : List.of("first", "second")) {
            long tick = group.equals("first") ? 1 : 501;
            for (int limit : new int[]{8, 8, 8, 12, 12, 12}) {
                for (int i = 0; i < limit; i++) {
                    ModCircuitBreaker.recordCrossIslandConflict(group, ENTITY, L1_5_TOPOLOGY, tick);
                }
                tick += ModCircuitBreaker.CONFLICT_WINDOW_TICKS;
            }
            assertEquals(L1_LANE, ModCircuitBreaker.effectiveTier(group, ENTITY, L2_REGION));
        }
        ModCircuitBreaker.onServerTick(1401);
        assertEquals(L1_5_TOPOLOGY, ModCircuitBreaker.effectiveTier("first", ENTITY, L2_REGION));
        assertEquals(L1_LANE, ModCircuitBreaker.effectiveTier("second", ENTITY, L2_REGION));
        ModCircuitBreaker.onServerTick(1901);
        assertEquals(L1_5_TOPOLOGY, ModCircuitBreaker.effectiveTier("second", ENTITY, L2_REGION));
    }

    @Test
    void concurrentLaneMergesRetainEveryEdge() throws Exception {
        try (var executor = Executors.newFixedThreadPool(8)) {
            var calls = new java.util.ArrayList<java.util.concurrent.Future<?>>();
            for (int i = 0; i < 128; i++) {
                int index = i;
                calls.add(executor.submit(() -> ModIdentityResolver.recordStatefulCrossModEdge(
                    "test" + index, "test" + (index + 1), null)));
            }
            for (var call : calls) {
                call.get();
            }
        }
        for (int i = 1; i <= 128; i++) {
            assertEquals(ModIdentityResolver.laneGroupOfMod("test0"), ModIdentityResolver.laneGroupOfMod("test" + i));
        }
    }

    private static RegisteredListener listener(String name, AtomicBoolean enabled, Runnable body) {
        Plugin plugin = (Plugin) Proxy.newProxyInstance(Plugin.class.getClassLoader(), new Class<?>[]{Plugin.class},
            (proxy, method, args) -> switch (method.getName()) {
                case "getName" -> name;
                case "isEnabled" -> enabled.get();
                default -> throw new UnsupportedOperationException(method.getName());
            });
        return new RegisteredListener(new Listener() {}, (ignored, event) -> body.run(),
            EventPriority.NORMAL, plugin, false);
    }

    @Test
    void dispatchOnlyInvokesTheAdmittedSnapshot() {
        HandlerList original = new HandlerList();
        HandlerList changed = new HandlerList();
        AtomicInteger reads = new AtomicInteger();
        AtomicInteger calls = new AtomicInteger();
        AtomicBoolean enabled = new AtomicBoolean();
        original.register(listener("Admitted", new AtomicBoolean(true), () -> {
            calls.incrementAndGet();
            enabled.set(true);
        }));
        original.register(listener("Other", enabled, () -> calls.addAndGet(10)));
        changed.register(listener("Other", new AtomicBoolean(true), () -> calls.addAndGet(100)));
        Event event = new Event() {
            @Override
            public HandlerList getHandlers() {
                return reads.getAndIncrement() == 0 ? original : changed;
            }
        };
        ModEventAndPluginRouter.admitPlugin("Admitted");
        OwnerUnitPermit.enter("test");
        try {
            OwnerUnitPermit.bindLease("outer");
            assertTrue(ModEventAndPluginRouter.tryDispatchInPluginLane(event));
            assertEquals(1, reads.get());
            assertEquals(1, calls.get());
            assertEquals("outer", OwnerUnitPermit.leasedDomain());
            assertFalse(ModEventAndPluginRouter.tryDispatchInPluginLane(event));
            assertEquals(1, calls.get());
        } finally {
            OwnerUnitPermit.exit();
        }
    }
}
