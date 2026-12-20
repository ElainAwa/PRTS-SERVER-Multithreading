package io.izzel.arclight.common.mixin.core.world.level;

import io.izzel.arclight.common.bridge.core.world.entity.MobBridge;
import io.izzel.arclight.common.bridge.core.world.level.WorldBridge;
import io.izzel.arclight.common.bridge.core.world.level.BaseSpawnerBridge;
import io.izzel.arclight.mixin.Decorate;
import io.izzel.arclight.mixin.DecorationOps;
import io.izzel.arclight.mixin.Local;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.random.SimpleWeightedRandomList;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.BaseSpawner;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.SpawnData;
import org.bukkit.craftbukkit.v.event.CraftEventFactory;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(BaseSpawner.class)
public abstract class BaseSpawnerMixin implements BaseSpawnerBridge {

    // @formatter:off
    @Shadow public SimpleWeightedRandomList<SpawnData> spawnPotentials;
    @Shadow private int requiredPlayerRange;
    @Shadow private SpawnData nextSpawnData;
    // @formatter:on

    @Shadow
    private boolean isNearPlayer(Level level, BlockPos pos) {
        throw new AssertionError();
    }

    @Shadow
    private void delay(Level level, BlockPos pos) {
        throw new AssertionError();
    }

    @Shadow
    protected abstract void setNextSpawnData(Level level, BlockPos pos, SpawnData spawnData);

    // Expose requiredPlayerRange so BlockEntityParallelRuntime can skip idle vanilla spawners
    // off the main thread without invoking BoundTickingBlockEntity.tick().
    @Override
    public int bridge$requiredPlayerRange() {
        return this.requiredPlayerRange;
    }

    @Override
    public boolean bridge$isNearPlayer(Level level, BlockPos pos) {
        return this.isNearPlayer(level, pos);
    }

    @Override
    public void bridge$delay(Level level, BlockPos pos) {
        this.delay(level, pos);
    }

    @Override
    public void bridge$setNextSpawnData(Level level, BlockPos pos, SpawnData spawnData) {
        this.setNextSpawnData(level, pos, spawnData);
    }

    @Override
    public SpawnData bridge$getNextSpawnData() {
        return this.nextSpawnData;
    }

    @Inject(method = "setEntityId", at = @At("RETURN"))
    public void arclight$clearMobs(CallbackInfo ci) {
        this.spawnPotentials = SimpleWeightedRandomList.empty();
    }

    @Decorate(method = "serverTick", inject = true, at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/SpawnData;getEquipment()Ljava/util/Optional;"))
    private void arclight$nerf(@Local(ordinal = -1) Mob mob) {
        if (((WorldBridge) mob.level()).bridge$spigotConfig().nerfSpawnerMobs) {
            ((MobBridge) mob).bridge$setAware(false);
        }
    }

    @Decorate(method = "serverTick", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;tryAddFreshEntityWithPassengers(Lnet/minecraft/world/entity/Entity;)Z"))
    private boolean arclight$spawnerSpawn(ServerLevel instance, Entity entity, ServerLevel level, BlockPos pos) throws Throwable {
        if (CraftEventFactory.callSpawnerSpawnEvent(entity, pos).isCancelled()) {
            throw DecorationOps.jumpToLoopStart();
        }
        ((WorldBridge) instance).bridge$pushAddEntityReason(CreatureSpawnEvent.SpawnReason.SPAWNER);
        return (boolean) DecorationOps.callsite().invoke(instance, entity);
    }
}
