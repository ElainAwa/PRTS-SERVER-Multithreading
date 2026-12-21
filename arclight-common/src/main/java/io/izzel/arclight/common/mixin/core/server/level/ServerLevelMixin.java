package io.izzel.arclight.common.mixin.core.server.level;

import com.google.common.collect.Iterators;
import com.google.common.collect.Lists;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.common.bridge.bukkit.CraftServerBridge;
import io.izzel.arclight.common.bridge.core.entity.EntityBridge;
import io.izzel.arclight.common.bridge.core.server.level.ServerPlayerBridge;
import io.izzel.arclight.common.bridge.core.world.IInventoryBridge;
import io.izzel.arclight.common.bridge.core.server.MinecraftServerBridge;
import io.izzel.arclight.common.bridge.core.world.level.ExplosionBridge;
import io.izzel.arclight.common.bridge.core.world.level.levelgen.flat.FlatLevelGeneratorSettingsBridge;
import io.izzel.arclight.common.bridge.core.world.server.ServerChunkCacheBridge;
import io.izzel.arclight.common.bridge.core.server.level.ServerLevelBridge;
import io.izzel.arclight.common.bridge.core.world.level.storage.DerivedLevelDataBridge;
import io.izzel.arclight.common.bridge.core.world.level.storage.LevelStorageSourceBridge;
import io.izzel.arclight.common.bridge.core.world.level.saveddata.maps.MapItemSavedDataBridge;
import io.izzel.arclight.common.bridge.core.world.level.storage.PrimaryLevelDataBridge;
import io.izzel.arclight.common.mixin.core.world.level.LevelMixin;
import io.izzel.arclight.common.mod.mixins.annotation.CreateConstructor;
import io.izzel.arclight.common.mod.mixins.annotation.ShadowConstructor;
import io.izzel.arclight.common.mod.server.ArclightServer;
import io.izzel.arclight.common.mod.server.entity.ArclightSpawnReason;
import io.izzel.arclight.common.mod.server.event.ArclightEventFactory;
import io.izzel.arclight.common.mod.server.world.BukkitValueSkip;
import io.izzel.arclight.common.mod.server.world.LevelPersistentData;
import io.izzel.arclight.common.mod.server.world.WorldSymlink;
import io.izzel.arclight.common.mod.util.ArclightCaptures;
import io.izzel.arclight.common.mod.util.DelegateWorldInfo;
import io.izzel.arclight.common.mod.util.DistValidate;
import io.izzel.arclight.common.prts.kernel.domain.entity.EntityDueCapture;
import io.izzel.arclight.common.prts.kernel.domain.entity.ownership.EntityTickOwnership;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.ServerThreadOwnerPhase;
import io.izzel.arclight.i18n.ArclightConfig;
import io.izzel.arclight.mixin.Decorate;
import io.izzel.arclight.mixin.DecorationOps;
import io.izzel.arclight.mixin.Local;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.progress.ChunkProgressListener;
import net.minecraft.util.ProgressListener;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Container;
import net.minecraft.world.RandomSequences;
import net.minecraft.world.TickRateManager;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.level.CustomSpawner;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.dimension.end.EndDragonFight;
import net.minecraft.world.level.entity.EntityTickList;
import net.minecraft.world.level.entity.PersistentEntitySectionManager;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.levelgen.FlatLevelSource;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.saveddata.maps.MapId;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import net.minecraft.world.level.storage.*;
import net.minecraft.world.phys.Vec3;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.craftbukkit.v.CraftWorld;
import org.bukkit.craftbukkit.v.block.CraftBlockState;
import org.bukkit.craftbukkit.v.entity.CraftHumanEntity;
import org.bukkit.craftbukkit.v.event.CraftEventFactory;
import org.bukkit.craftbukkit.v.generator.CustomChunkGenerator;
import org.bukkit.craftbukkit.v.generator.CustomWorldChunkManager;
import org.bukkit.craftbukkit.v.util.CraftNamespacedKey;
import org.bukkit.craftbukkit.v.util.WorldUUID;
import org.bukkit.entity.HumanEntity;
import org.bukkit.entity.LightningStrike;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.server.MapInitializeEvent;
import org.bukkit.event.weather.LightningStrikeEvent;
import org.bukkit.event.world.GenericGameEvent;
import org.bukkit.event.world.TimeSkipEvent;
import org.bukkit.event.world.WorldSaveEvent;
import org.jetbrains.annotations.Nullable;
import org.objectweb.asm.Opcodes;
import org.spigotmc.SpigotWorldConfig;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import javax.annotation.Nonnull;
import java.util.ConcurrentModificationException;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;

@Mixin(ServerLevel.class)
public abstract class ServerLevelMixin extends LevelMixin implements ServerLevelBridge {

    // @formatter:off
    @Shadow public abstract boolean addFreshEntity(Entity entityIn);
    @Shadow public abstract boolean addWithUUID(Entity entityIn);
    @Shadow public abstract <T extends ParticleOptions> int sendParticles(T type, double posX, double posY, double posZ, int particleCount, double xOffset, double yOffset, double zOffset, double speed);
    @Shadow protected abstract boolean sendParticles(ServerPlayer player, boolean longDistance, double posX, double posY, double posZ, Packet<?> packet);
    @Shadow @Nonnull public abstract MinecraftServer getServer();
    @Shadow @Final private List<ServerPlayer> players;
    @Shadow public abstract ServerChunkCache getChunkSource();
    @Shadow protected abstract void wakeUpAllPlayers();
    @Shadow @Final private ServerChunkCache chunkSource;
    @Shadow @Final public ServerLevelData serverLevelData;
    @Shadow @Final private PersistentEntitySectionManager<Entity> entityManager;
    @Shadow @Final private EntityTickList entityTickList;
    @Shadow private boolean shouldDiscardEntity(Entity entity) { throw new AssertionError(); }
    @Shadow public abstract TickRateManager tickRateManager();
    @Shadow public abstract DimensionDataStorage getDataStorage();
    @Shadow protected abstract void addPlayer(ServerPlayer serverPlayer);
    @Shadow @Nullable public abstract Entity getEntity(int i);
    @Shadow public abstract void sendBlockUpdated(BlockPos blockPos, BlockState blockState, BlockState blockState2, int i);
    @Shadow @javax.annotation.Nullable private EndDragonFight dragonFight;
    // @formatter:on

