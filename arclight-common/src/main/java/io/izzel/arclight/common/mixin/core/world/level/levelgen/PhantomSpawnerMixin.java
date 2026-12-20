package io.izzel.arclight.common.mixin.core.world.level.levelgen;

import io.izzel.arclight.common.bridge.core.server.level.ServerLevelBridge;
import io.izzel.arclight.common.bridge.core.world.entity.monster.PhantomBridge;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.monster.Phantom;
import net.minecraft.world.level.levelgen.PhantomSpawner;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(PhantomSpawner.class)
public class PhantomSpawnerMixin {

    // NeoForge inserts extra locals into tick, so a vanilla local capture cannot be used.
    @Unique
    private ServerPlayer arclight$spawningPlayer;

    @Inject(
        method = "tick",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerLevel;addFreshEntityWithPassengers(Lnet/minecraft/world/entity/Entity;)V"
        )
    )
    private void arclight$addSpawnReason(
        ServerLevel level, boolean bl, boolean bl2, CallbackInfoReturnable<Integer> cir
    ) {
        ((ServerLevelBridge)level).bridge$pushAddEntityReason(CreatureSpawnEvent.SpawnReason.NATURAL);
    }

    @Redirect(
        method = "tick",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerPlayer;blockPosition()Lnet/minecraft/core/BlockPos;"
        )
    )
    private BlockPos arclight$captureSpawningPlayer(ServerPlayer player) {
        this.arclight$spawningPlayer = player;
        return player.blockPosition();
    }

    @Redirect(
        method = "tick",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/entity/monster/Phantom;moveTo(Lnet/minecraft/core/BlockPos;FF)V"
        )
    )
    private void arclight$captureSpawningEntity(Phantom phantom, BlockPos pos, float yaw, float pitch) {
        if (phantom != null && this.arclight$spawningPlayer != null) {
            ((PhantomBridge) phantom).bridge$setSpawningEntity(this.arclight$spawningPlayer.getUUID());
        }
        phantom.moveTo(pos, yaw, pitch);
    }
}
