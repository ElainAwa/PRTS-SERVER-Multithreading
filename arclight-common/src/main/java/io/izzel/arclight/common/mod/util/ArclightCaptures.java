package io.izzel.arclight.common.mod.util;

import com.google.common.base.Preconditions;
import io.izzel.arclight.common.mod.ArclightConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.WorldLoader;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.bukkit.block.BlockState;
import org.bukkit.craftbukkit.v.event.CraftPortalEvent;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.EntityPotionEffectEvent;

import java.util.*;

/**
 * Capture slots for values that have to travel from one call to the next inside one interaction,
 * which the Bukkit patches expressed as fields of the class they patched.
 *
 * <p>Each slot is written and read on the server thread, inside a single event call or a single
 * block change, and the capture/consume pairs are expected to balance. The slots are owned by that
 * thread; a world tick that runs on a worker cannot use them and needs a context of its own.</p>
 */
public class ArclightCaptures {

    private static final class WorkerSlot {
        boolean isPrimaryEvent;
        final Stack<BlockBreakEventContext> blockBreakEventStack = new Stack<>();
        Entity damageEventEntity;
        BlockPos damageEventBlock;
        final Stack<ArclightDamageContainer> damageContainers = new Stack<>();
        EntityPotionEffectEvent.Cause effectCause;
        BlockPos spreadPos;
        boolean playerInteractCancelled;
        boolean captureBlockPopRes;
        List<ItemEntity> extraDrops;
    }

    private static WorkerSlot workerSlotOrNull() {
        if (Thread.currentThread() instanceof io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool.PrtsWorkerThread wt) {
            return (WorkerSlot) wt.arclightWorkerCaptures;
        }
        return null;
    }

    private static WorkerSlot workerSlotCreate() {
        if (Thread.currentThread() instanceof io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool.PrtsWorkerThread wt) {
            WorkerSlot slot = (WorkerSlot) wt.arclightWorkerCaptures;
            if (slot == null) {
                slot = new WorkerSlot();
                wt.arclightWorkerCaptures = slot;
            }
            return slot;
        }
        return null;
    }

    private static boolean isWorkerThread() {
        return Thread.currentThread() instanceof io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool.PrtsWorkerThread;
    }

    private static Entity entityChangeBlock;

    public static void captureEntityChangeBlock(Entity entity) {
        if (Thread.currentThread() instanceof io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool.PrtsWorkerThread wt) {
            wt.captureEntityChangeBlock = entity;
            return;
        }
        entityChangeBlock = entity;
    }

    public static Entity getEntityChangeBlock() {
        if (Thread.currentThread() instanceof io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool.PrtsWorkerThread wt) {
            Entity e = (Entity) wt.captureEntityChangeBlock;
            wt.captureEntityChangeBlock = null;
            return e;
        }
        try {
            return entityChangeBlock;
        } finally {
            entityChangeBlock = null;
        }
    }

    private static boolean lastEntityChangeBlockResult;

    public static boolean getLastEntityChangeBlockResult() {
        if (Thread.currentThread() instanceof io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool.PrtsWorkerThread wt) {
            return wt.captureLastEntityChangeBlockResult;
        }
        return lastEntityChangeBlockResult;
    }

    public static boolean setLastEntityChangeBlockResult(boolean b) {
        if (Thread.currentThread() instanceof io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool.PrtsWorkerThread wt) {
            return wt.captureLastEntityChangeBlockResult = b;
        }
        return lastEntityChangeBlockResult = b;
    }

    /**
     * Indicates that next BlockBreakEvent is fired directly by ServerPlayerGameMode#destroyBlock
     * and need to be captured as primary event.
     *
     * @see net.minecraft.server.level.ServerPlayerGameMode#destroyBlock(BlockPos)
     */
    // Both block-break slots are private on purpose: only this class may push a context or set the
    // primary flag, so the stack stays balanced by construction and the state documented above
    // keeps exactly one owner.
    private static boolean isPrimaryEvent = false;
    private static final Stack<BlockBreakEventContext> blockBreakEventStack = new Stack<>();

