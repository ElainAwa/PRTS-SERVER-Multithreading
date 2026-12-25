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

    // Thread-safe per-player activation scan using stack-local AABBs instead of Spigot's shared
    // static bounding boxes (which race when MultiWorldTickRuntime activates multiple dimensions).
    @Inject(method = "activateEntities", at = @At("HEAD"), cancellable = true)
    private static void prts$parallelActivateEntities(Level world, CallbackInfo ci) {
        if (!KernelSettings.entityParallel() || !(world instanceof ServerLevel serverLevel)) {
            return;
        }
        List<? extends Player> players = world.players();
        int playerCount = players.size();
        if (playerCount == 0) {
            ci.cancel();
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

        WorkerPool pool = playerCount >= 2 ? SharedRuntime.shared().pool() : null;
        if (pool != null && pool.accepting() && pool.count() >= 2) {
            int grain = playerCount >= 16 ? 4 : 1;
            pool.parallelFor(playerCount, grain, (from, to) -> {
                for (int i = from; i < to; i++) {
                    prts$activateAroundPlayer(players.get(i), entityGetter, currentTick, ignoreSpectators,
                        finalMaxRange, miscRange, raiderRange, animalRange, monsterRange);
                }
            });
        } else {
            for (int i = 0; i < playerCount; i++) {
                prts$activateAroundPlayer(players.get(i), entityGetter, currentTick, ignoreSpectators,
                    finalMaxRange, miscRange, raiderRange, animalRange, monsterRange);
            }
        }
        ci.cancel();
    }

    @org.spongepowered.asm.mixin.Unique
    private static void prts$activateAroundPlayer(Player player, LevelEntityGetter<Entity> entityGetter,
                                                  int currentTick, boolean ignoreSpectators,
                                                  int maxRange, int miscRange, int raiderRange,
                                                  int animalRange, int monsterRange) {
        ((EntityBridge_ActivationRange) player).bridge$markActivated(currentTick);
        if (ignoreSpectators && player.isSpectator()) {
            return;
        }
        AABB base = player.getBoundingBox();
        AABB maxBB = base.inflate(maxRange, 256.0D, maxRange);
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
}
