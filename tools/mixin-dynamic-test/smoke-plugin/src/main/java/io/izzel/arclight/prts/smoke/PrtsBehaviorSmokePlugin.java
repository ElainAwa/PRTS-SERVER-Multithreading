package io.izzel.arclight.prts.smoke;

import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.type.Bed;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Item;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Villager;
import org.bukkit.entity.Zombie;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.world.WorldSaveEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Out-of-tree real-tick behavior regression smoke harness.
 * Strictly driven by Bukkit's real server tick scheduler (never invokes MinecraftServer.tickServer).
 */
public final class PrtsBehaviorSmokePlugin extends JavaPlugin implements Listener {

    private String profile;
    private Path outputPath;
    private World world;
    private Object serverLevel;
    private ClassLoader nmsLoader;
    private BukkitTask driverTask;
    private int tickStep = 0;
    private int stage = 0;
    private int stageTick = 0;
    private boolean finished = false;

    private final List<Map<String, Object>> scenarios = new ArrayList<>();

    // S-1 state
    private final List<Villager> s1Villagers = new ArrayList<>();
    private final List<Location> s1InitialLocs = new ArrayList<>();
    private int s1SpawnX;
    private int s1SpawnY;
    private int s1SpawnZ;

    // S-2 state
    private int s2LoadedCount = 0;
    private int s2UnloadedCount = 0;

    // S-4 state
    private final List<Mob> s4Mobs = new ArrayList<>();
    private int s4InitialSubs = 0;
    private int s4CandidatesOnMidBlock = 0;
    private boolean s4RecomputeInvoked = false;

    // S-3 state
    private Object s3ArmBe;
    private Object s3Input0Depot;
    private Object s3Input1Depot;
    private Object s3OutputDepot;
    private double s3ArmSpeed = 0.0;
    private Object s3VaultController;
    private Object s3PackagerA;
    private Object s3PackagerB;
    private Object s3RepackagerC;
    private int s3PackagesCreated = 0;
    private int s3UnwrapsSucceeded = 0;
    private boolean s3ConcurrentBurstDone = false;
    private boolean s3ConcurrentBurstOk = false;
    private String s3ConcurrentError = "";

    // S-6 state
    private final List<Villager> s6Villagers = new ArrayList<>();
    private long s6DagBefore = 0;

    private Object saveRuntime;
    private Object minecraftServer;
    private Method saveEverything;
    private long initialCompletions;
    private int periodicTicks;
    private boolean nestedSave;
    private Throwable nestedFailure;

    @Override
    public void onEnable() {
        this.profile = System.getProperty("prts.smoke.profile", "vanilla-enabled");
        String outProp = System.getProperty("prts.smoke.output", "smoke-report.json");
        this.outputPath = Path.of(outProp).toAbsolutePath();

        getLogger().info("[PrtsBehaviorSmoke] Enabled profile=" + profile + " output=" + outputPath);
        if ("incremental-save".equals(profile)) {
            Bukkit.getPluginManager().registerEvents(this, this);
        }
        this.driverTask = Bukkit.getScheduler().runTaskTimer(this, this::onServerTick, 1L, 1L);
    }

    private void onServerTick() {
        if (finished) {
            return;
        }
        tickStep++;
        try {
            if (world == null) {
                world = Bukkit.getWorlds().get(0);
                serverLevel = invokeNoArg(world, "getHandle");
                nmsLoader = serverLevel.getClass().getClassLoader();
                getLogger().info("[PrtsBehaviorSmoke] Bound world=" + world.getName()
                    + " serverLevel=" + serverLevel.getClass().getName());
            }

            switch (profile) {
                case "vanilla-enabled" -> tickVanillaEnabled();
                case "modded-enabled" -> tickModdedEnabled();
                case "vanilla-disabled" -> tickVanillaDisabled();
                case "incremental-save" -> tickIncrementalSave();
                default -> throw new IllegalArgumentException("Unknown prts.smoke.profile: " + profile);
            }
        } catch (Throwable t) {
            getLogger().severe("[PrtsBehaviorSmoke] Unhandled fatal error: " + t);
            t.printStackTrace();
            Map<String, Object> err = new LinkedHashMap<>();
            err.put("id", "FATAL");
            err.put("pass", false);
            err.put("error", stackTraceOf(t));
            scenarios.add(err);
            finishAndShutdown();
        }
    }

    // ==================== Profile 1: vanilla-enabled (S-1, S-2, S-4) ====================

    private void tickVanillaEnabled() throws Throwable {
        if (stage == 0) {
            // Setup S-1
            Location spawn = world.getSpawnLocation();
            s1SpawnX = spawn.getBlockX();
            s1SpawnZ = spawn.getBlockZ();
            s1SpawnY = Math.max(world.getHighestBlockYAt(s1SpawnX, s1SpawnZ) + 1, 64);
            // Flatten small area at spawn chunk
            for (int dx = -4; dx <= 4; dx++) {
                for (int dz = -4; dz <= 4; dz++) {
                    world.getBlockAt(s1SpawnX + dx, s1SpawnY - 1, s1SpawnZ + dz).setType(Material.STONE, false);
                    for (int dy = 0; dy <= 3; dy++) {
                        world.getBlockAt(s1SpawnX + dx, s1SpawnY + dy, s1SpawnZ + dz).setType(Material.AIR, false);
                    }
                }
            }
            // Place POIs (composters, lecterns, beds) inside spawn chunk
            for (int i = 0; i < 4; i++) {
                world.getBlockAt(s1SpawnX - 3 + i * 2, s1SpawnY, s1SpawnZ - 3).setType(Material.COMPOSTER, true);
                world.getBlockAt(s1SpawnX - 3 + i * 2, s1SpawnY, s1SpawnZ + 3).setType(Material.LECTERN, true);
                placeBed(s1SpawnX - 3 + i * 2, s1SpawnY, s1SpawnZ - 1);
            }
            for (int i = 0; i < 30; i++) {
                double ox = (i % 6) - 2.5;
                double oz = (i / 6) - 2.0;
                Location loc = new Location(world, s1SpawnX + ox + 0.5, s1SpawnY, s1SpawnZ + oz + 0.5);
                Villager v = (Villager) world.spawnEntity(loc, EntityType.VILLAGER);
                v.setAI(true);
                v.setRemoveWhenFarAway(false);
                v.setInvulnerable(true);
                s1Villagers.add(v);
                s1InitialLocs.add(loc.clone());
            }
            stage = 1;
            stageTick = 0;
            getLogger().info("[PrtsBehaviorSmoke] S-1 spawned 30 real-AI villagers at (" + s1SpawnX + "," + s1SpawnY + "," + s1SpawnZ + ")");
        } else if (stage == 1) {
            stageTick++;
            if (stageTick >= 100) {
                evaluateS1();
                // Clean up S-1 villagers
                for (Villager v : s1Villagers) {
                    if (v.isValid()) {
                        v.remove();
                    }
                }
                stage = 2;
                stageTick = 0;
            }
        } else if (stage == 2) {
            // S-2: load & unload 500 distinct chunks across 25 real ticks (20/tick)
            int batch = 20;
            int baseIdx = stageTick * batch;
            if (baseIdx < 500) {
                for (int j = 0; j < batch && (baseIdx + j) < 500; j++) {
                    int idx = baseIdx + j;
                    int cx = 200 + (idx % 25);
                    int cz = 200 + (idx / 25);
                    Chunk ch = world.getChunkAt(cx, cz);
                    if (ch != null && ch.isLoaded()) {
                        s2LoadedCount++;
                        // Touch a block to exercise light/save tracking
                        Block b = ch.getBlock(8, 120, 8);
                        b.setType(Material.STONE, false);
                        b.setType(Material.AIR, false);
                        if (world.unloadChunk(cx, cz, true) || world.unloadChunkRequest(cx, cz)) {
                            s2UnloadedCount++;
                        }
                    }
                }
                stageTick++;
            } else if (stageTick == 25) {
                world.save();
                stageTick++;
            } else if (stageTick < 45) {
                stageTick++;
            } else {
                evaluateS2();
                stage = 3;
                stageTick = 0;
            }
        } else if (stage == 3) {
            setupS4();
            stage = 4;
            stageTick = 0;
        } else if (stage == 4) {
            stageTick++;
            if (stageTick == 5) {
                int moveOk = 0;
                for (Mob m : s4Mobs) {
                    if (m.isValid()) {
                        Object nms = invokeNoArg(m, "getHandle");
                        invokeMethod(nms, "setOnGround", new Class<?>[]{boolean.class}, new Object[]{true});
                        if (issueMoveTo(m, 22.5, 121.0, 3.5, 1.0)) {
                            moveOk++;
                        }
                    }
                }
                if (moveOk == 0 && !s4Mobs.isEmpty()) {
                    Object nms = invokeNoArg(s4Mobs.get(0), "getHandle");
                    Object nav = invokeNoArg(nms, "getNavigation");
                    Object onGround = invokeNoArg(nms, "onGround");
                    Object blockPos = invokeNoArg(nms, "blockPosition");
                    Object canUpd = invokeNoArg(nav, "canUpdatePath");
                    Object path = invokeMethod(nav, "createPath",
                        new Class<?>[]{double.class, double.class, double.class, int.class},
                        new Object[]{22.5, 121.0, 3.5, 1});
                    getLogger().warning("[PrtsBehaviorSmoke] S-4 diag: onGround=" + onGround
                        + " pos=" + blockPos + " canUpdatePath=" + canUpd + " path=" + path
                        + " ticksLived=" + s4Mobs.get(0).getTicksLived());
                }
                Object navIdx = getNavigationIndex();
                s4InitialSubs = ((Number) invokeNoArg(navIdx, "activeSubscriptionCount")).intValue();
                Object midPos = newBlockPos(16, 121, 3);
                List<?> cands = (List<?>) invokeMethod(navIdx, "candidatesFor",
                    new Class<?>[]{midPos.getClass()}, new Object[]{midPos});
                s4CandidatesOnMidBlock = cands != null ? cands.size() : 0;
                getLogger().info("[PrtsBehaviorSmoke] S-4 moveOk=" + moveOk
                    + " subs=" + s4InitialSubs + " cands=" + s4CandidatesOnMidBlock);
            } else if (stageTick == 10 || stageTick == 24) {
                // Place dynamic obstacle wall across corridor at chunk boundary x=16
                for (int z = 1; z <= 5; z++) {
                    world.getBlockAt(16, 121, z).setType(Material.COBBLESTONE, true);
                    world.getBlockAt(16, 122, z).setType(Material.COBBLESTONE, true);
                }
                if (!s4Mobs.isEmpty() && s4Mobs.get(0).isValid()) {
                    Object nmsMob = invokeNoArg(s4Mobs.get(0), "getHandle");
                    Object nav = invokeNoArg(nmsMob, "getNavigation");
                    invokeNoArg(nav, "recomputePath");
                    s4RecomputeInvoked = true;
                }
            } else if (stageTick == 13 || stageTick == 28) {
                // Remove dynamic obstacle wall
                for (int z = 1; z <= 5; z++) {
                    world.getBlockAt(16, 121, z).setType(Material.AIR, true);
                    world.getBlockAt(16, 122, z).setType(Material.AIR, true);
                }
                // Re-issue moveTo so navigation remains active across boundary
                for (Mob m : s4Mobs) {
                    if (m.isValid()) {
                        issueMoveTo(m, 22.5, 121.0, 3.5, 1.0);
                    }
                }
            }
            if (stageTick >= 40) {
                evaluateS4();
                finishAndShutdown();
            }
        }
    }