    public static void captureNextBlockBreakEventAsPrimaryEvent() {
        WorkerSlot slot = workerSlotCreate();
        if (slot != null) {
            slot.isPrimaryEvent = true;
            return;
        }
        isPrimaryEvent = true;
    }

    public static void captureBlockBreakPlayer(BlockBreakEvent event) {
        WorkerSlot slot = workerSlotCreate();
        if (slot != null) {
            slot.blockBreakEventStack.push(new BlockBreakEventContext(event, slot.isPrimaryEvent));
            slot.isPrimaryEvent = false;
            return;
        }
        blockBreakEventStack.push(new BlockBreakEventContext(event, isPrimaryEvent));
        isPrimaryEvent = false;
    }

    public static List<ItemEntity> getBlockDrops() {
        if (isWorkerThread()) {
            WorkerSlot slot = workerSlotOrNull();
            if (slot == null) {
                return null;
            }
            if (!slot.blockBreakEventStack.empty()) {
                return slot.blockBreakEventStack.peek().getBlockDrops();
            } else if (slot.captureBlockPopRes) {
                return Preconditions.checkNotNull(slot.extraDrops, "Not capturing drops!");
            }
            return null;
        }
        if (!blockBreakEventStack.empty()) {
            return blockBreakEventStack.peek().getBlockDrops();
        } else if (captureBlockPopRes) {
            return Preconditions.checkNotNull(extraDrops, "Not capturing drops!");
        } else {
            return null;
        }
    }

    public static boolean getBlockBreakDropItems() {
        if (isWorkerThread()) {
            WorkerSlot slot = workerSlotOrNull();
            return slot == null || slot.blockBreakEventStack.empty() || slot.blockBreakEventStack.peek().isDropItems();
        }
        if (!blockBreakEventStack.empty()) {
            return blockBreakEventStack.peek().isDropItems();
        }
        return true;
    }

    public static BlockBreakEventContext popPrimaryBlockBreakEvent() {
        Stack<BlockBreakEventContext> stack;
        if (isWorkerThread()) {
            WorkerSlot slot = workerSlotOrNull();
            if (slot == null) {
                return null;
            }
            stack = slot.blockBreakEventStack;
        } else {
            stack = blockBreakEventStack;
        }
        if (!stack.empty()) {
            BlockBreakEventContext eventContext = stack.pop();

            ArrayList<BlockBreakEventContext> unhandledEvents = new ArrayList<>();
            while (!stack.empty() && !eventContext.isPrimary()) {
                unhandledEvents.add(eventContext);
                eventContext = stack.pop();
            }

            if (!unhandledEvents.isEmpty()) {
                eventContext.mergeAllDrops(unhandledEvents);
            }

            return eventContext;
        } else {
            return null;
        }
    }

    public static BlockBreakEventContext popSecondaryBlockBreakEvent() {
        Stack<BlockBreakEventContext> stack;
        if (isWorkerThread()) {
            WorkerSlot slot = workerSlotOrNull();
            if (slot == null) {
                return null;
            }
            stack = slot.blockBreakEventStack;
        } else {
            stack = blockBreakEventStack;
        }
        if (!stack.empty()) {
            BlockBreakEventContext eventContext = stack.peek();
            if (!eventContext.isPrimary()) {
                return stack.pop();
            }
        }
        return null;
    }

    public static void clearBlockBreakEventContexts() {
        if (isWorkerThread()) {
            WorkerSlot slot = workerSlotOrNull();
            if (slot != null && !slot.blockBreakEventStack.empty()) {
                slot.blockBreakEventStack.clear();
            }
            return;
        }
        if (!blockBreakEventStack.empty()) {
            blockBreakEventStack.clear();
        }
    }

    private static String quitMessage;

    public static void captureQuitMessage(String quitMessage) {
        ArclightCaptures.quitMessage = quitMessage;
    }

    public static String getQuitMessage() {
        try {
            return quitMessage;
        } finally {
            quitMessage = null;
        }
    }

    private static Direction placeEventDirection;

    public static void capturePlaceEventDirection(Direction direction) {
        ArclightCaptures.placeEventDirection = direction;
    }

    public static Direction getPlaceEventDirection() {
        try {
            return placeEventDirection;
        } finally {
            placeEventDirection = null;
        }
    }

