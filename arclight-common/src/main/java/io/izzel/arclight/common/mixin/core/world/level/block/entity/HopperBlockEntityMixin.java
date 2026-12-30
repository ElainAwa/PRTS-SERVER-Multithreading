package io.izzel.arclight.common.mixin.core.world.level.block.entity;

import io.izzel.arclight.common.bridge.core.world.IInventoryBridge;
import io.izzel.arclight.common.bridge.core.world.level.WorldBridge;
import io.izzel.arclight.common.bridge.core.world.level.block.entity.HopperBlockEntityBridge;
import io.izzel.arclight.common.mod.server.ArclightServer;
import io.izzel.arclight.common.mod.util.ArclightCaptures;
import io.izzel.arclight.common.mod.util.DistValidate;
import io.izzel.arclight.common.prts.kernel.domain.be.HopperConservationShadow;
import io.izzel.arclight.mixin.Decorate;
import io.izzel.arclight.mixin.DecorationOps;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.NonNullList;
import net.minecraft.world.CompoundContainer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.Hopper;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.bukkit.Bukkit;
import org.bukkit.craftbukkit.v.block.CraftBlock;
import org.bukkit.craftbukkit.v.entity.CraftHumanEntity;
import org.bukkit.craftbukkit.v.inventory.CraftInventory;
import org.bukkit.craftbukkit.v.inventory.CraftInventoryDoubleChest;
import org.bukkit.craftbukkit.v.inventory.CraftItemStack;
import org.bukkit.entity.HumanEntity;
import org.bukkit.entity.Item;
import org.bukkit.event.entity.EntityRemoveEvent;
import org.bukkit.event.inventory.HopperInventorySearchEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.inventory.InventoryPickupItemEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

@Mixin(HopperBlockEntity.class)
public abstract class HopperBlockEntityMixin extends BaseContainerBlockEntityMixin implements HopperBlockEntityBridge {

    // @formatter:off
    @Shadow private NonNullList<ItemStack> items;
    @Shadow private int cooldownTime;
    @Shadow private void setCooldown(int cooldown) { throw new AssertionError(); }
    @Shadow public abstract void setItem(int index, ItemStack stack);
    @Shadow private static boolean tryMoveItems(Level p_155579_, BlockPos p_155580_, BlockState p_155581_, HopperBlockEntity p_155582_, BooleanSupplier p_155583_) { return false; }
    // @formatter:on

    public List<HumanEntity> transaction = new ArrayList<>();
    private int maxStack = MAX_STACK;