    private void evaluateS1() {
        Map<String, Object> rec = new LinkedHashMap<>();
        rec.put("id", "S-1");
        rec.put("name", "Spawn PoiSection lazy-bind & real-AI villagers");
        try {
            boolean kernelEnabled = kernelSettingBool("enabled");
            boolean entityParallel = kernelSettingBool("entityParallel");
            Object poiManager = invokeNoArg(serverLevel, "getPoiManager");
            Class<?> sectionStorageCls = loadNms("net.minecraft.world.level.chunk.storage.SectionStorage");
            Method getOrLoad = sectionStorageCls.getDeclaredMethod("getOrLoad", long.class);
            getOrLoad.setAccessible(true);
            Class<?> sectionPosCls = loadNms("net.minecraft.core.SectionPos");
            Method asLong = sectionPosCls.getMethod("asLong", int.class, int.class, int.class);
            Class<?> poiIdCls = loadNms("io.izzel.arclight.common.prts.kernel.domain.entity.interaction.PoiSectionIdentity");

            int baseCx = s1SpawnX >> 4;
            int baseSy = s1SpawnY >> 4;
            int baseCz = s1SpawnZ >> 4;
            int foundSections = 0;
            int boundSections = 0;
            int unboundSections = 0;
            long maxIncarnation = 0;

            for (int dcx = -1; dcx <= 1; dcx++) {
                for (int dcz = -1; dcz <= 1; dcz++) {
                    for (int dsy = -1; dsy <= 1; dsy++) {
                        long sp = (Long) asLong.invoke(null, baseCx + dcx, baseSy + dsy, baseCz + dcz);
                        Optional<?> opt = (Optional<?>) getOrLoad.invoke(poiManager, sp);
                        if (opt != null && opt.isPresent()) {
                            foundSections++;
                            Object section = opt.get();
                            if (poiIdCls.isInstance(section)) {
                                Object binding = invokeNoArg(section, "bridge$sectionBinding");
                                Object snap = invokeNoArg(binding, "snapshot");
                                boolean bound = (Boolean) invokeNoArg(snap, "bound");
                                long inc = ((Number) invokeNoArg(snap, "incarnation")).longValue();
                                if (bound && inc > 0) {
                                    boundSections++;
                                    maxIncarnation = Math.max(maxIncarnation, inc);
                                } else {
                                    unboundSections++;
                                }
                            } else {
                                unboundSections++;
                            }
                        }
                    }
                }
            }

            int alive = 0;
            int realAi = 0;
            int moved = 0;
            int minTicks = Integer.MAX_VALUE;
            for (int i = 0; i < s1Villagers.size(); i++) {
                Villager v = s1Villagers.get(i);
                if (v.isValid()) {
                    alive++;
                    if (v.hasAI()) {
                        realAi++;
                    }
                    int lived = v.getTicksLived();
                    minTicks = Math.min(minTicks, lived);
                    if (v.getLocation().distanceSquared(s1InitialLocs.get(i)) > 0.04) {
                        moved++;
                    }
                }
            }
            if (alive == 0) {
                minTicks = 0;
            }

            boolean pass = kernelEnabled
                && entityParallel
                && foundSections >= 1
                && boundSections == foundSections
                && unboundSections == 0
                && maxIncarnation > 0
                && alive == 30
                && realAi == 30
                && minTicks >= 80;

            rec.put("pass", pass);
            rec.put("kernelEnabled", kernelEnabled);
            rec.put("entityParallel", entityParallel);
            rec.put("poiSectionsFound", foundSections);
            rec.put("poiSectionsBound", boundSections);
            rec.put("poiSectionsUnbound", unboundSections);
            rec.put("maxWorldIncarnation", maxIncarnation);
            rec.put("villagersAlive", alive);
            rec.put("villagersRealAi", realAi);
            rec.put("villagersMoved", moved);
            rec.put("minVillagerTicksLived", minTicks);
        } catch (Throwable t) {
            rec.put("pass", false);
            rec.put("error", stackTraceOf(t));
        }
        scenarios.add(rec);
        getLogger().info("[PrtsBehaviorSmoke] S-1 result: " + rec);
    }