    private static InteractionHand placeEventHand;

    public static void capturePlaceEventHand(InteractionHand hand) {
        ArclightCaptures.placeEventHand = hand;
    }

    public static InteractionHand getPlaceEventHand(InteractionHand hand) {
        try {
            return placeEventHand == null ? hand : placeEventHand;
        } finally {
            placeEventHand = null;
        }
    }

    private static transient AbstractContainerMenu arclight$capturedContainer;

    public static void captureWorkbenchContainer(AbstractContainerMenu container) {
        arclight$capturedContainer = container;
    }

    public static AbstractContainerMenu getWorkbenchContainer() {
        try {
            return arclight$capturedContainer;
        } finally {
            arclight$capturedContainer = null;
        }
    }

    private static transient Entity damageEventEntity;

    public static void captureDamageEventEntity(Entity entity) {
        WorkerSlot slot = workerSlotCreate();
        if (slot != null) {
            slot.damageEventEntity = entity;
            return;
        }
        damageEventEntity = entity;
    }

    public static Entity getDamageEventEntity() {
        if (isWorkerThread()) {
            WorkerSlot slot = workerSlotOrNull();
            if (slot == null) {
                return null;
            }
            Entity e = slot.damageEventEntity;
            slot.damageEventEntity = null;
            return e;
        }
        try {
            return damageEventEntity;
        } finally {
            damageEventEntity = null;
        }
    }

    private static transient BlockPos damageEventBlock;

    public static void captureDamageEventBlock(BlockPos blockState) {
        WorkerSlot slot = workerSlotCreate();
        if (slot != null) {
            slot.damageEventBlock = blockState;
            return;
        }
        damageEventBlock = blockState;
    }

    public static BlockPos getDamageEventBlock() {
        if (isWorkerThread()) {
            WorkerSlot slot = workerSlotOrNull();
            if (slot == null) {
                return null;
            }
            BlockPos p = slot.damageEventBlock;
            slot.damageEventBlock = null;
            return p;
        }
        try {
            return damageEventBlock;
        } finally {
            damageEventBlock = null;
        }
    }

    private static transient Stack<Player> containerOwner = new Stack<>();

    public static void captureContainerOwner(Player entity) {
        containerOwner.push(entity);
    }

    public static Player getContainerOwner() {
        return containerOwner.peek();
    }

    public static void popContainerOwner(Player entity) {
        if (!containerOwner.empty() && entity == getContainerOwner()) {
            containerOwner.pop();
        }
    }

    private static transient CraftPortalEvent craftPortalEvent;

    public static void captureCraftPortalEvent(CraftPortalEvent event) {
        craftPortalEvent = event;
    }

    public static CraftPortalEvent getCraftPortalEvent() {
        try {
            return craftPortalEvent;
        } finally {
            craftPortalEvent = null;
        }
    }

    private static transient Entity endPortalEntity;
    private static transient boolean spawnPortal;

    public static void captureEndPortalEntity(Entity entity, boolean portal) {
        endPortalEntity = entity;
        spawnPortal = portal;
    }

    public static boolean getEndPortalSpawn() {
        return spawnPortal;
    }

    public static Entity getEndPortalEntity() {
        try {
            return endPortalEntity;
        } finally {
            endPortalEntity = null;
            spawnPortal = false;
        }
    }

    private static Stack<ArclightDamageContainer> damageContainers = new Stack<>();

    public static void captureDamageContainer(ArclightDamageContainer container) {
        WorkerSlot slot = workerSlotCreate();
        if (slot != null) {
            slot.damageContainers.push(container);
            return;
        }
        damageContainers.push(container);
    }

    public static ArclightDamageContainer getDamageContainer() {
        if (isWorkerThread()) {
            WorkerSlot slot = workerSlotCreate();
            return slot.damageContainers.peek();
        }
        return damageContainers.peek();
    }

    public static void popDamageContainer() {
        if (isWorkerThread()) {
            WorkerSlot slot = workerSlotOrNull();
            if (slot != null) {
                slot.damageContainers.pop();
            }
            return;
        }
        damageContainers.pop();
    }

