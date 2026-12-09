package io.izzel.arclight.common.mixin.optimization.general.activationrange;

import io.izzel.arclight.common.bridge.core.world.level.WorldBridge;
import io.izzel.arclight.common.bridge.optimization.EntityBridge_ActivationRange;
import io.izzel.arclight.common.mod.ArclightConstants;
import io.izzel.arclight.common.prts.kernel.SharedRuntime;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.entity.LevelEntityGetter;
import net.minecraft.world.phys.AABB;
import org.spigotmc.ActivationRange;
import org.spigotmc.SpigotWorldConfig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

@Mixin(value = ActivationRange.class, remap = false)
public class ActivationRangeMixin {

    /**
     * @author IzzelAliz
     * @reason entityLists
     */
    @Overwrite
    private static void activateEntity(Entity entity) {
        ((EntityBridge_ActivationRange) entity).bridge$updateActivation();
    }

    // Parallel zero-allocation per-player activation scan using thread-local AABBs instead of shared static boxes.
    @Inject(method = "activateEntities", at = @At("HEAD"), cancellable = true)
    private static void prts$parallelActivateEntities(Level world, CallbackInfo ci) {
        if (!KernelSettings.entityParallel() || !(world instanceof ServerLevel serverLevel)) {
            return;
        }
        List<? extends Player> players = world.players();
        int playerCount = players.size();
        if (playerCount < 16) {
            return;
        }
        WorkerPool pool = SharedRuntime.shared().pool();
        if (pool == null || !pool.accepting() || pool.count() < 2) {
            return;
        }
        SpigotWorldConfig config = ((WorldBridge) world).bridge$spigotConfig();
        if (config == null) {
            return;
        }
        int miscRange = config.miscActivationRange;
        int raiderRange = config.raiderActivationRange;
        int animalRange = config.animalActivationRange;
        int monsterRange = config.monsterActivationRange;
        int maxRange = Math.max(monsterRange, Math.max(animalRange, Math.max(raiderRange, miscRange)));
        maxRange = Math.min((config.simulationDistance << 4) - 8, maxRange);
        boolean ignoreSpectators = config.ignoreSpectatorActivation;
        int currentTick = ArclightConstants.currentTick;
        LevelEntityGetter<Entity> entityGetter = serverLevel.getEntities();
        final int finalMaxRange = maxRange;

        pool.parallelFor(playerCount, 8, (from, to) -> {
            for (int i = from; i < to; i++) {
                Player player = players.get(i);
                ((EntityBridge_ActivationRange) player).bridge$markActivated(currentTick);
                if (ignoreSpectators && player.isSpectator()) {
                    continue;
                }
                AABB base = player.getBoundingBox();
                AABB maxBB = base.inflate(finalMaxRange, 256.0D, finalMaxRange);
                AABB miscBB = base.inflate(miscRange, 256.0D, miscRange);
                AABB raiderBB = base.inflate(raiderRange, 256.0D, raiderRange);
                AABB animalBB = base.inflate(animalRange, 256.0D, animalRange);
                AABB monsterBB = base.inflate(monsterRange, 256.0D, monsterRange);
                entityGetter.get(maxBB, entity -> {
                    if (entity != player && entity.getBoundingBox().intersects(maxBB)) {
                        ((EntityBridge_ActivationRange) entity).bridge$updateActivationWithBoxes(
                            currentTick, miscBB, raiderBB, animalBB, monsterBB);
                    }
                });
            }
        });
        ci.cancel();
    }
}
