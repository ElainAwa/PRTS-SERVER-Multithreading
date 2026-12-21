/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import com.google.common.base.Preconditions;
import io.izzel.arclight.common.bridge.core.server.level.ServerLevelBridge;
import io.izzel.arclight.common.bridge.core.world.level.ExplosionBridge;
import io.izzel.arclight.common.bridge.core.world.level.WorldBridge;
import io.papermc.paper.math.Position;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;
import net.minecraft.world.level.biome.MultiNoiseBiomeSourceParameterLists;
import net.minecraft.world.level.biome.TheEndBiomeSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.bukkit.Chunk;
import org.bukkit.FluidCollisionMode;
import org.bukkit.GameEvent;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Raid;
import org.bukkit.World;
import org.bukkit.block.Biome;
import org.bukkit.craftbukkit.v.CraftFluidCollisionMode;
import org.bukkit.craftbukkit.v.CraftParticle;
import org.bukkit.craftbukkit.v.CraftRaid;
import org.bukkit.craftbukkit.v.CraftWorld;
import org.bukkit.craftbukkit.v.block.CraftBiome;
import org.bukkit.craftbukkit.v.block.CraftBlockType;
import org.bukkit.craftbukkit.v.entity.CraftEntity;
import org.bukkit.craftbukkit.v.entity.CraftPlayer;
import org.bukkit.craftbukkit.v.generator.CustomChunkGenerator;
import org.bukkit.craftbukkit.v.generator.structure.CraftStructure;
import org.bukkit.craftbukkit.v.util.CraftNamespacedKey;
import org.bukkit.craftbukkit.v.util.CraftRayTraceResult;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.generator.BiomeProvider;
import org.bukkit.generator.WorldInfo;
import org.bukkit.generator.structure.Structure;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

public final class PaperWorlds {

    private PaperWorlds() {
    }

    public static boolean createExplosion(
            CraftWorld world,
            Entity source,
            Location location,
            float power,
            boolean setFire,
            boolean breakBlocks
    ) {
        return createExplosion(world, source, location, power, setFire, breakBlocks, false);
    }

    public static boolean createExplosion(
            CraftWorld world,
            Entity source,
            Location location,
            float power,
            boolean setFire,
            boolean breakBlocks,
            boolean excludeSourceFromDamage
    ) {
        Preconditions.checkArgument(location != null, "Location is null");
        Preconditions.checkArgument(world.equals(location.getWorld()), "Location not in world");
        ExplosionBridge.PAPER_EXCLUDE_SOURCE.set(excludeSourceFromDamage);
        try {
            return world.createExplosion(
                location.getX(),
                location.getY(),
                location.getZ(),
                power,
                setFire,
                breakBlocks,
                source
            );
        } finally {
            ExplosionBridge.PAPER_EXCLUDE_SOURCE.remove();
        }
    }

    public static Location findLightningRod(CraftWorld world, Location location) {
        Preconditions.checkArgument(location != null, "location cannot be null");
        ServerLevel handle = world.getHandle();
        return ((ServerLevelBridge) handle).bridge$findLightningRod(BlockPos.containing(
            location.getX(),
            location.getY(),
            location.getZ()
        )).map(pos -> new Location(world, pos.getX(), pos.getY() - 1, pos.getZ())).orElse(null);
    }

    public static Location findLightningTarget(CraftWorld world, Location location) {
        Preconditions.checkArgument(location != null, "location cannot be null");
        BlockPos pos = ((ServerLevelBridge) world.getHandle()).bridge$findLightningTargetAround(
            BlockPos.containing(location.getX(), location.getY(), location.getZ())
        );
        return pos == null ? null : new Location(world, pos.getX(), pos.getY(), pos.getZ());
    }

    public static Collection<Material> infiniburn(CraftWorld world) {
        Set<Material> materials = new HashSet<>();
        for (var holder : BuiltInRegistries.BLOCK.getTagOrEmpty(world.getHandle().dimensionType().infiniburn())) {
            materials.add(CraftBlockType.minecraftToBukkit(holder.value()));
        }
        return materials;
    }