    private static transient WorldLoader.DataLoadContext dataLoadContext;

    public static void captureDataLoadContext(WorldLoader.DataLoadContext context) {
        dataLoadContext = context;
    }

    public static WorldLoader.DataLoadContext getDataLoadContext() {
        try {
            return Objects.requireNonNull(dataLoadContext, "dataLoadContext");
        } finally {
            dataLoadContext = null;
        }
    }

    private static transient BlockEntity tickingBlockEntity;

    public static void captureTickingBlockEntity(BlockEntity entity) {
        if (Thread.currentThread() instanceof io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool.PrtsWorkerThread wt) {
            wt.captureTickingBlockEntity = entity;
            return;
        }
        tickingBlockEntity = entity;
    }

    public static void resetTickingBlockEntity() {
        if (Thread.currentThread() instanceof io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool.PrtsWorkerThread wt) {
            wt.captureTickingBlockEntity = null;
            return;
        }
        tickingBlockEntity = null;
    }

    @SuppressWarnings("unchecked")
    public static <T extends BlockEntity> T getTickingBlockEntity() {
        if (Thread.currentThread() instanceof io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool.PrtsWorkerThread wt) {
            return (T) wt.captureTickingBlockEntity;
        }
        return (T) tickingBlockEntity;
    }

    private static ServerLevel tickingLevel;
    private static BlockPos tickingPosition;

    public static void captureTickingBlock(ServerLevel level, BlockPos pos) {
        if (Thread.currentThread() instanceof io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool.PrtsWorkerThread wt) {
            wt.captureTickingLevel = level;
            wt.captureTickingPos = pos;
            return;
        }
        tickingLevel = level;
        tickingPosition = pos;
    }

    public static ServerLevel getTickingLevel() {
        if (Thread.currentThread() instanceof io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool.PrtsWorkerThread wt) {
            return (ServerLevel) wt.captureTickingLevel;
        }
        return tickingLevel;
    }

    public static BlockPos getTickingPosition() {
        if (Thread.currentThread() instanceof io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool.PrtsWorkerThread wt) {
            return (BlockPos) wt.captureTickingPos;
        }
        return tickingPosition;
    }

    public static void resetTickingBlock() {
        if (Thread.currentThread() instanceof io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool.PrtsWorkerThread wt) {
            wt.captureTickingLevel = null;
            wt.captureTickingPos = null;
            return;
        }
        tickingLevel = null;
        tickingPosition = null;
    }

    private static Entity tickingEntity;

    public static void captureTickingEntity(Entity entity) {
        if (Thread.currentThread() instanceof io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool.PrtsWorkerThread wt) {
            wt.captureTickingEntity = entity;
            return;
        }
        tickingEntity = entity;
    }

    public static Entity getTickingEntity() {
        if (Thread.currentThread() instanceof io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool.PrtsWorkerThread wt) {
            return (Entity) wt.captureTickingEntity;
        }
        return tickingEntity;
    }

    public static void resetTickingEntity() {
        if (Thread.currentThread() instanceof io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool.PrtsWorkerThread wt) {
            wt.captureTickingEntity = null;
            return;
        }
        tickingEntity = null;
    }

    private static EntityPotionEffectEvent.Cause effectCause;

    public static void captureEffectCause(EntityPotionEffectEvent.Cause cause) {
        WorkerSlot slot = workerSlotCreate();
        if (slot != null) {
            slot.effectCause = cause;
            return;
        }
        effectCause = cause;
    }

    public static EntityPotionEffectEvent.Cause getEffectCause() {
        if (isWorkerThread()) {
            WorkerSlot slot = workerSlotOrNull();
            if (slot == null) {
                return null;
            }
            EntityPotionEffectEvent.Cause c = slot.effectCause;
            slot.effectCause = null;
            return c;
        }
        try {
            return effectCause;
        } finally {
            effectCause = null;
        }
    }

    private static BlockPos spreadPos;

    public static BlockPos captureSpreadSource(BlockPos source) {
        WorkerSlot slot = workerSlotCreate();
        if (slot != null) {
            BlockPos old = slot.spreadPos;
            slot.spreadPos = source.immutable();
            return old;
        }
        BlockPos old = spreadPos;
        spreadPos = source.immutable();
        return old;
    }

