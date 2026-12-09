package io.izzel.arclight.common.mixin.core.world.level.gameevent;

import io.izzel.arclight.common.bridge.inject.InjectLevelBridge;
import io.izzel.arclight.mixin.Decorate;
import io.izzel.arclight.mixin.DecorationOps;
import io.izzel.arclight.mixin.Local;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.gameevent.GameEventDispatcher;
import net.minecraft.world.phys.Vec3;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.craftbukkit.v.CraftGameEvent;
import org.bukkit.event.world.GenericGameEvent;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(GameEventDispatcher.class)
public class GameEventDispatcherMixin {

    @Shadow @Final private ServerLevel level;

    @Decorate(method = "post", inject = true, at = @At(value = "INVOKE", target = "Lnet/minecraft/core/BlockPos;containing(Lnet/minecraft/core/Position;)Lnet/minecraft/core/BlockPos;"))
    private void arclight$gameEvent(Holder<GameEvent> holder, Vec3 vec3, GameEvent.Context context, @Local(ordinal = 0) int i) throws Throwable {
        // Skip GenericGameEvent allocation and host dispatch when no plugin listener is registered.
        if (GenericGameEvent.getHandlerList().getRegisteredListeners().length == 0) {
            DecorationOps.blackhole().invoke(i);
            return;
        }
        var entity = context.sourceEntity();
        var craftWorld = ((InjectLevelBridge) this.level).bridge$getWorldOrNull();
        if (craftWorld == null) {
            DecorationOps.blackhole().invoke(i);
            return;
        }
        int finalRadius = i;
        int decision = io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerHostEventDispatch
            .callOnHost(() -> {
                GenericGameEvent event = new GenericGameEvent(
                    CraftGameEvent.minecraftToBukkit(holder.value()),
                    new Location(craftWorld, vec3.x(), vec3.y(), vec3.z()),
                    (entity == null) ? null : entity.bridge$getBukkitEntity(), finalRadius,
                    !Bukkit.isPrimaryThread());
                Bukkit.getPluginManager().callEvent(event);
                return event.isCancelled() ? -1 : event.getRadius();
            });
        if (decision < 0) {
            DecorationOps.cancel().invoke();
            return;
        }
        i = decision;
        DecorationOps.blackhole().invoke(i);
    }
}