    @SuppressWarnings({"FieldCanBeLocal", "unused"})
    public PrimaryLevelData K; // Stupid CraftBukkit patch.
    public LevelStorageSource.LevelStorageAccess convertable;
    public UUID uuid;
    public ResourceKey<LevelStem> typeKey;

    @Override
    public ResourceKey<LevelStem> getTypeKey() {
        return this.typeKey;
    }

    @ShadowConstructor
    public void arclight$constructor(MinecraftServer minecraftServer, Executor backgroundExecutor, LevelStorageSource.LevelStorageAccess levelSave, ServerLevelData worldInfo, ResourceKey<Level> dimension, LevelStem levelStem, ChunkProgressListener statusListener, boolean isDebug, long seed, List<CustomSpawner> specialSpawners, boolean shouldBeTicking, RandomSequences seq) {
        throw new RuntimeException();
    }

    @CreateConstructor
    public void arclight$constructor(MinecraftServer server, Executor backgroundExecutor, LevelStorageSource.LevelStorageAccess levelSave, PrimaryLevelData worldInfo, ResourceKey<Level> dimension, LevelStem levelStem, ChunkProgressListener statusListener, boolean isDebug, long seed, List<CustomSpawner> specialSpawners, boolean shouldBeTicking, RandomSequences seq, org.bukkit.World.Environment env, org.bukkit.generator.ChunkGenerator gen, org.bukkit.generator.BiomeProvider biomeProvider) {
        var craftBridge = (CraftServerBridge)(Object) ((MinecraftServerBridge) server).bridge$getServer();
        assert craftBridge != null; // Already checked in bridge
        // We have no way but store it somewhere and use a default value
        // in order to avoid having to pass them as arguments.
        craftBridge.bridge$offerEnvironmentCache(worldInfo.getLevelName(), env);
        craftBridge.bridge$offerGeneratorCache(worldInfo.getLevelName(), gen);
        craftBridge.bridge$offerBiomeProviderCache(worldInfo.getLevelName(), biomeProvider);
        arclight$constructor(server, backgroundExecutor, levelSave, worldInfo, dimension, levelStem, statusListener, isDebug, seed, specialSpawners, shouldBeTicking, seq);
    }

