package io.izzel.arclight.fabric.mixin.core.world.entity.player;

import io.izzel.arclight.common.bridge.core.server.level.ServerPlayerBridge;
import io.izzel.arclight.common.bridge.core.world.entity.player.PlayerBridge;
import io.izzel.arclight.fabric.mixin.core.world.entity.LivingEntityMixin_Fabric;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Abilities;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(Player.class)
public abstract class PlayerMixin_Fabric extends LivingEntityMixin_Fabric implements PlayerBridge {

    // @formatter:off
    @Shadow public abstract Abilities getAbilities();
    // @formatter:on

    @Redirect(
        method = "causeFallDamage",
        at = @At(value = "FIELD", target = "Lnet/minecraft/world/entity/player/Abilities;mayfly:Z")
    )
    private boolean paper$mayflyFallDamage(Abilities abilities) {
        if (!abilities.mayfly) {
            return false;
        }
        if ((Object) this instanceof ServerPlayer player) {
            return !((ServerPlayerBridge) player).bridge$getFlyingFallDamage().toBooleanOrElse(false);
        }
        return true;
    }
}