    public static BlockPos getSpreadPos() {
        if (isWorkerThread()) {
            WorkerSlot slot = workerSlotOrNull();
            return slot == null ? null : slot.spreadPos;
        }
        return spreadPos;
    }

    public static void resetSpreadSource(BlockPos old, BlockPos now) {
        if (isWorkerThread()) {
            WorkerSlot slot = workerSlotOrNull();
            if (slot != null && slot.spreadPos == now) {
                slot.spreadPos = old;
            }
            return;
        }
        if (spreadPos == now) spreadPos = old;
    }

    private static boolean playerInteractCancelled;

    public static void cancelNextPlayerInteract() {
        WorkerSlot slot = workerSlotCreate();
        if (slot != null) {
            slot.playerInteractCancelled = true;
            return;
        }
        playerInteractCancelled = true;
    }

    public static boolean shouldCancelPlayerInteract() {
        if (isWorkerThread()) {
            WorkerSlot slot = workerSlotOrNull();
            if (slot == null) {
                return false;
            }
            boolean v = slot.playerInteractCancelled;
            slot.playerInteractCancelled = false;
            return v;
        }
        try {
            return playerInteractCancelled;
        } finally {
            playerInteractCancelled = false;
        }
    }

    private static boolean captureBlockPopRes = false;

    public static void captureBlockPopResForExtraDrops(boolean state) {
        WorkerSlot slot = workerSlotCreate();
        if (slot != null) {
            slot.captureBlockPopRes = state;
            return;
        }
        captureBlockPopRes = state;
    }

    private static List<ItemEntity> extraDrops;

    /**
     * 1. Used by armor stands to capture their contents. <br/>
     * 2. Used by foxes to capture their drops. <br/>
     * 3. SENTINEL
     * @see io.izzel.arclight.common.mod.server.event.EntityEventHandler#monitorLivingDrops(LivingEntity, DamageSource, List, boolean)
     */
    public static void captureExtraDrops(List<ItemEntity> capturedDrops) {
        WorkerSlot slot = workerSlotCreate();
        if (slot != null) {
            slot.extraDrops = capturedDrops;
            return;
        }
        extraDrops = capturedDrops;
    }

    public static List<ItemEntity> consumeExtraDrops() {
        if (isWorkerThread()) {
            WorkerSlot slot = workerSlotOrNull();
            if (slot == null) {
                return null;
            }
            List<ItemEntity> d = slot.extraDrops;
            slot.extraDrops = null;
            return d;
        }
        try {
            return extraDrops;
        } finally {
            extraDrops = null;
        }
    }

    private static Inventory deathPlayerInv;

    public static void capturePlayerDeathInv(Inventory inventory) {
        deathPlayerInv = inventory;
    }

    public static Inventory getDeathPlayerInv() {
        try {
            return deathPlayerInv;
        } finally {
            deathPlayerInv = null;
        }
    }

    public static class BlockBreakEventContext {

        private final BlockBreakEvent blockBreakEvent;
        private final ArrayList<ItemEntity> blockDrops;
        private final BlockState blockBreakPlayerState;
        private final boolean primary;
        private final boolean dropItems;

        public BlockBreakEventContext(BlockBreakEvent event, boolean primary) {
            this.blockBreakEvent = event;
            this.blockDrops = new ArrayList<>();
            this.blockBreakPlayerState = event.getBlock().getState();
            this.primary = primary;
            this.dropItems = event.isDropItems();
        }

        public BlockBreakEvent getEvent() {
            return blockBreakEvent;
        }

        public ArrayList<ItemEntity> getBlockDrops() {
            return blockDrops;
        }

        public boolean isDropItems() {
            return dropItems;
        }

        public BlockState getBlockBreakPlayerState() {
            return blockBreakPlayerState;
        }

        public void mergeAllDrops(List<BlockBreakEventContext> others) {
            for (BlockBreakEventContext other : others) {
                this.getBlockDrops().addAll(other.getBlockDrops());
            }
        }

        public boolean isPrimary() {
            return primary;
        }
    }
}