    public static Raid raid(CraftWorld world, int id) {
        var raid = world.getHandle().getRaids().get(id);
        return raid == null ? null : new CraftRaid(raid);
    }

    public static int tileEntityCount(CraftWorld world) {
        int size = 0;
        for (Chunk chunk : world.getLoadedChunks()) {
            size += chunk.getTileEntities().length;
        }
        return size;
    }

    public static int tickableTileEntityCount(CraftWorld world) {
        return ((WorldBridge) world.getHandle()).bridge$tickableTileEntityCount();
    }

    public static boolean voidDamageEnabled(CraftWorld world) {
        return ((ServerLevelBridge) world.getHandle()).bridge$isVoidDamageEnabled();
    }

    public static void setVoidDamageEnabled(CraftWorld world, boolean enabled) {
        ((ServerLevelBridge) world.getHandle()).bridge$setVoidDamageEnabled(enabled);
    }

    public static float voidDamageAmount(CraftWorld world) {
        return ((ServerLevelBridge) world.getHandle()).bridge$getVoidDamageAmount();
    }

    public static void setVoidDamageAmount(CraftWorld world, float amount) {
        ((ServerLevelBridge) world.getHandle()).bridge$setVoidDamageAmount(amount);
    }

    public static double voidDamageOffset(CraftWorld world) {
        return ((ServerLevelBridge) world.getHandle()).bridge$getVoidDamageMinBuildHeightOffset();
    }

    public static void setVoidDamageOffset(CraftWorld world, double offset) {
        ((ServerLevelBridge) world.getHandle()).bridge$setVoidDamageMinBuildHeightOffset(offset);
    }

    public static boolean hasStructureAt(CraftWorld world, Position position, Structure structure) {
        Preconditions.checkArgument(position != null, "position cannot be null");
        Preconditions.checkArgument(structure != null, "structure cannot be null");
        BlockPos pos = BlockPos.containing(position.x(), position.y(), position.z());
        return world.getHandle().structureManager().getStructureWithPieceAt(
            pos,
            CraftStructure.bukkitToMinecraft(structure)
        ).isValid();
    }

    public static RayTraceResult rayTrace(
            CraftWorld world,
            Position start,
            Vector direction,
            double maxDistance,
            FluidCollisionMode fluidCollisionMode,
            boolean ignorePassableBlocks,
            double raySize,
            Predicate<? super Entity> filter,
            Predicate<? super org.bukkit.block.Block> canCollide
    ) {
        RayTraceResult blockHit = rayTraceBlocks(
            world,
            start,
            direction,
            maxDistance,
            fluidCollisionMode,
            ignorePassableBlocks,
            canCollide
        );
        Vector startVec = null;
        double blockHitDistance = maxDistance;
        if (blockHit != null) {
            startVec = start.toVector();
            blockHitDistance = startVec.distance(blockHit.getHitPosition());
        }
        RayTraceResult entityHit = rayTraceEntities(world, start, direction, blockHitDistance, raySize, filter);
        if (blockHit == null) {
            return entityHit;
        }
        if (entityHit == null) {
            return blockHit;
        }
        if (startVec.distanceSquared(entityHit.getHitPosition()) < (blockHitDistance * blockHitDistance)) {
            return entityHit;
        }
        return blockHit;
    }