    private void evaluateS2() {
        Map<String, Object> rec = new LinkedHashMap<>();
        rec.put("id", "S-2");
        rec.put("name", "500-chunk load/unload/save memory boundedness (M-1..M-5)");
        try {
            String worldId = getWorldId();

            // 1. ChunkOwnerMaterializer retainedBuiltCount / trackedGenerationCount
            Class<?> cprCls = loadNms("io.izzel.arclight.common.prts.kernel.domain.chunk.ChunkParallelRuntime");
            Object cpr = cprCls.getMethod("instance").invoke(null);
            Field worldsField = cprCls.getDeclaredField("worlds");
            worldsField.setAccessible(true);
            @SuppressWarnings("unchecked")
            Map<String, Object> cprWorlds = (Map<String, Object>) worldsField.get(cpr);
            int totalRetainedBuilt = 0;
            int totalTrackedGen = 0;
            for (Object ws : cprWorlds.values()) {
                Field matField = ws.getClass().getDeclaredField("materializer");
                matField.setAccessible(true);
                Object mat = matField.get(ws);
                totalRetainedBuilt += ((Number) invokeNoArg(mat, "retainedBuiltCount")).intValue();
                totalTrackedGen += ((Number) invokeNoArg(mat, "trackedGenerationCount")).intValue();
            }

            // 2. OwnerRegistry.retiredEntryCount
            Class<?> kmCls = loadNms("io.izzel.arclight.common.prts.kernel.KernelModule");
            Object km = kmCls.getMethod("instance").invoke(null);
            Object owners = invokeNoArg(km, "owners");
            int retiredOwnerEntries = ((Number) invokeNoArg(owners, "retiredEntryCount")).intValue();

            // 3. WriteVersionSlots conservation
            Object versionSlots = invokeNoArg(km, "versionSlots");
            int activeSlots = ((Number) invokeNoArg(versionSlots, "activeSlots")).intValue();
            long grantedSlots = ((Number) invokeNoArg(versionSlots, "grantedCount")).longValue();
            long reclaimedSlots = ((Number) invokeNoArg(versionSlots, "reclaimedCount")).longValue();
            boolean slotConservation = activeSlots == (grantedSlots - reclaimedSlots);

            // 4. SaveWatermarkLedger.trackedChunkCount
            Class<?> sprCls = loadNms("io.izzel.arclight.common.prts.kernel.domain.chunk.save.SaveParallelRuntime");
            Object spr = sprCls.getMethod("instance").invoke(null);
            Object saveLedger = sprCls.getMethod("ledger", String.class).invoke(spr, worldId);
            int trackedSaveChunks = ((Number) invokeNoArg(saveLedger, "trackedChunkCount")).intValue();

            // 5. LightConvergenceGate.unloadedCount
            Class<?> lprCls = loadNms("io.izzel.arclight.common.prts.kernel.domain.chunk.light.LightParallelRuntime");
            Object lpr = lprCls.getMethod("instance").invoke(null);
            Object lightGate = lprCls.getMethod("gate", String.class).invoke(lpr, worldId);
            int lightUnloaded = ((Number) invokeNoArg(lightGate, "unloadedCount")).intValue();

            boolean pass = s2LoadedCount == 500
                && totalRetainedBuilt <= 65_536
                && totalTrackedGen <= 262_144
                && retiredOwnerEntries <= 65_536
                && slotConservation
                && trackedSaveChunks <= 16_384
                && lightUnloaded <= 65_536;

            rec.put("pass", pass);
            rec.put("chunksLoaded", s2LoadedCount);
            rec.put("chunksUnloaded", s2UnloadedCount);
            rec.put("materializerRetainedBuilt", totalRetainedBuilt);
            rec.put("materializerTrackedGen", totalTrackedGen);
            rec.put("ownerRegistryRetiredEntries", retiredOwnerEntries);
            rec.put("writeVersionActiveSlots", activeSlots);
            rec.put("writeVersionGranted", grantedSlots);
            rec.put("writeVersionReclaimed", reclaimedSlots);
            rec.put("writeVersionConservation", slotConservation);
            rec.put("saveLedgerTrackedChunks", trackedSaveChunks);
            rec.put("lightGateUnloaded", lightUnloaded);
        } catch (Throwable t) {
            rec.put("pass", false);
            rec.put("error", stackTraceOf(t));
        }
        scenarios.add(rec);
        getLogger().info("[PrtsBehaviorSmoke] S-2 result: " + rec);
    }

    private void setupS4() throws Throwable {
        // Force-load entity-ticking chunks (0,0) and (1,0) and build corridor across x=15|16
        world.setChunkForceLoaded(0, 0, true);
        world.setChunkForceLoaded(1, 0, true);
        for (int x = 7; x <= 25; x++) {
            for (int z = 0; z <= 6; z++) {
                world.getBlockAt(x, 120, z).setType(Material.STONE, false);
                for (int y = 121; y <= 124; y++) {
                    boolean border = (x == 7 || x == 25 || z == 0 || z == 6);
                    world.getBlockAt(x, y, z).setType(border ? Material.STONE : Material.AIR, false);
                }
                world.getBlockAt(x, 125, z).setType(Material.STONE, false);
            }
        }
        for (int i = 0; i < 6; i++) {
            Location loc = new Location(world, 9.5 + (i % 3) * 1.2, 121.0, 2.0 + (i / 3) * 2.0);
            Zombie z = (Zombie) world.spawnEntity(loc, EntityType.ZOMBIE);
            z.setAdult();
            z.setAI(true);
            z.setInvulnerable(true);
            z.setRemoveWhenFarAway(false);
            s4Mobs.add(z);
        }
        getLogger().info("[PrtsBehaviorSmoke] S-4 corridor (x=7..25 across chunk 0|1) & 6 zombies prepared");
    }

    private void evaluateS4() {
        Map<String, Object> rec = new LinkedHashMap<>();
        rec.put("id", "S-4");
        rec.put("name", "SpatialNavigationIndex & recomputePath dynamic obstacles");
        try {
            Object navIdx = getNavigationIndex();
            int subsBeforeStop = ((Number) invokeNoArg(navIdx, "activeSubscriptionCount")).intValue();
            int alive = 0;
            for (Mob m : s4Mobs) {
                if (m.isValid()) {
                    alive++;
                    Object nmsMob = invokeNoArg(m, "getHandle");
                    Object nav = invokeNoArg(nmsMob, "getNavigation");
                    invokeNoArg(nav, "stop");
                    m.remove();
                }
            }
            int subsAfterStop = ((Number) invokeNoArg(navIdx, "activeSubscriptionCount")).intValue();

            boolean pass = alive == 6
                && s4InitialSubs >= 1
                && s4CandidatesOnMidBlock >= 1
                && s4RecomputeInvoked
                && subsAfterStop <= subsBeforeStop;

            rec.put("pass", pass);
            rec.put("mobsAlive", alive);
            rec.put("initialActiveSubscriptions", s4InitialSubs);
            rec.put("candidatesOnMidObstacle", s4CandidatesOnMidBlock);
            rec.put("recomputePathInvoked", s4RecomputeInvoked);
            rec.put("subsBeforeStop", subsBeforeStop);
            rec.put("subsAfterStop", subsAfterStop);
        } catch (Throwable t) {
            rec.put("pass", false);
            rec.put("error", stackTraceOf(t));
        }
        scenarios.add(rec);
        getLogger().info("[PrtsBehaviorSmoke] S-4 result: " + rec);
    }

    // ==================== Profile 2: modded-enabled (S-3, S-5) ====================

    private void tickModdedEnabled() throws Throwable {
        if (stage == 0) {
            setupS3Arm();
            setupS3Vault();
            stage = 1;
            stageTick = 0;
        } else if (stage == 1) {
            stageTick++;
            // After 5 ticks, vault connectivity is formed -> attach packagers & load 128 iron ingots
            if (stageTick == 5) {
                attachS3PackagersAndLoadVault();
            }
            // Exercise Packagers/Repackager on real ticks + concurrent burst
            if (stageTick >= 15 && stageTick <= 75) {
                driveS3VaultTick(stageTick);
            }
            if (stageTick == 45 && !s3ConcurrentBurstDone) {
                runS3ConcurrentBurst();
            }
            if (stageTick >= 130) {
                evaluateS3();
                evaluateS5();
                finishAndShutdown();
            }
        }
    }