    @WrapOperation(method = "pushItemsTick", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/entity/HopperBlockEntity;tryMoveItems(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/block/entity/HopperBlockEntity;Ljava/util/function/BooleanSupplier;)Z"))
    private static boolean arclight$hopperCheck(Level level, BlockPos pos, BlockState state, HopperBlockEntity hopper, BooleanSupplier flag, Operation<Boolean> original) {
        var result = original.call(level, pos, state, hopper, flag);
        if (!result && DistValidate.isValid(level) && ((WorldBridge) level).bridge$spigotConfig().hopperCheck > 1) {
            hopper.setCooldown(((WorldBridge) level).bridge$spigotConfig().hopperCheck);
        }
        return result;
    }

    // PRTS shadow conservation: the before/after counts only feed a local zero-sum check; the
    // transfer, its event, its order and any retry stay exactly the host's own.
    // Somehow this works for Forge again.
    // Removing requires = 0
    // For Forge&NeoForge, see also VanillaInventoryCodeHooksMixin and respective HopperBlockEntityMixin
    @Decorate(method = "ejectItems", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/entity/HopperBlockEntity;addItem(Lnet/minecraft/world/Container;Lnet/minecraft/world/Container;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/core/Direction;)Lnet/minecraft/world/item/ItemStack;"))
    private static ItemStack arclight$moveItem(Container source, Container destination, ItemStack stack, Direction direction) throws Throwable {
        var entity = (HopperBlockEntity) ArclightCaptures.getTickingBlockEntity();
        if (entity != null && io.izzel.arclight.common.mod.util.BukkitEventFastGate.hasInventoryMoveItemListeners()) {
            CraftItemStack original = CraftItemStack.asCraftMirror(stack);

            Inventory destinationInventory;
            // Have to special case large chests as they work oddly
            if (destination instanceof CompoundContainer) {
                destinationInventory = new CraftInventoryDoubleChest(((CompoundContainer) destination));
            } else {
                // Arclight: Owner nullity check already done inside getOwnerInventory
                destinationInventory = ((IInventoryBridge) destination).getOwnerInventory();
            }

            InventoryMoveItemEvent event = new InventoryMoveItemEvent(((IInventoryBridge) source).getOwnerInventory(), original.clone(), destinationInventory, true);
            Bukkit.getPluginManager().callEvent(event);
            if (event.isCancelled()) {
                entity.setCooldown(((WorldBridge) entity.getLevel()).bridge$spigotConfig().hopperTransfer); // Delay hopper checks
                // Arclight: we can return stack directly so we use vanilla revert logic and eventually return false if none is transferred
                // Arclight: but CraftBukkit makes it delayed directly, don't know why, so have to catch the index to revert change?
                return stack;
            }
            stack = CraftItemStack.asNMSCopy(event.getItem());
        }
        HopperConservationShadow.Snapshot shadow = (io.izzel.arclight.common.prts.kernel.domain.be.BlockEntityParallelRuntime.active()
            || io.izzel.arclight.common.prts.kernel.domain.modcompat.ModWaveScope.active())
            ? null : HopperConservationShadow.begin(source, destination);
        try {
            return (ItemStack) DecorationOps.callsite().invoke(source, destination, stack, direction);
        } finally {
            try {
                HopperConservationShadow.end(shadow, source, destination);
            } catch (Throwable ignored) {
                // observation only: the host's transfer result is already decided
            }
        }
    }

    @Decorate(method = "tryTakeInItemFromSlot", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/entity/HopperBlockEntity;addItem(Lnet/minecraft/world/Container;Lnet/minecraft/world/Container;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/core/Direction;)Lnet/minecraft/world/item/ItemStack;"))
    private static ItemStack arclight$pullItem(Container source, Container destination, ItemStack stack, Direction direction) throws Throwable {
        var entity = (HopperBlockEntity) ArclightCaptures.getTickingBlockEntity();
        if (entity != null && io.izzel.arclight.common.mod.util.BukkitEventFastGate.hasInventoryMoveItemListeners()) {
            CraftItemStack original = CraftItemStack.asCraftMirror(stack);

            Inventory sourceInventory;
            // Have to special case large chests as they work oddly
            if (source instanceof CompoundContainer) {
                sourceInventory = new CraftInventoryDoubleChest(((CompoundContainer) source));
            } else {
                // Arclight: Owner nullity check already done inside getOwnerInventory
                sourceInventory = ((IInventoryBridge) source).getOwnerInventory();
            }

            InventoryMoveItemEvent event = new InventoryMoveItemEvent(sourceInventory, original.clone(), ((IInventoryBridge) destination).getOwnerInventory(), false);
            Bukkit.getPluginManager().callEvent(event);
            if (event.isCancelled()) {
                // inv.setItem(index, origin);
                entity.setCooldown(((WorldBridge) entity.getLevel()).bridge$spigotConfig().hopperTransfer); // Delay hopper checks
                // Arclight: we can return stack directly so we use vanilla revert logic and eventually return false if none is transferred
                // Arclight: but CraftBukkit makes it delayed directly, don't know why, so have to catch the index to revert change?
                return stack;
            }
            stack = CraftItemStack.asNMSCopy(event.getItem());
        }
        HopperConservationShadow.Snapshot shadow = (io.izzel.arclight.common.prts.kernel.domain.be.BlockEntityParallelRuntime.active()
            || io.izzel.arclight.common.prts.kernel.domain.modcompat.ModWaveScope.active())
            ? null : HopperConservationShadow.begin(source, destination);
        try {
            return (ItemStack) DecorationOps.callsite().invoke(source, destination, stack, direction);
        } finally {
            try {
                HopperConservationShadow.end(shadow, source, destination);
            } catch (Throwable ignored) {
                // observation only: the host's transfer result is already decided
            }
        }
    }

    @Inject(method = "getItemsAtAndAbove", at = @At("HEAD"), cancellable = true)
    private static void prts$skipEmptyHopperItemScan(Level level, Hopper hopper,
                                                     CallbackInfoReturnable<List<ItemEntity>> cir) {
        if (level instanceof net.minecraft.server.level.ServerLevel serverLevel
            && (Object) ((io.izzel.arclight.common.bridge.core.world.level.entity.PersistentEntitySectionManagerBridge)
                serverLevel.entityManager).getSectionStorage()
                instanceof io.izzel.arclight.common.prts.kernel.domain.entity.owner.EntityCollisionIndex.StorageBridge sb) {
            double hx = hopper.getLevelX();
            double hy = hopper.getLevelY();
            double hz = hopper.getLevelZ();
            if (!sb.prts$hasItemEntitiesInBox(hx - 0.5D, hy - 0.5D, hz - 0.5D, hx + 0.5D, hy + 1.5D, hz + 0.5D)) {
                cir.setReturnValue(List.of());
            }
        }
    }

    @Inject(method = "addItem(Lnet/minecraft/world/Container;Lnet/minecraft/world/entity/item/ItemEntity;)Z", cancellable = true, at = @At("HEAD"))
    private static void arclight$pickupItem(Container inventory, ItemEntity itemEntity, CallbackInfoReturnable<Boolean> cir) {
        if (!io.izzel.arclight.common.mod.util.BukkitEventFastGate.hasInventoryPickupItemListeners()) {
            return;
        }
        InventoryPickupItemEvent event = new InventoryPickupItemEvent(((IInventoryBridge) inventory).getOwnerInventory(), (Item) itemEntity.bridge$getBukkitEntity());
        Bukkit.getPluginManager().callEvent(event);
        if (event.isCancelled()) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "addItem(Lnet/minecraft/world/Container;Lnet/minecraft/world/entity/item/ItemEntity;)Z", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/item/ItemEntity;discard()V"))
    private static void arclight$pickupCause(Container container, ItemEntity itemEntity, CallbackInfoReturnable<Boolean> cir) {
        itemEntity.bridge().bridge$pushEntityRemoveCause(EntityRemoveEvent.Cause.PICKUP);
    }

    private static Container runHopperInventorySearchEvent(Container inventory, CraftBlock hopper, CraftBlock searchLocation, HopperInventorySearchEvent.ContainerType containerType) {
        var event = new HopperInventorySearchEvent((inventory != null) ? new CraftInventory(inventory) : null, containerType, hopper, searchLocation);
        Bukkit.getServer().getPluginManager().callEvent(event);
        CraftInventory craftInventory = (CraftInventory) event.getInventory();
        return (craftInventory != null) ? craftInventory.getInventory() : null;
    }

    @Inject(method = "getAttachedContainer", cancellable = true, at = @At("RETURN"))
    private static void arclight$searchTo(Level level, BlockPos pos, HopperBlockEntity hopperBlockEntity, CallbackInfoReturnable<Container> cir) {
        if (!io.izzel.arclight.common.mod.util.BukkitEventFastGate.hasHopperInventorySearchListeners()) {
            return;
        }
        var container = cir.getReturnValue();
        var hopper = CraftBlock.at(level, pos);
        var searchBlock = CraftBlock.at(level, pos.relative(hopperBlockEntity.facing));
        cir.setReturnValue(runHopperInventorySearchEvent(container, hopper, searchBlock, HopperInventorySearchEvent.ContainerType.DESTINATION));
    }

    @Inject(method = "getSourceContainer", cancellable = true, at = @At("RETURN"))
    private static void arclight$searchFrom(Level level, Hopper hopper, BlockPos blockposition, BlockState iblockdata, CallbackInfoReturnable<Container> cir) {
        if (!io.izzel.arclight.common.mod.util.BukkitEventFastGate.hasHopperInventorySearchListeners()) {
            return;
        }
        var container = cir.getReturnValue();
        var blockPos = BlockPos.containing(hopper.getLevelX(), hopper.getLevelY(), hopper.getLevelZ());
        var hopperBlock = CraftBlock.at(level, blockPos);
        var containerBlock = CraftBlock.at(level, blockPos.above());
        cir.setReturnValue(runHopperInventorySearchEvent(container, hopperBlock, containerBlock, HopperInventorySearchEvent.ContainerType.SOURCE));
    }

    @Override
    public List<ItemStack> getContents() {
        return this.items;
    }

    @Override
    public void onOpen(CraftHumanEntity who) {
        transaction.add(who);
    }

    @Override
    public void onClose(CraftHumanEntity who) {
        transaction.remove(who);
    }

    @Override
    public List<HumanEntity> getViewers() {
        return transaction;
    }

    @Override
    public void setOwner(InventoryHolder owner) {
    }

    @Override
    public int getMaxStackSize() {
        if (maxStack == 0) maxStack = MAX_STACK;
        return maxStack;
    }

    @Override
    public void setMaxStackSize(int size) {
        this.maxStack = size;
    }

    @Override
    public int bridge$getCooldownTime() {
        return this.cooldownTime;
    }

    @Override
    public void bridge$setCooldown(int cooldown) {
        this.setCooldown(cooldown);
    }
}