    public static RayTraceResult rayTraceBlocks(
            CraftWorld world,
            Position start,
            Vector direction,
            double maxDistance,
            FluidCollisionMode fluidCollisionMode,
            boolean ignorePassableBlocks,
            Predicate<? super org.bukkit.block.Block> canCollide
    ) {
        Location location = start.toLocation(world);
        if (canCollide == null) {
            return world.rayTraceBlocks(location, direction, maxDistance, fluidCollisionMode, ignorePassableBlocks);
        }
        Preconditions.checkArgument(direction != null, "Vector direction cannot be null");
        direction.checkFinite();
        Preconditions.checkArgument(direction.lengthSquared() > 0, "Direction's magnitude must be greater than 0");
        Preconditions.checkArgument(fluidCollisionMode != null, "FluidCollisionMode cannot be null");
        if (maxDistance < 0.0D) {
            return null;
        }
        Vector dir = direction.clone().normalize().multiply(maxDistance);
        Vec3 startPos = new Vec3(location.getX(), location.getY(), location.getZ());
        Vec3 endPos = startPos.add(dir.getX(), dir.getY(), dir.getZ());
        Vec3 cursor = startPos;
        for (int i = 0; i < 256; i++) {
            BlockHitResult hit = world.getHandle().clip(new ClipContext(
                cursor,
                endPos,
                ignorePassableBlocks ? ClipContext.Block.COLLIDER : ClipContext.Block.OUTLINE,
                CraftFluidCollisionMode.toNMS(fluidCollisionMode),
                net.minecraft.world.phys.shapes.CollisionContext.empty()
            ));
            if (hit.getType() == HitResult.Type.MISS) {
                return null;
            }
            org.bukkit.block.Block block = world.getBlockAt(hit.getBlockPos().getX(), hit.getBlockPos().getY(),
                hit.getBlockPos().getZ());
            if (canCollide.test(block)) {
                return CraftRayTraceResult.fromNMS(world, hit);
            }
            Vector step = dir.clone().normalize().multiply(0.01D);
            Vec3 next = hit.getLocation().add(step.getX(), step.getY(), step.getZ());
            if (next.distanceToSqr(startPos) >= maxDistance * maxDistance) {
                return null;
            }
            cursor = next;
        }
        return null;
    }

    public static RayTraceResult rayTraceEntities(
            CraftWorld world,
            Position start,
            Vector direction,
            double maxDistance,
            double raySize,
            Predicate<? super Entity> filter
    ) {
        return world.rayTraceEntities(start.toLocation(world), direction, maxDistance, raySize, filter);
    }

    public static void sendGameEvent(CraftWorld world, Entity source, GameEvent gameEvent, Vector position) {
        Preconditions.checkArgument(gameEvent != null, "gameEvent cannot be null");
        Preconditions.checkArgument(position != null, "position cannot be null");
        var holder = BuiltInRegistries.GAME_EVENT.getHolder(CraftNamespacedKey.toMinecraft(gameEvent.getKey()))
            .orElseThrow();
        world.getHandle().gameEvent(
            source == null ? null : ((CraftEntity) source).getHandle(),
            holder,
            BlockPos.containing(position.getX(), position.getY(), position.getZ())
        );
    }

    @SuppressWarnings("unchecked")
    public static void spawnParticle(
            CraftWorld world,
            Particle particle,
            List receivers,
            Player sender,
            double x,
            double y,
            double z,
            int count,
            double offsetX,
            double offsetY,
            double offsetZ,
            double extra,
            Object data,
            boolean force
    ) {
        Object converted = CraftParticle.convertLegacy(data);
        if (converted != null) {
            Preconditions.checkArgument(
                particle.getDataType().isInstance(converted),
                "data should be %s",
                particle.getDataType()
            );
        }
        var options = CraftParticle.createParticleParam(particle, converted);
        List<Player> players = receivers == null ? world.getPlayers() : receivers;
        ServerPlayer senderHandle = sender == null ? null : ((CraftPlayer) sender).getHandle();
        for (Player player : players) {
            ServerPlayer handle = ((CraftPlayer) player).getHandle();
            if (senderHandle != null && handle != senderHandle && player.getWorld() != world) {
                continue;
            }
            world.getHandle().sendParticles(handle, options, force, x, y, z, count, offsetX, offsetY, offsetZ, extra);
        }
    }

    public static void setViewDistance(CraftWorld world, int viewDistance) {
        world.getHandle().getChunkSource().setViewDistance(viewDistance);
    }

