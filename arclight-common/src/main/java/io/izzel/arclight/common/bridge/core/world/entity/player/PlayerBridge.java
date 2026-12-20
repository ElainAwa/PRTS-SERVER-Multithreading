package io.izzel.arclight.common.bridge.core.world.entity.player;

import com.mojang.datafixers.util.Either;
import io.izzel.arclight.common.bridge.core.world.entity.LivingEntityBridge;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Unit;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.Entity;
import org.bukkit.craftbukkit.v.entity.CraftHumanEntity;
import org.bukkit.event.entity.EntityExhaustionEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;

public interface PlayerBridge extends LivingEntityBridge {

    boolean bridge$isFauxSleeping();

    @Override
    CraftHumanEntity bridge$getBukkitEntity();

    Either<Player.BedSleepingProblem, Unit> bridge$trySleep(BlockPos at, boolean force);

    void bridge$pushExhaustReason(EntityExhaustionEvent.ExhaustionReason reason);

    double bridge$platform$getBlockReach();

    default boolean bridge$platform$mayfly() {
        return ((Player) this).getAbilities().mayfly;
    }

    void bridge$setHurtDir(float hurtDir);

    Entity bridge$releaseShoulderEntity(boolean left);

    void bridge$pushInventoryCloseReason(InventoryCloseEvent.Reason reason);

    InventoryCloseEvent.Reason bridge$takeInventoryCloseReason();

    default void bridge$setGameProfile(com.mojang.authlib.GameProfile profile) {
        throw new AssertionError();
    }
}