    private void setupS3Arm() throws Throwable {
        // Clear platform around (0, 120, 0)
        for (int x = -4; x <= 4; x++) {
            for (int z = -4; z <= 4; z++) {
                world.getBlockAt(x, 119, z).setType(Material.STONE, false);
                for (int y = 120; y <= 123; y++) {
                    world.getBlockAt(x, y, z).setType(Material.AIR, false);
                }
            }
        }
        // Place Creative Motor at (1, 119, 0) facing UP -> Cogwheel at (1, 120, 0) -> Arm at (0, 120, 0)
        Object dirUp = enumConstant("net.minecraft.core.Direction", "UP");
        Object axisY = enumConstant("net.minecraft.core.Direction$Axis", "Y");

        Object motorState = defaultBlockState("create:creative_motor");
        motorState = setBlockProperty(motorState, "facing", dirUp);
        setNmsBlock(1, 119, 0, motorState);
        Object motorBe = getNmsBlockEntity(1, 119, 0);
        if (motorBe != null) {
            try {
                Field genSpeed = findField(motorBe.getClass(), "generatedSpeed");
                if (genSpeed != null) {
                    genSpeed.setAccessible(true);
                    Object scroll = genSpeed.get(motorBe);
                    if (scroll != null) {
                        Method setVal = findMethod(scroll.getClass(), "setValue", 1);
                        if (setVal != null) {
                            setVal.invoke(scroll, 64);
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
        }

        Object cogState = defaultBlockState("create:cogwheel");
        cogState = setBlockProperty(cogState, "axis", axisY);
        setNmsBlock(1, 120, 0, cogState);

        setNmsBlock(0, 120, 0, defaultBlockState("create:mechanical_arm"));
        setNmsBlock(-2, 120, 0, defaultBlockState("create:depot"));
        setNmsBlock(0, 120, -2, defaultBlockState("create:depot"));
        setNmsBlock(0, 120, 2, defaultBlockState("create:depot"));

        s3ArmBe = getNmsBlockEntity(0, 120, 0);
        s3Input0Depot = getNmsBlockEntity(-2, 120, 0);
        s3Input1Depot = getNmsBlockEntity(0, 120, -2);
        s3OutputDepot = getNmsBlockEntity(0, 120, 2);

        // Put 32 cobblestone into Input 0 depot; Input 1 depot stays EMPTY!
        Object cobbleStack = newNmsItemStack("minecraft:cobblestone", 32);
        invokeMethod(s3Input0Depot, "setHeldItem", new Class<?>[]{cobbleStack.getClass()}, new Object[]{cobbleStack});

        // Bind ArmInteractionPoints: Input 0 (TAKE), Input 1 (TAKE), Output (DEPOSIT)
        Class<?> aipCls = loadNms("com.simibubi.create.content.kinetics.mechanicalArm.ArmInteractionPoint");
        Class<?> levelCls = loadNms("net.minecraft.world.level.Level");
        Class<?> blockPosCls = loadNms("net.minecraft.core.BlockPos");
        Class<?> blockStateCls = loadNms("net.minecraft.world.level.block.state.BlockState");
        Method createAip = aipCls.getMethod("create", levelCls, blockPosCls, blockStateCls);
        Field modeField = findField(aipCls, "mode");
        modeField.setAccessible(true);
        Object modeTake = enumConstant("com.simibubi.create.content.kinetics.mechanicalArm.ArmInteractionPoint$Mode", "TAKE");
        Object modeDeposit = enumConstant("com.simibubi.create.content.kinetics.mechanicalArm.ArmInteractionPoint$Mode", "DEPOSIT");

        Object pIn0 = createAip.invoke(null, serverLevel, newBlockPos(-2, 120, 0), getNmsBlockState(-2, 120, 0));
        Object pIn1 = createAip.invoke(null, serverLevel, newBlockPos(0, 120, -2), getNmsBlockState(0, 120, -2));
        Object pOut = createAip.invoke(null, serverLevel, newBlockPos(0, 120, 2), getNmsBlockState(0, 120, 2));
        modeField.set(pIn0, modeTake);
        modeField.set(pIn1, modeTake);
        modeField.set(pOut, modeDeposit);

        Field inputsF = findField(s3ArmBe.getClass(), "inputs");
        Field outputsF = findField(s3ArmBe.getClass(), "outputs");
        Field updF = findField(s3ArmBe.getClass(), "updateInteractionPoints");
        inputsF.setAccessible(true);
        outputsF.setAccessible(true);
        if (updF != null) {
            updF.setAccessible(true);
            updF.setBoolean(s3ArmBe, false);
        }
        @SuppressWarnings("unchecked")
        List<Object> inputs = (List<Object>) inputsF.get(s3ArmBe);
        @SuppressWarnings("unchecked")
        List<Object> outputs = (List<Object>) outputsF.get(s3ArmBe);
        inputs.clear();
        inputs.add(pIn0);
        inputs.add(pIn1);
        outputs.clear();
        outputs.add(pOut);

        // Ensure ROUND_ROBIN (ordinal 0)
        Field selModeF = findField(s3ArmBe.getClass(), "selectionMode");
        if (selModeF != null) {
            selModeF.setAccessible(true);
            Object scroll = selModeF.get(s3ArmBe);
            if (scroll != null) {
                Method setVal = findMethod(scroll.getClass(), "setValue", 1);
                if (setVal != null) {
                    setVal.invoke(scroll, 0);
                }
            }
        }
        getLogger().info("[PrtsBehaviorSmoke] S-3A 2-input ROUND_ROBIN Arm setup complete");
    }

    private void setupS3Vault() throws Throwable {
        // Cross-chunk 2x2x3 ItemVault spanning chunk (0,0) x=15 and chunk (1,0) x=16
        for (int x = 13; x <= 19; x++) {
            for (int z = 14; z <= 19; z++) {
                world.getBlockAt(x, 119, z).setType(Material.STONE, false);
                for (int y = 120; y <= 123; y++) {
                    world.getBlockAt(x, y, z).setType(Material.AIR, false);
                }
            }
        }
        Object axisZ = enumConstant("net.minecraft.core.Direction$Axis", "Z");
        Object vaultState = defaultBlockState("create:item_vault");
        vaultState = setBlockProperty(vaultState, "axis", axisZ);
        for (int x = 15; x <= 16; x++) {
            for (int y = 120; y <= 121; y++) {
                for (int z = 15; z <= 17; z++) {
                    setNmsBlock(x, y, z, vaultState);
                }
            }
        }
        getLogger().info("[PrtsBehaviorSmoke] S-3B cross-chunk ItemVault (x=15..16) placed");
    }

    private void attachS3PackagersAndLoadVault() throws Throwable {
        Object anyVault = getNmsBlockEntity(15, 120, 15);
        s3VaultController = invokeNoArg(anyVault, "getControllerBE");
        if (s3VaultController == null) {
            s3VaultController = anyVault;
        }
        // Populate exactly 128 iron ingots across vault slots
        Object handler = getVaultItemHandler(s3VaultController);
        insertIronIntoHandler(handler, 64);
        insertIronIntoHandler(handler, 64);

        // Place Packager A on chunk (0,0) side (x=14, facing WEST away from vault at x=15)
        // Place Packager B & Repackager C on chunk (1,0) side (x=17, facing EAST away from vault at x=16)
        Object dirWest = enumConstant("net.minecraft.core.Direction", "WEST");
        Object dirEast = enumConstant("net.minecraft.core.Direction", "EAST");

        Object pkgAState = setBlockProperty(defaultBlockState("create:packager"), "facing", dirWest);
        Object pkgBState = setBlockProperty(defaultBlockState("create:packager"), "facing", dirEast);
        Object repCState = setBlockProperty(defaultBlockState("create:repackager"), "facing", dirEast);

        setNmsBlock(14, 120, 15, pkgAState);
        setNmsBlock(17, 120, 16, pkgBState);
        setNmsBlock(17, 120, 17, repCState);

        s3PackagerA = getNmsBlockEntity(14, 120, 15);
        s3PackagerB = getNmsBlockEntity(17, 120, 16);
        s3RepackagerC = getNmsBlockEntity(17, 120, 17);

        // Also record arm speed once kinetic network propagated
        if (s3ArmBe != null) {
            s3ArmSpeed = ((Number) invokeNoArg(s3ArmBe, "getSpeed")).doubleValue();
            if (Math.abs(s3ArmSpeed) < 0.01) {
                // Fallback direct speed if cogwheel orientation didn't link
                Method setSpd = findMethod(s3ArmBe.getClass(), "setSpeed", 1);
                if (setSpd != null) {
                    setSpd.invoke(s3ArmBe, 64.0f);
                    s3ArmSpeed = ((Number) invokeNoArg(s3ArmBe, "getSpeed")).doubleValue();
                }
            }
        }
        getLogger().info("[PrtsBehaviorSmoke] S-3B Packagers attached (vault w="
            + invokeNoArg(s3VaultController, "getWidth") + " h=" + invokeNoArg(s3VaultController, "getHeight")
            + "), armSpeed=" + s3ArmSpeed);
    }

    private void driveS3VaultTick(int tick) throws Throwable {
        if (s3PackagerA == null || s3PackagerB == null || s3RepackagerC == null) {
            return;
        }
        if (tick % 10 == 5) {
            invokeNoArg(s3PackagerA, "activate");
            invokeNoArg(s3PackagerB, "activate");
        }
        // Whenever packagerA or packagerB holds a box, unwrap it back via repackagerC or packagerA
        Object[] packagers = new Object[]{s3PackagerA, s3PackagerB};
        for (Object p : packagers) {
            Object box = getFieldValue(p, "heldBox");
            if (box != null && !isNmsStackEmpty(box)) {
                s3PackagesCreated++;
                Object targetUnwrapper = (p == s3PackagerA) ? s3RepackagerC : s3PackagerA;
                boolean ok = (Boolean) invokeMethod(targetUnwrapper, "unwrapBox",
                    new Class<?>[]{box.getClass(), boolean.class}, new Object[]{box, false});
                if (ok) {
                    s3UnwrapsSucceeded++;
                    setFieldValue(p, "heldBox", emptyNmsItemStack());
                }
            }
        }
    }

    private void runS3ConcurrentBurst() {
        s3ConcurrentBurstDone = true;
        ExecutorService exec = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch start = new CountDownLatch(1);
            AtomicInteger burstOps = new AtomicInteger();
            Future<?> f1 = exec.submit(() -> {
                start.await();
                try {
                    for (int i = 0; i < 8; i++) {
                        invokeNoArg(s3PackagerA, "activate");
                        Object box = getFieldValue(s3PackagerA, "heldBox");
                        if (box != null && !isNmsStackEmpty(box)) {
                            boolean ok = (Boolean) invokeMethod(s3RepackagerC, "unwrapBox",
                                new Class<?>[]{box.getClass(), boolean.class}, new Object[]{box, false});
                            if (ok) {
                                setFieldValue(s3PackagerA, "heldBox", emptyNmsItemStack());
                                burstOps.incrementAndGet();
                            }
                        }
                    }
                } catch (Throwable t) {
                    throw new RuntimeException(t);
                }
                return null;
            });
            Future<?> f2 = exec.submit(() -> {
                start.await();
                try {
                    for (int i = 0; i < 8; i++) {
                        invokeNoArg(s3PackagerB, "activate");
                        Object box = getFieldValue(s3PackagerB, "heldBox");
                        if (box != null && !isNmsStackEmpty(box)) {
                            boolean ok = (Boolean) invokeMethod(s3PackagerA, "unwrapBox",
                                new Class<?>[]{box.getClass(), boolean.class}, new Object[]{box, false});
                            if (ok) {
                                setFieldValue(s3PackagerB, "heldBox", emptyNmsItemStack());
                                burstOps.incrementAndGet();
                            }
                        }
                    }
                } catch (Throwable t) {
                    throw new RuntimeException(t);
                }
                return null;
            });
            start.countDown();
            f1.get(5, TimeUnit.SECONDS);
            f2.get(5, TimeUnit.SECONDS);
            s3ConcurrentBurstOk = true;
            s3UnwrapsSucceeded += burstOps.get();
        } catch (Throwable t) {
            s3ConcurrentBurstOk = false;
            s3ConcurrentError = stackTraceOf(t);
        } finally {
            exec.shutdownNow();
        }
    }

    private void evaluateS3() {
        Map<String, Object> rec = new LinkedHashMap<>();
        rec.put("id", "S-3");
        rec.put("name", "Create ROUND_ROBIN Arm & Cross-chunk ItemVault Packager/Repackager conservation");
        try {
            // Part A counts
            int in0Count = nmsStackCount(invokeNoArg(s3Input0Depot, "getHeldItem"));
            int in1Count = nmsStackCount(invokeNoArg(s3Input1Depot, "getHeldItem"));
            int outCount = nmsStackCount(invokeNoArg(s3OutputDepot, "getHeldItem"));
            int armHeld = nmsStackCount(getFieldValue(s3ArmBe, "heldItem"));
            int armTotal = in0Count + in1Count + outCount + armHeld;
            boolean armPass = Math.abs(s3ArmSpeed) > 0.01 && outCount >= 2 && armTotal == 32;

            // Part B exact iron ingot conservation
            Object handler = getVaultItemHandler(s3VaultController);
            int vaultIron = countIronInHandler(handler);
            int packagerIron = countIronInPackager(s3PackagerA)
                + countIronInPackager(s3PackagerB)
                + countIronInPackager(s3RepackagerC);
            int droppedIron = 0;
            Location center = new Location(world, 15.5, 120.5, 16.0);
            for (Entity e : world.getNearbyEntities(center, 8.0, 6.0, 8.0)) {
                if (e instanceof Item itemEnt) {
                    ItemStack st = itemEnt.getItemStack();
                    if (st.getType() == Material.IRON_INGOT) {
                        droppedIron += st.getAmount();
                    }
                }
            }
            int totalIron = vaultIron + packagerIron + droppedIron;
            int vaultWidth = ((Number) invokeNoArg(s3VaultController, "getWidth")).intValue();
            int vaultHeight = ((Number) invokeNoArg(s3VaultController, "getHeight")).intValue();

            boolean vaultPass = vaultWidth == 2
                && vaultHeight == 3
                && s3ConcurrentBurstOk
                && s3PackagesCreated >= 2
                && s3UnwrapsSucceeded >= 1
                && totalIron == 128;

            rec.put("pass", armPass && vaultPass);
            rec.put("armSpeed", s3ArmSpeed);
            rec.put("armInput0Remaining", in0Count);
            rec.put("armInput1Remaining", in1Count);
            rec.put("armHeld", armHeld);
            rec.put("armOutputDelivered", outCount);
            rec.put("armTotalConserved", armTotal);
            rec.put("armPass", armPass);
            rec.put("vaultWidth", vaultWidth);
            rec.put("vaultHeight", vaultHeight);
            rec.put("vaultIron", vaultIron);
            rec.put("packagerHeldAndQueuedIron", packagerIron);
            rec.put("droppedIron", droppedIron);
            rec.put("totalIronConserved", totalIron);
            rec.put("packagesCreated", s3PackagesCreated);
            rec.put("unwrapsSucceeded", s3UnwrapsSucceeded);
            rec.put("concurrentBurstOk", s3ConcurrentBurstOk);
            if (!s3ConcurrentError.isEmpty()) {
                rec.put("concurrentError", s3ConcurrentError);
            }
            rec.put("vaultPass", vaultPass);
        } catch (Throwable t) {
            rec.put("pass", false);
            rec.put("error", stackTraceOf(t));
        }
        scenarios.add(rec);
        getLogger().info("[PrtsBehaviorSmoke] S-3 result: " + rec);
    }

    private void evaluateS5() {
        Map<String, Object> rec = new LinkedHashMap<>();
        rec.put("id", "S-5");
        rec.put("name", "CrossIslandWriteException penetration under removeErroringBlockEntities=true");
        try {
            // 1. Verify NeoForgeConfig.SERVER.removeErroringBlockEntities == true
            Class<?> nfConfigCls = loadNms("net.neoforged.neoforge.common.NeoForgeConfig");
            Object serverCfg = nfConfigCls.getField("SERVER").get(null);
            Object remOpt = serverCfg.getClass().getField("removeErroringBlockEntities").get(serverCfg);
            boolean removeErroringActive = (Boolean) invokeNoArg(remOpt, "get");

            // 2. Place two real ticking Furnace BlockEntities at chunk (2,2)
            world.getBlockAt(32, 120, 32).setType(Material.FURNACE, true);
            world.getBlockAt(34, 120, 32).setType(Material.FURNACE, true);
            Object posA = newBlockPos(32, 120, 32);
            Object posB = newBlockPos(34, 120, 32);
            Object beA = getNmsBlockEntity(32, 120, 32);
            Object beB = getNmsBlockEntity(34, 120, 32);
            Object chunk = invokeMethod(serverLevel, "getChunkAt", new Class<?>[]{posA.getClass()}, new Object[]{posA});

            Class<?> boundCls = loadNms("net.minecraft.world.level.chunk.LevelChunk$BoundTickingBlockEntity");
            Class<?> beCls = loadNms("net.minecraft.world.level.block.entity.BlockEntity");
            Class<?> tickerCls = loadNms("net.minecraft.world.level.block.entity.BlockEntityTicker");
            Constructor<?> boundCtor = boundCls.getDeclaredConstructor(chunk.getClass(), beCls, tickerCls);
            boundCtor.setAccessible(true);

            // 3. Control test on posB (normal exception outside ModWaveScope MUST remove BE when removeErroringBlockEntities=true)
            Object controlTickerProxy = Proxy.newProxyInstance(nmsLoader, new Class<?>[]{tickerCls},
                (proxy, method, args) -> {
                    if ("tick".equals(method.getName())) {
                        throw new IllegalStateException("prts-smoke-control-error");
                    }
                    return null;
                });
            Object boundControl = boundCtor.newInstance(chunk, beB, controlTickerProxy);
            invokeNoArg(boundControl, "tick");
            boolean controlBeRemoved = (Boolean) invokeNoArg(beB, "isRemoved");

            // 4. Target test on posA inside active ModWaveScope where chunk (2,2) is owned by island 99
            Class<?> scopeCls = loadNms("io.izzel.arclight.common.prts.kernel.domain.modcompat.ModWaveScope");
            Class<?> boardCls = loadNms("io.izzel.arclight.common.prts.kernel.domain.modcompat.ModWaveScope$WaveClaimBoard");
            Class<?> crossCls = loadNms("io.izzel.arclight.common.prts.kernel.domain.modcompat.ModWaveScope$CrossIslandWriteException");
            Class<?> long2IntCls = loadNms("it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap");
            Class<?> chunkPosCls = loadNms("net.minecraft.world.level.ChunkPos");
            long chunkKey = (Long) chunkPosCls.getMethod("asLong", int.class, int.class).invoke(null, 2, 2);

            Object declaredOwner = long2IntCls.getConstructor().newInstance();
            long2IntCls.getMethod("put", long.class, int.class).invoke(declaredOwner, chunkKey, 99);
            String worldId = getWorldId();
            Object board = boardCls.getConstructor(String.class, long2IntCls).newInstance(worldId, declaredOwner);

            Class<?> kindCls = loadNms("io.izzel.arclight.common.prts.kernel.domain.modcompat.ModDomain$Kind");
            Class<?> tierCls = loadNms("io.izzel.arclight.common.prts.kernel.domain.modcompat.ModDomain$Tier");
            Object kindBe = enumConstant(kindCls.getName(), "BLOCK_ENTITY");
            Object tierL15 = enumConstant(tierCls.getName(), "L1_5_TOPOLOGY");

            Class<?> longSetCls = loadNms("it.unimi.dsi.fastutil.longs.LongOpenHashSet");
            Object ownedChunks = longSetCls.getConstructor().newInstance();
            long ownChunkKey = (Long) chunkPosCls.getMethod("asLong", int.class, int.class).invoke(null, 0, 0);
            longSetCls.getMethod("add", long.class).invoke(ownedChunks, ownChunkKey);

            Constructor<?> scopeCtor = null;
            for (Constructor<?> c : scopeCls.getConstructors()) {
                if (c.getParameterCount() == 10) {
                    scopeCtor = c;
                    break;
                }
            }
            if (scopeCtor == null) {
                throw new IllegalStateException("Cannot find 10-arg ModWaveScope constructor");
            }
            Object scope = scopeCtor.newInstance(serverLevel, worldId, 1, "smoke-s5", "smoke-s5-group",
                kindBe, tierL15, 100L, ownedChunks, board);

            Object crossTickerProxy = Proxy.newProxyInstance(nmsLoader, new Class<?>[]{tickerCls},
                new InvocationHandler() {
                    @Override
                    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
                        if ("tick".equals(method.getName())) {
                            Object cur = scopeCls.getMethod("current").invoke(null);
                            if (cur != null) {
                                Method failClosed = scopeCls.getMethod("failClosedCrossIslandWrite", posA.getClass());
                                Throwable ex = (Throwable) failClosed.invoke(cur, posA);
                                throw ex;
                            }
                        }
                        return null;
                    }
                });
            Object boundTarget = boundCtor.newInstance(chunk, beA, crossTickerProxy);

            Throwable caught = null;
            Object prevScope = scopeCls.getMethod("enter", scopeCls).invoke(null, scope);
            try {
                invokeNoArg(boundTarget, "tick");
            } catch (InvocationTargetException ite) {
                caught = ite.getTargetException();
            } catch (Throwable t) {
                caught = t;
            } finally {
                scopeCls.getMethod("exit", scopeCls).invoke(null, prevScope);
            }

            boolean penetratedDirectly = caught != null && crossCls.isInstance(caught);
            boolean targetBeSurvived = !(Boolean) invokeNoArg(beA, "isRemoved")
                && getNmsBlockEntity(32, 120, 32) == beA;

            // 5. Verify ModCircuitBreaker does NOT single-hit demote on CrossIslandWriteException
            Class<?> cbCls = loadNms("io.izzel.arclight.common.prts.kernel.domain.modcompat.ModCircuitBreaker");
            Method recFail = cbCls.getMethod("recordFailure", String.class, kindCls, tierCls, Throwable.class);
            Method effTier = cbCls.getMethod("effectiveTier", String.class, kindCls, tierCls);
            Object tierAfterOne = recFail.invoke(null, "smoke-s5-group", kindBe, tierL15, caught);
            Object effectiveAfterOne = effTier.invoke(null, "smoke-s5-group", kindBe, tierL15);
            boolean noSingleHitDemotion = tierL15.equals(tierAfterOne) && tierL15.equals(effectiveAfterOne);

            boolean pass = removeErroringActive
                && controlBeRemoved
                && penetratedDirectly
                && targetBeSurvived
                && noSingleHitDemotion;

            rec.put("pass", pass);
            rec.put("removeErroringBlockEntities", removeErroringActive);
            rec.put("controlErrorBeRemoved", controlBeRemoved);
            rec.put("crossIslandPenetratedDirectly", penetratedDirectly);
            rec.put("caughtClass", caught != null ? caught.getClass().getName() : "null");
            rec.put("targetBeSurvived", targetBeSurvived);
            rec.put("tierAfterSingleCrossIsland", String.valueOf(effectiveAfterOne));
            rec.put("noSingleHitDemotion", noSingleHitDemotion);
        } catch (Throwable t) {
            rec.put("pass", false);
            rec.put("error", stackTraceOf(t));
        }
        scenarios.add(rec);
        getLogger().info("[PrtsBehaviorSmoke] S-5 result: " + rec);
    }

    // ==================== Profile 3: vanilla-disabled (S-6) ====================

    private void tickVanillaDisabled() throws Throwable {
        if (stage == 0) {
            Class<?> dagCls = loadNms("io.izzel.arclight.common.prts.kernel.domain.dag.RegionTickDagRuntime");
            s6DagBefore = ((Number) dagCls.getMethod("dagLaunches").invoke(null)).longValue();

            Location spawn = world.getSpawnLocation();
            int sx = spawn.getBlockX();
            int sz = spawn.getBlockZ();
            int sy = Math.max(world.getHighestBlockYAt(sx, sz) + 1, 64);
            for (int dx = -3; dx <= 3; dx++) {
                for (int dz = -3; dz <= 3; dz++) {
                    world.getBlockAt(sx + dx, sy - 1, sz + dz).setType(Material.STONE, false);
                    world.getBlockAt(sx + dx, sy, sz + dz).setType(Material.AIR, false);
                    world.getBlockAt(sx + dx, sy + 1, sz + dz).setType(Material.AIR, false);
                }
            }
            world.getBlockAt(sx, sy, sz).setType(Material.FURNACE, true);
            for (int i = 0; i < 20; i++) {
                Location loc = new Location(world, sx + (i % 5) - 2.0 + 0.5, sy, sz + (i / 5) - 2.0 + 0.5);
                Villager v = (Villager) world.spawnEntity(loc, EntityType.VILLAGER);
                v.setAI(true);
                v.setInvulnerable(true);
                s6Villagers.add(v);
            }
            stage = 1;
            stageTick = 0;
        } else if (stage == 1) {
            stageTick++;
            if (stageTick <= 30) {
                int cx = 300 + stageTick;
                Chunk ch = world.getChunkAt(cx, 300);
                if (ch != null) {
                    ch.getBlock(4, 120, 4).setType(Material.COBBLESTONE, true);
                    ch.getBlock(4, 120, 4).setType(Material.AIR, true);
                    world.unloadChunk(cx, 300, true);
                }
            }
            if (stageTick >= 100) {
                evaluateS6();
                finishAndShutdown();
            }
        }
    }

    private void evaluateS6() {
        Map<String, Object> rec = new LinkedHashMap<>();
        rec.put("id", "S-6");
        rec.put("name", "Factory default kernel.yml (enabled=false) zero side-effect");
        try {
            boolean enabled = kernelSettingBool("enabled");
            boolean entityParallel = kernelSettingBool("entityParallel");
            boolean chunkParallel = kernelSettingBool("chunkParallel");
            boolean modParallel = kernelSettingBool("modParallel");
            Class<?> dagCls = loadNms("io.izzel.arclight.common.prts.kernel.domain.dag.RegionTickDagRuntime");
            long dagAfter = ((Number) dagCls.getMethod("dagLaunches").invoke(null)).longValue();

            int alive = 0;
            int minTicks = Integer.MAX_VALUE;
            for (Villager v : s6Villagers) {
                if (v.isValid()) {
                    alive++;
                    minTicks = Math.min(minTicks, v.getTicksLived());
                }
            }
            if (alive == 0) {
                minTicks = 0;
            }

            boolean pass = !enabled
                && !entityParallel
                && !chunkParallel
                && !modParallel
                && dagAfter == s6DagBefore
                && dagAfter == 0
                && alive == 20
                && minTicks >= 80;

            rec.put("pass", pass);
            rec.put("kernelEnabled", enabled);
            rec.put("entityParallel", entityParallel);
            rec.put("chunkParallel", chunkParallel);
            rec.put("modParallel", modParallel);
            rec.put("dagLaunchesBefore", s6DagBefore);
            rec.put("dagLaunchesAfter", dagAfter);
            rec.put("villagersAlive", alive);
            rec.put("minVillagerTicksLived", minTicks);
        } catch (Throwable t) {
            rec.put("pass", false);
            rec.put("error", stackTraceOf(t));
        }
        scenarios.add(rec);
        getLogger().info("[PrtsBehaviorSmoke] S-6 result: " + rec);
    }

    private long completedSaves() throws Throwable {
        return (long) invokeNoArg(saveRuntime, "incrementalAutoSavesCompleted");
    }

    private void tickIncrementalSave() throws Throwable {
        if (tickStep < 10) {
            return;
        }
        if (tickStep > 300) {
            throw new AssertionError("Incremental save stalled at stage " + stage);
        }
        if (nestedFailure != null) {
            throw nestedFailure;
        }
        if (stage == 0) {
            var type = Class.forName("io.izzel.arclight.common.prts.kernel.domain.chunk.save.SaveParallelRuntime",
                true, nmsLoader);
            saveRuntime = type.getMethod("instance").invoke(null);
            minecraftServer = invokeNoArg(serverLevel, "getServer");
            saveEverything = Class.forName("net.minecraft.server.MinecraftServer", true, nmsLoader)
                .getMethod("saveEverything", boolean.class, boolean.class, boolean.class);
            initialCompletions = completedSaves();
            stageTick = tickStep;
            stage = 1;
            saveEverything.invoke(minecraftServer, true, false, false);
            if (completedSaves() != initialCompletions) {
                throw new AssertionError("Periodic save completed inline");
            }
        } else if (stage == 1 && completedSaves() > initialCompletions) {
            periodicTicks = tickStep - stageTick;
            stage = 2;
            saveEverything.invoke(minecraftServer, true, false, false);
        } else if (stage == 3 && tickStep - stageTick >= 40) {
            long delta = completedSaves() - initialCompletions;
            Map<String, Object> rec = new LinkedHashMap<>();
            rec.put("id", "S-7");
            rec.put("name", "Forced save during incremental WorldSaveEvent");
            rec.put("pass", periodicTicks > 0 && nestedSave && delta == 1);
            rec.put("periodicTicks", periodicTicks);
            rec.put("nestedSave", nestedSave);
            rec.put("completedSessions", delta);
            scenarios.add(rec);
            finishAndShutdown();
        }
    }

    @EventHandler
    public void onWorldSave(WorldSaveEvent event) {
        if (stage != 2 || !event.getWorld().equals(world)) {
            return;
        }
        // The nested call itself emits world saves. Disarm the listener before entering it.
        stage = 3;
        stageTick = tickStep;
        try {
            nestedSave = Boolean.TRUE.equals(saveEverything.invoke(minecraftServer, false, false, true));
        } catch (Throwable error) {
            nestedFailure = error;
        }
    }

    // ==================== Output & Shutdown ====================

    private void finishAndShutdown() {
        if (finished) {
            return;
        }
        finished = true;
        if (driverTask != null) {
            driverTask.cancel();
        }
        try {
            if (outputPath.getParent() != null) {
                Files.createDirectories(outputPath.getParent());
            }
            boolean allPass = !scenarios.isEmpty();
            for (Map<String, Object> s : scenarios) {
                if (!Boolean.TRUE.equals(s.get("pass"))) {
                    allPass = false;
                }
            }
            Map<String, Object> report = new LinkedHashMap<>();
            report.put("profile", profile);
            report.put("ticksElapsed", tickStep);
            report.put("allPass", allPass);
            report.put("scenarios", scenarios);
            Files.writeString(outputPath, toJson(report), StandardCharsets.UTF_8);
            getLogger().info("[PrtsBehaviorSmoke] Wrote report to " + outputPath + " allPass=" + allPass);
        } catch (Throwable t) {
            getLogger().severe("[PrtsBehaviorSmoke] Failed writing report: " + t);
            t.printStackTrace();
        }
        Bukkit.getScheduler().runTaskLater(this, () -> Bukkit.getServer().shutdown(), 2L);
    }

    // ==================== Reflection & NMS/Create Helpers ====================

    private void placeBed(int x, int y, int z) {
        Block foot = world.getBlockAt(x, y, z);
        Block head = world.getBlockAt(x, y, z - 1);
        foot.setType(Material.RED_BED, false);
        head.setType(Material.RED_BED, false);
        if (foot.getBlockData() instanceof Bed fb) {
            fb.setPart(Bed.Part.FOOT);
            fb.setFacing(BlockFace.NORTH);
            foot.setBlockData(fb, true);
        }
        if (head.getBlockData() instanceof Bed hb) {
            hb.setPart(Bed.Part.HEAD);
            hb.setFacing(BlockFace.NORTH);
            head.setBlockData(hb, true);
        }
    }

    private Class<?> loadNms(String name) throws ClassNotFoundException {
        return Class.forName(name, true, nmsLoader);
    }

    private boolean kernelSettingBool(String methodName) throws Throwable {
        Class<?> ks = loadNms("io.izzel.arclight.common.prts.kernel.config.KernelSettings");
        return (Boolean) ks.getMethod(methodName).invoke(null);
    }

    private String getWorldId() throws Throwable {
        Object dimKey = invokeNoArg(serverLevel, "dimension");
        Object loc = invokeNoArg(dimKey, "location");
        return String.valueOf(loc);
    }

    private Object getNavigationIndex() throws Throwable {
        return invokeNoArg(serverLevel, "prts$navigationIndex");
    }

    private boolean issueMoveTo(Mob m, double x, double y, double z, double speed) throws Throwable {
        Object nmsMob = invokeNoArg(m, "getHandle");
        Object nav = invokeNoArg(nmsMob, "getNavigation");
        Method move = nav.getClass().getMethod("moveTo", double.class, double.class, double.class, double.class);
        return Boolean.TRUE.equals(move.invoke(nav, x, y, z, speed));
    }

    private Object newBlockPos(int x, int y, int z) throws Throwable {
        Class<?> bp = loadNms("net.minecraft.core.BlockPos");
        return bp.getConstructor(int.class, int.class, int.class).newInstance(x, y, z);
    }

    private Object defaultBlockState(String blockId) throws Throwable {
        Class<?> regCls = loadNms("net.minecraft.core.registries.BuiltInRegistries");
        Object blockReg = regCls.getField("BLOCK").get(null);
        Class<?> rlCls = loadNms("net.minecraft.resources.ResourceLocation");
        Object rl = rlCls.getMethod("parse", String.class).invoke(null, blockId);
        Object block = invokeMethod(blockReg, "get", new Class<?>[]{rlCls}, new Object[]{rl});
        return invokeNoArg(block, "defaultBlockState");
    }

    private Object setBlockProperty(Object blockState, String propName, Object value) throws Throwable {
        Collection<?> props = (Collection<?>) invokeNoArg(blockState, "getProperties");
        for (Object prop : props) {
            String name = (String) invokeNoArg(prop, "getName");
            if (propName.equals(name)) {
                Class<?> propCls = loadNms("net.minecraft.world.level.block.state.properties.Property");
                Method setVal = blockState.getClass().getMethod("setValue", propCls, Comparable.class);
                return setVal.invoke(blockState, prop, value);
            }
        }
        return blockState;
    }

    private void setNmsBlock(int x, int y, int z, Object blockState) throws Throwable {
        Object pos = newBlockPos(x, y, z);
        Class<?> bpCls = pos.getClass();
        Class<?> bsCls = loadNms("net.minecraft.world.level.block.state.BlockState");
        Method setBlock = serverLevel.getClass().getMethod("setBlock", bpCls, bsCls, int.class);
        setBlock.invoke(serverLevel, pos, blockState, 3);
    }

    private Object getNmsBlockState(int x, int y, int z) throws Throwable {
        Object pos = newBlockPos(x, y, z);
        return serverLevel.getClass().getMethod("getBlockState", pos.getClass()).invoke(serverLevel, pos);
    }

    private Object getNmsBlockEntity(int x, int y, int z) throws Throwable {
        Object pos = newBlockPos(x, y, z);
        return serverLevel.getClass().getMethod("getBlockEntity", pos.getClass()).invoke(serverLevel, pos);
    }

    private Object newNmsItemStack(String itemId, int count) throws Throwable {
        Class<?> regCls = loadNms("net.minecraft.core.registries.BuiltInRegistries");
        Object itemReg = regCls.getField("ITEM").get(null);
        Class<?> rlCls = loadNms("net.minecraft.resources.ResourceLocation");
        Object rl = rlCls.getMethod("parse", String.class).invoke(null, itemId);
        Object item = invokeMethod(itemReg, "get", new Class<?>[]{rlCls}, new Object[]{rl});
        Class<?> itemLikeCls = loadNms("net.minecraft.world.level.ItemLike");
        Class<?> stackCls = loadNms("net.minecraft.world.item.ItemStack");
        return stackCls.getConstructor(itemLikeCls, int.class).newInstance(item, count);
    }

    private Object emptyNmsItemStack() throws Throwable {
        Class<?> stackCls = loadNms("net.minecraft.world.item.ItemStack");
        return stackCls.getField("EMPTY").get(null);
    }

    private boolean isNmsStackEmpty(Object stack) throws Throwable {
        if (stack == null) {
            return true;
        }
        return (Boolean) invokeNoArg(stack, "isEmpty");
    }

    private int nmsStackCount(Object stack) throws Throwable {
        if (stack == null || isNmsStackEmpty(stack)) {
            return 0;
        }
        return ((Number) invokeNoArg(stack, "getCount")).intValue();
    }

    private Object getVaultItemHandler(Object vaultController) throws Throwable {
        Field capField = findField(vaultController.getClass(), "itemCapability");
        capField.setAccessible(true);
        Object cap = capField.get(vaultController);
        if (cap == null) {
            Method initCap = findMethod(vaultController.getClass(), "initCapability", 0);
            if (initCap != null) {
                initCap.setAccessible(true);
                initCap.invoke(vaultController);
                cap = capField.get(vaultController);
            }
        }
        if (cap != null) {
            Method getM = findMethod(cap.getClass(), "getCapability", 0);
            if (getM != null) {
                Object h = getM.invoke(cap);
                if (h != null) {
                    return h;
                }
            }
        }
        return invokeNoArg(vaultController, "getInventoryOfBlock");
    }

    private void insertIronIntoHandler(Object handler, int count) throws Throwable {
        Object stack = newNmsItemStack("minecraft:iron_ingot", count);
        int slots = ((Number) invokeNoArg(handler, "getSlots")).intValue();
        Method insert = findMethod(handler.getClass(), "insertItem", 3);
        Object rem = stack;
        for (int s = 0; s < slots && !isNmsStackEmpty(rem); s++) {
            rem = insert.invoke(handler, s, rem, false);
        }
    }

    private int countIronInHandler(Object handler) throws Throwable {
        if (handler == null) {
            return 0;
        }
        int total = 0;
        int slots = ((Number) invokeNoArg(handler, "getSlots")).intValue();
        Method getSlot = handler.getClass().getMethod("getStackInSlot", int.class);
        for (int s = 0; s < slots; s++) {
            Object st = getSlot.invoke(handler, s);
            total += countIronInStack(st);
        }
        return total;
    }

    private int countIronInPackager(Object packager) throws Throwable {
        if (packager == null) {
            return 0;
        }
        int total = 0;
        total += countIronInStack(getFieldValue(packager, "heldBox"));
        Object queued = getFieldValue(packager, "queuedExitingPackages");
        if (queued instanceof Iterable<?> it) {
            for (Object bis : it) {
                Object st = getFieldValue(bis, "stack");
                int cnt = ((Number) getFieldValue(bis, "count")).intValue();
                int perBox = countIronInStack(st);
                int stackCnt = Math.max(1, nmsStackCount(st));
                total += (perBox / stackCnt) * Math.max(1, cnt);
            }
        }
        return total;
    }

    private int countIronInStack(Object stack) throws Throwable {
        if (stack == null || isNmsStackEmpty(stack)) {
            return 0;
        }
        Object item = invokeNoArg(stack, "getItem");
        Class<?> regCls = loadNms("net.minecraft.core.registries.BuiltInRegistries");
        Object itemReg = regCls.getField("ITEM").get(null);
        Object key = invokeMethod(itemReg, "getKey", new Class<?>[]{Object.class}, new Object[]{item});
        String id = String.valueOf(key);
        if ("minecraft:iron_ingot".equals(id)) {
            return nmsStackCount(stack);
        }
        // Check if it is a Create PackageItem
        Class<?> pkgItemCls = loadNms("com.simibubi.create.content.logistics.box.PackageItem");
        if (pkgItemCls.isInstance(item)) {
            Method getContents = pkgItemCls.getMethod("getContents", stack.getClass());
            Object contentsHandler = getContents.invoke(null, stack);
            return countIronInHandler(contentsHandler);
        }
        return 0;
    }

    private Object enumConstant(String enumClassName, String name) throws Throwable {
        @SuppressWarnings({"unchecked", "rawtypes"})
        Class<? extends Enum> cls = (Class<? extends Enum>) loadNms(enumClassName);
        @SuppressWarnings("unchecked")
        Object val = Enum.valueOf(cls, name);
        return val;
    }

    private static Object invokeNoArg(Object target, String name) throws Throwable {
        Method m = findExactMethod(target.getClass(), name);
        if (m == null) {
            m = findMethod(target.getClass(), name, 0);
        }
        if (m == null) {
            throw new NoSuchMethodException(target.getClass().getName() + "." + name + "()");
        }
        m.setAccessible(true);
        return m.invoke(target);
    }

    private static Object invokeMethod(Object target, String name, Class<?>[] types, Object[] args) throws Throwable {
        Method m = findExactMethod(target.getClass(), name, types);
        if (m == null) {
            m = findMethod(target.getClass(), name, types.length);
        }
        if (m == null) {
            throw new NoSuchMethodException(target.getClass().getName() + "." + name + "/" + types.length);
        }
        m.setAccessible(true);
        return m.invoke(target, args);
    }

    private static Method findExactMethod(Class<?> cls, String name, Class<?>... types) {
        try {
            return cls.getMethod(name, types);
        } catch (NoSuchMethodException | LinkageError ignored) {
        }
        for (Class<?> c = cls; c != null; c = c.getSuperclass()) {
            try {
                return c.getDeclaredMethod(name, types);
            } catch (NoSuchMethodException | LinkageError ignored) {
            }
        }
        return null;
    }

    private static Method findMethod(Class<?> cls, String name, int paramCount) {
        for (Class<?> c = cls; c != null; c = c.getSuperclass()) {
            try {
                for (Method m : c.getDeclaredMethods()) {
                    if (m.getName().equals(name) && m.getParameterCount() == paramCount) {
                        return m;
                    }
                }
            } catch (LinkageError ignored) {
            }
        }
        try {
            for (Method m : cls.getMethods()) {
                if (m.getName().equals(name) && m.getParameterCount() == paramCount) {
                    return m;
                }
            }
        } catch (LinkageError ignored) {
        }
        return null;
    }

    private static Field findField(Class<?> cls, String name) {
        for (Class<?> c = cls; c != null; c = c.getSuperclass()) {
            try {
                return c.getDeclaredField(name);
            } catch (NoSuchFieldException ignored) {
            }
        }
        return null;
    }

    private static Object getFieldValue(Object target, String name) throws Throwable {
        Field f = findField(target.getClass(), name);
        if (f == null) {
            throw new NoSuchFieldException(target.getClass().getName() + "." + name);
        }
        f.setAccessible(true);
        return f.get(target);
    }

    private static void setFieldValue(Object target, String name, Object val) throws Throwable {
        Field f = findField(target.getClass(), name);
        if (f == null) {
            throw new NoSuchFieldException(target.getClass().getName() + "." + name);
        }
        f.setAccessible(true);
        f.set(target, val);
    }

    private static String stackTraceOf(Throwable t) {
        StringWriter sw = new StringWriter();
        t.printStackTrace(new PrintWriter(sw));
        String s = sw.toString();
        return s.length() > 3000 ? s.substring(0, 3000) : s;
    }

    private static String toJson(Object obj) {
        if (obj == null) return "null";
        if (obj instanceof Boolean b) return b.toString();
        if (obj instanceof Number n) return n.toString();
        if (obj instanceof String s) {
            StringBuilder sb = new StringBuilder("\"");
            for (int i = 0; i < s.length(); i++) {
                char c = s.charAt(i);
                switch (c) {
                    case '"' -> sb.append("\\\"");
                    case '\\' -> sb.append("\\\\");
                    case '\n' -> sb.append("\\n");
                    case '\r' -> sb.append("\\r");
                    case '\t' -> sb.append("\\t");
                    default -> {
                        if (c < 0x20) sb.append(String.format("\\u%04x", (int) c));
                        else sb.append(c);
                    }
                }
            }
            sb.append('"');
            return sb.toString();
        }
        if (obj instanceof Map<?, ?> map) {
            StringBuilder sb = new StringBuilder("{");
            boolean first = true;
            for (Map.Entry<?, ?> e : map.entrySet()) {
                if (!first) sb.append(',');
                first = false;
                sb.append(toJson(String.valueOf(e.getKey()))).append(':').append(toJson(e.getValue()));
            }
            sb.append('}');
            return sb.toString();
        }
        if (obj instanceof List<?> list) {
            StringBuilder sb = new StringBuilder("[");
            for (int i = 0; i < list.size(); i++) {
                if (i > 0) sb.append(',');
                sb.append(toJson(list.get(i)));
            }
            sb.append(']');
            return sb.toString();
        }
        return toJson(String.valueOf(obj));
    }
}