    public static void setSimulationDistance(CraftWorld world, int simulationDistance) {
        world.getHandle().getChunkSource().setSimulationDistance(simulationDistance);
    }

    public static void setSendViewDistance(CraftWorld world, int viewDistance) {
        setViewDistance(world, viewDistance);
    }

    public static BiomeProvider vanillaBiomeProvider(CraftWorld world) {
        ServerLevel handle = world.getHandle();
        ChunkGenerator generator = handle.getChunkSource().getGenerator();
        if (generator instanceof CustomChunkGenerator custom) {
            generator = custom.getDelegate();
        }
        BiomeSource biomeSource = generator.getBiomeSource();
        var sampler = handle.getChunkSource().randomState().sampler();
        List<Biome> possible = new ArrayList<>();
        for (var holder : biomeSource.possibleBiomes()) {
            possible.add(CraftBiome.minecraftHolderToBukkit(holder));
        }
        List<Biome> possibleBiomes = List.copyOf(possible);
        return new BiomeProvider() {
            @Override
            public Biome getBiome(WorldInfo worldInfo, int x, int y, int z) {
                return CraftBiome.minecraftHolderToBukkit(biomeSource.getNoiseBiome(x >> 2, y >> 2, z >> 2, sampler));
            }

            @Override
            public List<Biome> getBiomes(WorldInfo worldInfo) {
                return possibleBiomes;
            }
        };
    }

    public static BiomeProvider vanillaBiomeProvider(WorldInfo worldInfo) {
        MinecraftServer server = ((org.bukkit.craftbukkit.v.CraftServer) org.bukkit.Bukkit.getServer()).getServer();
        net.minecraft.core.RegistryAccess registries = server.registryAccess();
        World.Environment environment = worldInfo.getEnvironment();
        BiomeSource biomeSource;
        RandomState randomState;
        if (environment == World.Environment.NETHER) {
            biomeSource = MultiNoiseBiomeSource.createFromPreset(
                registries.lookupOrThrow(Registries.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST)
                    .getOrThrow(MultiNoiseBiomeSourceParameterLists.NETHER)
            );
            randomState = randomState(registries, NoiseGeneratorSettings.NETHER, worldInfo.getSeed());
        } else if (environment == World.Environment.THE_END) {
            biomeSource = TheEndBiomeSource.create(registries.lookupOrThrow(Registries.BIOME));
            randomState = randomState(registries, NoiseGeneratorSettings.END, worldInfo.getSeed());
        } else {
            biomeSource = MultiNoiseBiomeSource.createFromPreset(
                registries.lookupOrThrow(Registries.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST)
                    .getOrThrow(MultiNoiseBiomeSourceParameterLists.OVERWORLD)
            );
            randomState = randomState(registries, NoiseGeneratorSettings.OVERWORLD, worldInfo.getSeed());
        }
        var sampler = randomState.sampler();
        List<Biome> possible = new ArrayList<>();
        for (var holder : biomeSource.possibleBiomes()) {
            possible.add(CraftBiome.minecraftHolderToBukkit(holder));
        }
        List<Biome> possibleBiomes = List.copyOf(possible);
        BiomeSource source = biomeSource;
        return new BiomeProvider() {
            @Override
            public Biome getBiome(WorldInfo info, int x, int y, int z) {
                return CraftBiome.minecraftHolderToBukkit(source.getNoiseBiome(x >> 2, y >> 2, z >> 2, sampler));
            }

            @Override
            public List<Biome> getBiomes(WorldInfo info) {
                return possibleBiomes;
            }
        };
    }

    private static RandomState randomState(
            net.minecraft.core.RegistryAccess registries,
            net.minecraft.resources.ResourceKey<NoiseGeneratorSettings> settings,
            long seed
    ) {
        return RandomState.create(
            registries.registryOrThrow(Registries.NOISE_SETTINGS).getOrThrow(settings),
            registries.lookupOrThrow(Registries.NOISE),
            seed
        );
    }
}
