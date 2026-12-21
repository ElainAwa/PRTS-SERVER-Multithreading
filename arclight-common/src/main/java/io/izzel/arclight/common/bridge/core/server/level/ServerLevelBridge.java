package io.izzel.arclight.common.bridge.core.server.level;

import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.weather.LightningStrikeEvent;
import io.izzel.arclight.common.bridge.core.world.level.WorldBridge;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.storage.LevelStorageSource;

public interface ServerLevelBridge extends WorldBridge {

    <T extends ParticleOptions> int bridge$sendParticles(T type, double posX, double posY, double posZ, int particleCount, double xOffset, double yOffset, double zOffset, double speed, boolean force);

    void bridge$pushStrikeLightningCause(LightningStrikeEvent.Cause cause);

    void bridge$strikeLightning(LightningBolt entity, LightningStrikeEvent.Cause cause);

    BlockEntity bridge$getTileEntity(BlockPos blockPos);

    boolean bridge$addEntitySerialized(Entity entity, CreatureSpawnEvent.SpawnReason reason);

    boolean bridge$addAllEntities(Entity entity, org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason reason);

    boolean bridge$addAllEntitiesSafely(Entity entity, org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason reason);

    LevelStorageSource.LevelStorageAccess bridge$getConvertable();

    default java.util.Optional<BlockPos> bridge$findLightningRod(BlockPos pos) {
        return java.util.Optional.empty();
    }

    default BlockPos bridge$findLightningTargetAround(BlockPos pos) {
        return pos;
    }

    default boolean bridge$isVoidDamageEnabled() {
        return true;
    }

    default void bridge$setVoidDamageEnabled(boolean enabled) {
    }

    default float bridge$getVoidDamageAmount() {
        return 4.0F;
    }

    default void bridge$setVoidDamageAmount(float amount) {
    }

    default double bridge$getVoidDamageMinBuildHeightOffset() {
        return -64.0D;
    }

    default void bridge$setVoidDamageMinBuildHeightOffset(double offset) {
    }
}