    // Support custom chunk generator; in consistency with CraftBukkit
    // The real part is inside ServerChunkCache, when initializing ChunkMap (in ctor).
    // A generator state is created, which is later used for chunk generation.
    // Previously we didn't modify it before ChunkMap is created,
    // which in turn cause custom world generation from Bukkit failing to work.
    @Decorate(method = "<init>", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/dimension/LevelStem;generator()Lnet/minecraft/world/level/chunk/ChunkGenerator;"))
    private ChunkGenerator arclight$initChunkGenerator(LevelStem instance, @Local(ordinal = -1) MinecraftServer server, @Local(ordinal = -1) ServerLevelData worldInfo) throws Throwable {
        // Pulling up world info init since level info is used when selecting ChunkGenerator.
        if (arclight$isActual() && worldInfo instanceof PrimaryLevelData primary) {
            this.K = primary;
        } else {
            // damn spigot again
            this.K = DelegateWorldInfo.wrap(worldInfo);
        }

        if (arclight$isActual()) {
            var craftBridge = (CraftServerBridge) (Object) ((MinecraftServerBridge) server).bridge$getServer();

            this.biomeProvider = craftBridge.bridge$consumeBiomeProviderCache(worldInfo.getLevelName());
            this.generator = craftBridge.bridge$consumeGeneratorCache(worldInfo.getLevelName());
            this.environment = craftBridge.bridge$consumeEnvironmentCache(worldInfo.getLevelName());

            if (this.environment == null) {
                // Select world environment for vanilla/mod world creation
                if (instance.type().is(LevelStem.OVERWORLD.location())) {
                    this.environment = World.Environment.NORMAL;
                } else if (instance.type().is(LevelStem.NETHER.location())) {
                    this.environment = World.Environment.NETHER;
                } else if (instance.type().is(LevelStem.END.location())) {
                    this.environment = World.Environment.THE_END;
                } else {
                    // Don't use CUSTOM; it's not even supported in Multiverse
                    // this.environment = World.Environment.CUSTOM;
                    this.environment = World.Environment.NORMAL;
                }
            }

            // Now we create the CraftWorld
            this.world = new CraftWorld((ServerLevel) (Object) this, generator, biomeProvider, environment);
        }

        ChunkGenerator raw = (ChunkGenerator) DecorationOps.callsite().invoke(instance);
        if (arclight$isActual()) {
            // Data needed by getWorld() are all initialized for possible creating CraftWorld.
            // CraftBukkit start: select custom chunk generator
            if (biomeProvider != null) {
                BiomeSource biomeSource = new CustomWorldChunkManager(getWorld(), biomeProvider, getServer().registryAccess().registryOrThrow(Registries.BIOME));
                if (raw instanceof NoiseBasedChunkGenerator noise) {
                    raw = new NoiseBasedChunkGenerator(biomeSource, noise.settings);
                } else if (raw instanceof FlatLevelSource flat) {
                    raw = new FlatLevelSource(((FlatLevelGeneratorSettingsBridge) flat.settings()).bridge$withBiomeSource(biomeSource));
                } else {
                    ArclightServer.LOGGER.warn("Level {} has unknown customized generator -- requested biome provider won't be satisfied.", this.serverLevelData.getLevelName());
                }
            }
            if (generator != null) {
                raw = new CustomChunkGenerator((ServerLevel) (Object) this, raw, generator);
            }
            // CraftBukkit end
        }
        return raw;
    }

    @Redirect(method = "<init>", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/MinecraftServer;getWorldData()Lnet/minecraft/world/level/storage/WorldData;"))
    private WorldData arclight$useRespective(MinecraftServer server) {
        return K;
    }

    @Inject(method = "<init>", at = @At("RETURN"))
    private void arclight$init(MinecraftServer minecraftServer, Executor backgroundExecutor, LevelStorageSource.LevelStorageAccess levelSave, ServerLevelData worldInfo, ResourceKey<Level> dimension, LevelStem levelStem, ChunkProgressListener statusListener, boolean isDebug, long seed, List<CustomSpawner> specialSpawners, boolean shouldBeTicking, RandomSequences seq, CallbackInfo ci) {
        this.pvpMode = minecraftServer.isPvpAllowed();
        this.convertable = levelSave;
        if (arclight$isActual() && this.dragonFight == null && this.environment == World.Environment.THE_END) {
            this.dragonFight = new EndDragonFight((ServerLevel)(Object) this, K.worldGenOptions().seed(), K.endDragonFightData());
        }
        var typeKey = ((LevelStorageSourceBridge.LevelStorageAccessBridge) levelSave).bridge$getTypeKey();
        if (typeKey != null) {
            this.typeKey = typeKey;
        } else {
            var dimensions = getServer().registryAccess().registryOrThrow(Registries.LEVEL_STEM);
            var key = dimensions.getResourceKey(levelStem);
            if (key.isPresent()) {
                this.typeKey = key.get();
            } else {
                ArclightServer.LOGGER.warn("Assign {} to unknown level stem {}", dimension.location(), levelStem);
                this.typeKey = ResourceKey.create(Registries.LEVEL_STEM, dimension.location());
            }
            if (worldInfo instanceof DerivedLevelData data) {
                ((DerivedLevelDataBridge) worldInfo).bridge$setDimType(this.getTypeKey());
                if (ArclightConfig.spec().getCompat().isSymlinkWorld()) {
                    WorldSymlink.create(data, levelSave.getDimensionPath(this.dimension()).toFile());
                }
            }
        }
        this.spigotConfig = new SpigotWorldConfig(worldInfo.getLevelName());
        this.uuid = WorldUUID.getUUID(levelSave.getDimensionPath(this.dimension()).toFile());
        ((ServerChunkCacheBridge) this.chunkSource).bridge$setViewDistance(spigotConfig.viewDistance);
        ((ServerChunkCacheBridge) this.chunkSource).bridge$setSimulationDistance(spigotConfig.simulationDistance);
        if (arclight$isActual()) {
            ((PrimaryLevelDataBridge) this.K).bridge$setWorld((ServerLevel) (Object) this);
            var data = this.getDataStorage().computeIfAbsent(LevelPersistentData.factory(), "bukkit_pdc");
            if (!BukkitValueSkip.runIfWorld(this.world, () -> {
                this.getWorld().readBukkitValues(data.getTag());
                this.getCraftServer().addWorld(this.getWorld());
            })) {
                BukkitValueSkip.markAndLog("load");
            }
        }
    }

    @Inject(method = "saveLevelData", at = @At("RETURN"))
    private void arclight$savePdc(CallbackInfo ci) {
        var data = this.getDataStorage().computeIfAbsent(LevelPersistentData.factory(), "bukkit_pdc");
        data.save(this.world);
    }

    @Inject(method = "gameEvent", cancellable = true, at = @At("HEAD"))
    private void arclight$gameEventEvent(Holder<GameEvent> holder, Vec3 pos, GameEvent.Context context, CallbackInfo ci) {
        // Skip GenericGameEvent allocation and host roundtrip when no plugin listener is registered.
        if (GenericGameEvent.getHandlerList().getRegisteredListeners().length == 0) {
            return;
        }
        var entity = context.sourceEntity();
        var i = holder.value().notificationRadius();
        boolean cancelled = io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerHostEventDispatch
            .callOnHost(() -> {
                GenericGameEvent event = new GenericGameEvent(
                    org.bukkit.GameEvent.getByKey(CraftNamespacedKey.fromMinecraft(
                        BuiltInRegistries.GAME_EVENT.getKey(holder.value()))),
                    new Location(this.getWorld(), pos.x(), pos.y(), pos.z()),
                    (entity == null) ? null : entity.bridge$getBukkitEntity(), i,
                    !Bukkit.isPrimaryThread());
                Bukkit.getPluginManager().callEvent(event);
                return event.isCancelled();
            });
        if (cancelled) {
            ci.cancel();
        }
    }

    public LevelChunk getChunkIfLoaded(int x, int z) {
        return this.chunkSource.getChunk(x, z, false);
    }

    public <T extends ParticleOptions> int sendParticles(final ServerPlayer sender, final T t0, final double d0, final double d1, final double d2, final int i, final double d3, final double d4, final double d5, final double d6, final boolean force) {
        ClientboundLevelParticlesPacket packet = new ClientboundLevelParticlesPacket(t0, force, d0, d1, d2, (float) d3, (float) d4, (float) d5, (float) d6, i);
        int j = 0;
        for (ServerPlayer entity : this.players) {
            if (sender == null || ((ServerPlayerBridge) entity).bridge$getBukkitEntity().canSee(((ServerPlayerBridge) sender).bridge$getBukkitEntity())) {
                if (this.sendParticles(entity, force, d0, d1, d2, packet)) {
                    ++j;
                }
            }
        }
        return j;
    }

    @Override
    public LevelStorageSource.LevelStorageAccess bridge$getConvertable() {
        return this.convertable;
    }

    /** Runs a pending owner body exactly at the original host call, then lets the wrapper fire its
     * normal Post, profiler, passenger and post-tick steps; non-owner rows keep the original call.
     * The redirect targets only this call site; the existing postTick injection at the same call
     * remains after it, so no manual Post/portal is added and call-site redirects must not be
     * combined without rechecking this order. */
    @Redirect(method = "tickNonPassenger", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/entity/Entity;tick()V"))
    private void prts$ownerBodyAtTickCall(Entity entityIn) {
        if (ServerThreadOwnerPhase.hasPending(entityIn)
            && ServerThreadOwnerPhase.runPendingAtBody(entityIn)) {
            ServerThreadOwnerPhase.traceHostEntry(entityIn, false);
            return;
        }
        if (ServerThreadOwnerPhase.ownerPhaseActive()) {
            EntityTickOwnership.noteHostEntityExecuted(true, entityIn instanceof Villager);
        }
        ServerThreadOwnerPhase.traceHostEntry(entityIn, true);
        entityIn.tick();
    }

    @Inject(method = "tickNonPassenger", at = @At(value = "INVOKE", shift = At.Shift.AFTER, target = "Lnet/minecraft/world/entity/Entity;tick()V"))
    private void arclight$tickPortal(Entity entityIn, CallbackInfo ci) {
        if (io.izzel.arclight.common.prts.kernel.domain.entity.owner.ServerThreadOwnerPhase
            .isDeferred(entityIn)) {
            return;
        }
        ((EntityBridge) entityIn).bridge$postTick();
    }

    @Inject(method = "tickPassenger", at = @At(value = "INVOKE", shift = At.Shift.AFTER, target = "Lnet/minecraft/world/entity/Entity;rideTick()V"))
    private void arclight$tickPortalPassenger(Entity ridingEntity, Entity passengerEntity, CallbackInfo ci) {
        if (io.izzel.arclight.common.prts.kernel.domain.entity.owner.ServerThreadOwnerPhase
            .isDeferred(passengerEntity)) {
            return;
        }
        ((EntityBridge) passengerEntity).bridge$postTick();
    }

    /**
     * Freezes the level's native entity tick set immediately before the host iterates it. The
     * kernel's dispatch work source must be the rows the host itself will tick in this tick rather
     * than a whole-world scan, and the set must be frozen before any row of it ticks. The forEach
     * call is the iteration the host runs, so injecting at that call sees exactly the rows this
     * tick's iteration will visit; a tick head would run before other tick phases and an iteration
     * callback would freeze rows after earlier rows had already ticked. The capture does nothing
     * unless the kernel and its job graph are declared and either the dispatch plan or the owner
     * phase is declared, so a process that does not run the kernel keeps the host loop unchanged; a
     * failed freeze is dropped and the kernel keeps its legacy work source for the tick instead of
     * planning a partial window.
     */
    private final long[] prts$chunkRangeKeys = new long[8192];
    private final int[] prts$chunkRangeGen = new int[8192];
    private final boolean[] prts$chunkRangeVal = new boolean[8192];
    private int prts$chunkRangeTickGen;
    private final java.util.ArrayList<Entity> prts$dueEntities = new java.util.ArrayList<>(64);
    private boolean prts$regionBatchActive;

    @Inject(method = "tick", at = @At(value = "INVOKE", shift = At.Shift.BEFORE,
        target = "Lnet/minecraft/world/level/entity/EntityTickList;forEach(Ljava/util/function/Consumer;)V"))
    private void prts$freezeEntityDueWindow(BooleanSupplier hasTimeLeft, CallbackInfo ci) {
        this.prts$regionBatchActive = false;
        if (io.izzel.arclight.common.prts.support.PrtsHostTickCalls.ARMED) {
            io.izzel.arclight.common.prts.support.PrtsHostTickCalls.beginTick();
        }
        if (!EntityDueCapture.armed()) {
            return;
        }
        ServerLevel selfLevel = (ServerLevel) (Object) this;
        if (io.izzel.arclight.common.prts.kernel.domain.entity.owner.RegionEntityBatchRuntime
                .hasPreparedWave(selfLevel)
            || io.izzel.arclight.common.prts.kernel.domain.entity.owner.RegionEntityBatchRuntime
                .canHandle(selfLevel, this.entityTickList)) {
            this.prts$regionBatchActive = true;
            return;
        }
        try {
            ServerLevel level = (ServerLevel) (Object) this;
            EntityDueCapture.begin(level.getServer().getTickCount(),
                level.dimension().location().toString(), this.entityManager.count());
            var distanceManager = this.getChunkSource().chunkMap.getDistanceManager();
            java.util.ArrayList<Entity> dueList = this.prts$dueEntities;
            boolean capturedParallel = false;
            if (this.entityTickList instanceof ServerThreadOwnerPhase.EntityTickListSnapshot snap) {
                Entity[] snapshot = snap.prts$snapshotArray();
                if (snapshot.length >= 512) {
                    var tickRate = this.tickRateManager();
                    capturedParallel = ServerThreadOwnerPhase.captureDueSnapshotParallel(
                        snapshot, this::shouldDiscardEntity, tickRate::isEntityFrozen,
                        distanceManager::inEntityTickingRange, dueList);
                }
            }
            if (!capturedParallel) {
                int gen = ++this.prts$chunkRangeTickGen;
                if (gen == 0) {
                    java.util.Arrays.fill(this.prts$chunkRangeGen, 0);
                    gen = ++this.prts$chunkRangeTickGen;
                }
                long[] cacheKeys = this.prts$chunkRangeKeys;
                int[] cacheGen = this.prts$chunkRangeGen;
                boolean[] cacheVal = this.prts$chunkRangeVal;
                int activeGen = gen;
                dueList.clear();
                this.entityTickList.forEach(entity -> {
                    if (entity.isRemoved() || this.shouldDiscardEntity(entity)
                        || this.tickRateManager().isEntityFrozen(entity)) {
                        return;
                    }
                    long chunkLong = entity.chunkPosition().toLong();
                    int cx = (int) chunkLong;
                    int cz = (int) (chunkLong >>> 32);
                    int slot = (cx & 127) | ((cz & 63) << 7);
                    boolean inRange;
                    if (cacheGen[slot] == activeGen && cacheKeys[slot] == chunkLong) {
                        inRange = cacheVal[slot];
                    } else {
                        inRange = distanceManager.inEntityTickingRange(chunkLong);
                        cacheKeys[slot] = chunkLong;
                        cacheGen[slot] = activeGen;
                        cacheVal[slot] = inRange;
                    }
                    if (inRange) {
                        dueList.add(entity);
                    }
                });
                ServerThreadOwnerPhase.captureDueEntities(dueList);
            }
            EntityDueCapture.end();
        } catch (Throwable failure) {
            this.prts$dueEntities.clear();
            EntityDueCapture.fail(failure);
        }
        // The owner phase runs outside the freeze catch: its TERMINAL must propagate unchanged so
        // the server keeps the vanilla crash semantics instead of being recorded as a failed freeze.
        ServerLevel ownerLevel = (ServerLevel) (Object) this;
        try {
            io.izzel.arclight.common.prts.kernel.domain.entity.owner.ServerThreadOwnerPhase
                .enter(ownerLevel, EntityDueCapture.current(ownerLevel.getServer().getTickCount()));
        } finally {
            io.izzel.arclight.common.prts.kernel.domain.entity.owner.ServerThreadOwnerPhase
                .clearCapturedDueEntities();
            this.prts$dueEntities.clear();
        }
    }

    /** Short-circuits the per-entity host loop for rows already admitted into the deferred batch
     * when PRTS is the sole Pre listener and no observation or activation hooks are active.
     * Unadmitted, passenger, vehicle, removed or external-listener rows still run the vanilla
     * consumer unchanged. */
    @WrapOperation(method = "tick", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/entity/EntityTickList;forEach(Ljava/util/function/Consumer;)V"))
    private void prts$fastDeferEntityTickLoop(EntityTickList list,
                                              java.util.function.Consumer<Entity> action,
                                              Operation<Void> original) {
        ServerLevel level = (ServerLevel) (Object) this;
        if (this.prts$regionBatchActive) {
            if (io.izzel.arclight.common.prts.kernel.domain.entity.owner.RegionEntityBatchRuntime
                    .finishPreparedWave(level, action)
                || io.izzel.arclight.common.prts.kernel.domain.entity.owner.RegionEntityBatchRuntime
                    .runEntityTickWave(level, list, this::shouldDiscardEntity, action)) {
                return;
            }
        }
        this.prts$regionBatchActive = false;
        Object token = ServerThreadOwnerPhase.beginFastDeferHostLoop(level);
        if (token == null) {
            original.call(list, action);
            return;
        }
        long startedAt = System.nanoTime();
        int[] fastCount = new int[1];
        original.call(list, (java.util.function.Consumer<Entity>) entity -> {
            if (!ServerThreadOwnerPhase.tryFastDeferHostTick(token, entity)) {
                action.accept(entity);
            } else {
                fastCount[0]++;
            }
        });
        ServerThreadOwnerPhase.finishFastDeferHostLoop(token, fastCount[0], startedAt);
    }

    /** Observes the level's own discard decision for a pending owner row: the row will not reach
     * its body in this pass, so its frozen seat ends natively instead of blocking later seats. */
    @Inject(method = "shouldDiscardEntity", at = @At("RETURN"))
    private void prts$ownerDiscardDecision(Entity entity, CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ()) {
            ServerThreadOwnerPhase.noteNativeSkip((ServerLevel) (Object) this, entity, "discarded");
        }
    }

    @Inject(method = "tick", at = @At(value = "INVOKE", shift = At.Shift.AFTER,
        target = "Lnet/minecraft/world/level/entity/EntityTickList;forEach(Ljava/util/function/Consumer;)V"))
    private void prts$closeOwnerPhase(BooleanSupplier hasTimeLeft, CallbackInfo ci) {
        if (this.prts$regionBatchActive) {
            this.prts$regionBatchActive = false;
            return;
        }
        ServerLevel level = (ServerLevel) (Object) this;
        io.izzel.arclight.common.prts.kernel.domain.entity.owner.ServerAiStepPrefixProgram
            .finishLevelEntities(level, () -> {
                ServerThreadOwnerPhase.endTick(level);
                if (io.izzel.arclight.common.prts.support.PrtsHostTickCalls.ARMED) {
                    io.izzel.arclight.common.prts.support.PrtsHostTickCalls.endTick();
                }
            });
    }

    @Decorate(method = "tickChunk", at = @At(value = "INVOKE", ordinal = 0, target = "Lnet/minecraft/util/RandomSource;nextInt(I)I"))
    private int arclight$modifyThunderChance(RandomSource instance, int i) throws Throwable {
        return (int) DecorationOps.callsite().invoke(instance, i == 100000 ? spigotConfig.thunderChance : i);
    }

    @Inject(method = "tickChunk", at = @At(value = "INVOKE", ordinal = 0, target = "Lnet/minecraft/server/level/ServerLevel;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z"))
    private void arclight$spawnReasonForSkeletonHorse(LevelChunk levelChunk, int i, CallbackInfo ci) {
        bridge$pushAddEntityReason(CreatureSpawnEvent.SpawnReason.LIGHTNING);
    }

    @Decorate(method = "tickChunk", at = @At(value = "INVOKE", ordinal = 1, target = "Lnet/minecraft/server/level/ServerLevel;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z"))
    private boolean arclight$spawnReasonForLightning(ServerLevel instance, Entity entity) throws Throwable {
        if (DistValidate.isValid(this)) {
            LightningStrikeEvent lightning = CraftEventFactory.callLightningStrikeEvent((LightningStrike) entity.bridge$getBukkitEntity(), LightningStrikeEvent.Cause.WEATHER);
            if (lightning.isCancelled()) {
                return false;
            }
        }
        return (boolean) DecorationOps.callsite().invoke(instance, entity);
    }

    public boolean strikeLightning(Entity entity) {
        return this.strikeLightning(entity, LightningStrikeEvent.Cause.UNKNOWN);
    }

    public boolean strikeLightning(Entity entity, LightningStrikeEvent.Cause cause) {
        if (arclight$cause != null) {
            cause = arclight$cause;
            arclight$cause = null;
        }
        if (DistValidate.isValid(this)) {
            LightningStrikeEvent lightning = CraftEventFactory.callLightningStrikeEvent((LightningStrike) entity.bridge$getBukkitEntity(), cause);
            if (lightning.isCancelled()) {
                return false;
            }
        }
        return this.addFreshEntity(entity);
    }

    @Decorate(method = "tickPrecipitation", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;setBlockAndUpdate(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Z"))
    public boolean arclight$snowForm(ServerLevel level, BlockPos pos, BlockState newState) throws Throwable {
        final var event = ArclightEventFactory.callBlockFormEvent(level, pos, newState, 3, null);
        if (event != null) {
            if (event.isCancelled()) {
                return false;
            }
            newState = ((CraftBlockState) event.getNewState()).getHandle();
        }
        return (boolean) DecorationOps.callsite().invoke(level, pos, newState);
    }

    //TODO: weather cycle for every player

    @Inject(method = "save", at = @At(value = "JUMP", ordinal = 0, opcode = Opcodes.IFNULL))
    private void arclight$worldSaveEvent(ProgressListener progress, boolean flush, boolean skipSave, CallbackInfo ci) {
        if (DistValidate.isValid(this)) {
            Bukkit.getPluginManager().callEvent(new WorldSaveEvent(getWorld()));
        }
    }

    @Inject(method = "save", at = @At("RETURN"))
    private void arclight$saveLevelDat(ProgressListener progress, boolean flush, boolean skipSave, CallbackInfo ci) {
        if (skipSave) {
            return;
        }
        if (this.serverLevelData instanceof PrimaryLevelData worldInfo) {
            worldInfo.setWorldBorder(this.getWorldBorder().createSettings());
            worldInfo.setCustomBossEvents(this.getServer().getCustomBossEvents().save(this.registryAccess()));
            this.convertable.saveDataTag(this.getServer().registryAccess(), worldInfo, this.getServer().getPlayerList().getSingleplayerData());
        } else if (this.dragonFight != null && this.getServer().getWorldData() instanceof PrimaryLevelData worldInfo) {
            // The End uses DerivedLevelData so saveLevelData() updates root WorldData's EndDragonFight
            // after overworld.save() already flushed level.dat; re-persist so dragon state survives restarts.
            ServerLevel overworld = this.getServer().overworld();
            if (overworld != null) {
                worldInfo.setWorldBorder(overworld.getWorldBorder().createSettings());
            }
            worldInfo.setCustomBossEvents(this.getServer().getCustomBossEvents().save(this.registryAccess()));
            this.convertable.saveDataTag(this.getServer().registryAccess(), worldInfo, this.getServer().getPlayerList().getSingleplayerData());
        }
    }

    // Multiworld support: use respective world data
    @Decorate(method = {"saveLevelData", "findNearestMapStructure", "isFlat", "getSeed"}, at = @At(value = "INVOKE", target = "Lnet/minecraft/server/MinecraftServer;getWorldData()Lnet/minecraft/world/level/storage/WorldData;"))
    private WorldData arclight$findNearestMapStructure(MinecraftServer instance) throws Throwable {
        return serverLevelData instanceof PrimaryLevelData primary ? primary : (WorldData) DecorationOps.callsite().invoke(instance);
    }

    @Inject(method = "unload", at = @At("HEAD"))
    public void arclight$closeOnChunkUnloading(LevelChunk chunkIn, CallbackInfo ci) {
        for (BlockEntity tileentity : chunkIn.getBlockEntities().values()) {
            if (tileentity instanceof Container) {
                for (HumanEntity h : Lists.newArrayList(((IInventoryBridge) tileentity).getViewers())) {
                    if (h instanceof CraftHumanEntity) {
                        ((CraftHumanEntity) h).getHandle().closeContainer();
                    }
                }
            }
        }
    }

    private transient boolean arclight$force = false;

    @Decorate(method = "sendParticles(Lnet/minecraft/core/particles/ParticleOptions;DDDIDDDD)I", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;sendParticles(Lnet/minecraft/server/level/ServerPlayer;ZDDDLnet/minecraft/network/protocol/Packet;)Z"))
    public boolean arclight$particleVisible(ServerLevel serverWorld, ServerPlayer player, boolean longDistance, double posX, double posY, double posZ, Packet<?> packet) throws Throwable {
        try {
            return (boolean) DecorationOps.callsite().invoke(serverWorld, player, arclight$force, posX, posY, posZ, packet);
        } finally {
            arclight$force = false;
        }
    }

    public <T extends ParticleOptions> int sendParticles(T type, double posX, double posY, double posZ, int particleCount, double xOffset, double yOffset, double zOffset, double speed, boolean force) {
        arclight$force = force;
        return this.sendParticles(type, posX, posY, posZ, particleCount, xOffset, yOffset, zOffset, speed);
    }

    @Override
    public <T extends ParticleOptions> int bridge$sendParticles(T type, double posX, double posY, double posZ, int particleCount, double xOffset, double yOffset, double zOffset, double speed, boolean force) {
        return this.sendParticles(type, posX, posY, posZ, particleCount, xOffset, yOffset, zOffset, speed, force);
    }

    private transient LightningStrikeEvent.Cause arclight$cause;

    @Override
    public void bridge$pushStrikeLightningCause(LightningStrikeEvent.Cause cause) {
        this.arclight$cause = cause;
    }

    @Override
    public void bridge$strikeLightning(LightningBolt entity, LightningStrikeEvent.Cause cause) {
        strikeLightning(entity, cause);
    }

    private transient CreatureSpawnEvent.SpawnReason arclight$reason;
    // Fix for SPIGOT-6415
    private transient ArclightSpawnReason arclight$extendedReason;

    @Inject(method = "addEntity", cancellable = true, at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/entity/PersistentEntitySectionManager;addNewEntity(Lnet/minecraft/world/level/entity/EntityAccess;)Z"))
    private void arclight$addEntityEvent(Entity entityIn, CallbackInfoReturnable<Boolean> cir) {
        // SPIGOT-6415: Don't call spawn event when reason is null.
        final var reason = arclight$reason;
        arclight$reason = null;
        if (arclight$extendedReason == ArclightSpawnReason.TELEPORT && reason == null) {
            return;
        }
        CreatureSpawnEvent.SpawnReason spawnReason = reason == null ? CreatureSpawnEvent.SpawnReason.DEFAULT : reason;
        if (!arclight$isActual()) {
            return;
        }
        ((EntityBridge) entityIn).arclight$onAddedToLevel();
        if (reason != null) {
            // Keep a spawn reason restored from entity NBT when the add path has no explicit reason.
            ((EntityBridge) entityIn).bridge$setEntitySpawnReason(spawnReason);
        }
        if (!CraftEventFactory.doEntityAddEventCalling((ServerLevel) (Object) this, entityIn, spawnReason)) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "addEntity", at = @At("RETURN"))
    public void arclight$resetReason(Entity entityIn, CallbackInfoReturnable<Boolean> cir) {
        arclight$reason = null;
    }

    @Override
    public void bridge$pushAddEntityReason(CreatureSpawnEvent.SpawnReason reason) {
        // Keep worker-initiated spawn reasons thread-local so parallel entity ticks do not race on arclight$reason.
        if (io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerWorkerSideEffects
                .pushSpawnReasonIfWorker(reason)) {
            return;
        }
        this.arclight$reason = reason;
    }

    @Override
    public CreatureSpawnEvent.SpawnReason bridge$getAddEntityReason() {
        if (io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerWorkerSideEffects.active()) {
            return io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerWorkerSideEffects
                .peekSpawnReasonIfWorker();
        }
        return this.arclight$reason;
    }

    public boolean addFreshEntity(Entity entity, CreatureSpawnEvent.SpawnReason reason) {
        bridge$pushAddEntityReason(reason);
        return addFreshEntity(entity);
    }

    @Override
    public boolean bridge$addEntity(Entity entity, CreatureSpawnEvent.SpawnReason reason) {
        return addFreshEntity(entity, reason);
    }

    public boolean addWithUUID(Entity entity, CreatureSpawnEvent.SpawnReason reason) {
        bridge$pushAddEntityReason(reason);
        return addWithUUID(entity);
    }

    @Inject(method = "addDuringTeleport", at = @At("HEAD"))
    private void arclight$ignoreSpawnOnTeleport(Entity entity, CallbackInfo ci) {
        arclight$extendedReason = ArclightSpawnReason.TELEPORT;
    }

    @Inject(method = "addDuringTeleport", at = @At("RETURN"))
    private void arclight$unsetIgnoreSpawnOnTeleport(Entity entity, CallbackInfo ci) {
        arclight$extendedReason = null;
    }

    public void addDuringTeleport(Entity entity, CreatureSpawnEvent.SpawnReason reason) {
        if (entity instanceof ServerPlayer player) {
            this.addPlayer(player);
        } else if (reason != null) {
            this.addFreshEntity(entity, reason);
        } else {
            arclight$extendedReason = ArclightSpawnReason.TELEPORT;
            addFreshEntity(entity);
            arclight$extendedReason = null;
        }
    }

    @Override
    public boolean bridge$addEntitySerialized(Entity entity, CreatureSpawnEvent.SpawnReason reason) {
        return addWithUUID(entity, reason);
    }

    public boolean tryAddFreshEntityWithPassengers(Entity entity, CreatureSpawnEvent.SpawnReason reason) {
        if (entity.getSelfAndPassengers().map(Entity::getUUID).anyMatch(this.entityManager::isLoaded)) {
            return false;
        }
        return this.bridge$addAllEntities(entity, reason);
    }

    @Override
    public boolean bridge$addAllEntitiesSafely(Entity entity, CreatureSpawnEvent.SpawnReason reason) {
        return tryAddFreshEntityWithPassengers(entity, reason);
    }

    @Decorate(method = "destroyBlockProgress", at = @At(value = "INVOKE", target = "Ljava/util/List;iterator()Ljava/util/Iterator;"))
    private Iterator<ServerPlayer> arclight$limitBreakVisibility(List<ServerPlayer> instance, @Local(ordinal = 0) int id) throws Throwable {
        final var raw = (Iterator<ServerPlayer>) DecorationOps.callsite().invoke(instance);
        final var actor = getEntity(id);
        if (!(actor instanceof ServerPlayerBridge player)) {
            return raw;
        }
        return Iterators.filter(raw, it -> it != null && ((ServerPlayerBridge)it).bridge$getBukkitEntity().canSee(player.bridge$getBukkitEntity()));
    }

    // The caught ConcurrentModificationException is the trace of a collection that is changed while
    // the navigation list is walked; sending the update again keeps the server running, but the
    // guard only hides the interleaving. Which collection that is, and when it may be written,
    // belongs to the world state commit section, so the fallback stays until a world tick decides
    // when a level's collections are allowed to change.
    @Decorate(method = "sendBlockUpdated", at = @At(value = "INVOKE", target = "Ljava/util/Iterator;next()Ljava/lang/Object;"))
    private Object arclight$guardConcurrencyOnNavigation(Iterator<PathNavigation> instance, @Local(ordinal = 0) BlockPos pos, @Local(ordinal = 0) BlockState before, @Local(ordinal = 1) BlockState after, @Local(ordinal = 0) int i) throws Throwable {
        try {
            return DecorationOps.callsite().invoke(instance);
        } catch (ConcurrentModificationException ignored) {
            sendBlockUpdated(pos,  before, after, i);
            return DecorationOps.cancel().invoke();
        }
    }

    @Decorate(method = "explode", inject = true, at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Explosion;interactsWithBlocks()Z"))
    private void arclight$doExplosion(@Local(ordinal = -1) Explosion explosion) throws Throwable {
        if (((ExplosionBridge) explosion).bridge$wasCancelled()) {
            DecorationOps.cancel().invoke(explosion);
            return;
        }
        DecorationOps.blackhole().invoke();
    }

    @Inject(method = "getMapData", at = @At("RETURN"))
    private void arclight$mapSetId(MapId id, CallbackInfoReturnable<MapItemSavedData> cir) {
        var data = cir.getReturnValue();
        if (data != null) {
            ((MapItemSavedDataBridge) data).bridge$setId(id);
        }
    }

    @Inject(method = "setMapData", at = @At("HEAD"))
    private void arclight$mapSetId(MapId id, MapItemSavedData data, CallbackInfo ci) {
        ((MapItemSavedDataBridge) data).bridge$setId(id);
        MapInitializeEvent event = new MapInitializeEvent(((MapItemSavedDataBridge) data).bridge$getMapView());
        Bukkit.getServer().getPluginManager().callEvent(event);
    }

    @Inject(method = "blockUpdated", cancellable = true, at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;updateNeighborsAt(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/Block;)V"))
    private void arclight$returnIfPopulate(BlockPos pos, Block block, CallbackInfo ci) {
        if (populating) {
            ci.cancel();
        }
    }

    @Override
    public BlockEntity getBlockEntity(BlockPos pos, boolean validate) {
        return this.getBlockEntity(pos);
    }

    @Redirect(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;setDayTime(J)V"))
    private void arclight$timeSkip(ServerLevel world, long time) {
        TimeSkipEvent event = new TimeSkipEvent(this.getWorld(), TimeSkipEvent.SkipReason.NIGHT_SKIP, (time - time % 24000L) - this.getDayTime());
        Bukkit.getPluginManager().callEvent(event);
        arclight$timeSkipCancelled = event.isCancelled();
        if (!event.isCancelled()) {
            world.setDayTime(this.getDayTime() + event.getSkipAmount());
        }
    }

    private transient boolean arclight$timeSkipCancelled;

    @Redirect(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;wakeUpAllPlayers()V"))
    private void arclight$notWakeIfCancelled(ServerLevel world) {
        if (!arclight$timeSkipCancelled) {
            this.wakeUpAllPlayers();
        }
        arclight$timeSkipCancelled = false;
    }

    @Override
    public ServerLevel bridge$getMinecraftWorld() {
        return (ServerLevel) (Object) this;
    }

    @ModifyVariable(method = "tickBlock", ordinal = 0, argsOnly = true, at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/state/BlockState;tick(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Lnet/minecraft/util/RandomSource;)V"))
    private BlockPos arclight$captureTickingBlock(BlockPos pos) {
        ArclightCaptures.captureTickingBlock((ServerLevel) (Object) this, pos);
        return pos;
    }

    @ModifyVariable(method = "tickBlock", ordinal = 0, argsOnly = true, at = @At(value = "INVOKE", shift = At.Shift.AFTER, target = "Lnet/minecraft/world/level/block/state/BlockState;tick(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Lnet/minecraft/util/RandomSource;)V"))
    private BlockPos arclight$resetTickingBlock(BlockPos pos) {
        ArclightCaptures.resetTickingBlock();
        return pos;
    }

    @ModifyVariable(method = "tickChunk", ordinal = 0, at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/state/BlockState;randomTick(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Lnet/minecraft/util/RandomSource;)V"))
    private BlockPos arclight$captureRandomTick(BlockPos pos) {
        ArclightCaptures.captureTickingBlock((ServerLevel) (Object) this, pos);
        return pos;
    }

    @ModifyVariable(method = "tickChunk", ordinal = 0, at = @At(value = "INVOKE", shift = At.Shift.AFTER, target = "Lnet/minecraft/world/level/block/state/BlockState;randomTick(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Lnet/minecraft/util/RandomSource;)V"))
    private BlockPos arclight$resetRandomTick(BlockPos pos) {
        ArclightCaptures.resetTickingBlock();
        return pos;
    }

    @ModifyVariable(method = "tickNonPassenger", argsOnly = true, ordinal = 0, at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;tick()V"))
    private Entity arclight$captureTickingEntity(Entity entity) {
        ArclightCaptures.captureTickingEntity(entity);
        return entity;
    }

    @ModifyVariable(method = "tickNonPassenger", argsOnly = true, ordinal = 0, at = @At(value = "INVOKE", shift = At.Shift.AFTER, target = "Lnet/minecraft/world/entity/Entity;tick()V"))
    private Entity arclight$resetTickingEntity(Entity entity) {
        ArclightCaptures.resetTickingEntity();
        return entity;
    }

    @ModifyVariable(method = "tickPassenger", argsOnly = true, ordinal = 1, at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;rideTick()V"))
    private Entity arclight$captureTickingPassenger(Entity entity) {
        ArclightCaptures.captureTickingEntity(entity);
        return entity;
    }

    @ModifyVariable(method = "tickPassenger", argsOnly = true, ordinal = 1, at = @At(value = "INVOKE", shift = At.Shift.AFTER, target = "Lnet/minecraft/world/entity/Entity;rideTick()V"))
    private Entity arclight$resetTickingPassenger(Entity entity) {
        ArclightCaptures.resetTickingEntity();
        return entity;
    }

    @Shadow
    private java.util.Optional<BlockPos> findLightningRod(BlockPos pos) {
        throw new AssertionError();
    }

    @Shadow
    protected abstract BlockPos findLightningTargetAround(BlockPos pos);

    private boolean arclight$voidDamageEnabled = true;
    private float arclight$voidDamageAmount = 4.0F;
    private double arclight$voidDamageMinBuildHeightOffset = -64.0D;

    @Override
    public java.util.Optional<BlockPos> bridge$findLightningRod(BlockPos pos) {
        return this.findLightningRod(pos);
    }

    @Override
    public BlockPos bridge$findLightningTargetAround(BlockPos pos) {
        return this.findLightningTargetAround(pos);
    }

    @Override
    public boolean bridge$isVoidDamageEnabled() {
        return this.arclight$voidDamageEnabled;
    }

    @Override
    public void bridge$setVoidDamageEnabled(boolean enabled) {
        this.arclight$voidDamageEnabled = enabled;
    }

    @Override
    public float bridge$getVoidDamageAmount() {
        return this.arclight$voidDamageAmount;
    }

    @Override
    public void bridge$setVoidDamageAmount(float amount) {
        this.arclight$voidDamageAmount = amount;
    }

    @Override
    public double bridge$getVoidDamageMinBuildHeightOffset() {
        return this.arclight$voidDamageMinBuildHeightOffset;
    }

    @Override
    public void bridge$setVoidDamageMinBuildHeightOffset(double offset) {
        this.arclight$voidDamageMinBuildHeightOffset = offset;
    }
}