package io.izzel.arclight.common.mod.util;

import com.google.common.base.Preconditions;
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

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Thread- and task-scoped capture slots for values that travel between calls inside one
 * interaction. All formerly global static fields are consolidated into {@link CaptureFrame} so
 * worker threads never collide and host-escalated callbacks can borrow the caller's frame cleanly.
 */
public class ArclightCaptures {

    /** Per-thread / per-worker capture state frame that can be borrowed across host callbacks. */
    public static final class CaptureFrame {
        Entity entityChangeBlock;
        boolean lastEntityChangeBlockResult;
        boolean isPrimaryEvent;
        final ArrayDeque<BlockBreakEventContext> blockBreakEventStack = new ArrayDeque<>(4);
        String quitMessage;
        Direction placeEventDirection;
        InteractionHand placeEventHand;
        AbstractContainerMenu capturedContainer;
        Entity damageEventEntity;
        BlockPos damageEventBlock;
        final ArrayDeque<Player> containerOwner = new ArrayDeque<>(4);
        CraftPortalEvent craftPortalEvent;
        Entity endPortalEntity;
        boolean spawnPortal;
        final ArrayDeque<ArclightDamageContainer> damageContainers = new ArrayDeque<>(4);
        WorldLoader.DataLoadContext dataLoadContext;
        BlockEntity tickingBlockEntity;
        ServerLevel tickingLevel;
        BlockPos tickingPosition;
        Entity tickingEntity;
        EntityPotionEffectEvent.Cause effectCause;
        BlockPos spreadPos;
        boolean playerInteractCancelled;
        boolean captureBlockPopRes;
        List<ItemEntity> extraDrops;
        Inventory deathPlayerInv;

        /** Clears every transient capture slot so unconsumed state never leaks to the next unit. */
        public void resetAll() {
            entityChangeBlock = null;
            lastEntityChangeBlockResult = false;
            isPrimaryEvent = false;
            if (!blockBreakEventStack.isEmpty()) {
                blockBreakEventStack.clear();
            }
            quitMessage = null;
            placeEventDirection = null;
            placeEventHand = null;
            capturedContainer = null;
            damageEventEntity = null;
            damageEventBlock = null;
            if (!containerOwner.isEmpty()) {
                containerOwner.clear();
            }
            craftPortalEvent = null;
            endPortalEntity = null;
            spawnPortal = false;
            if (!damageContainers.isEmpty()) {
                damageContainers.clear();
            }
            dataLoadContext = null;
            tickingBlockEntity = null;
            tickingLevel = null;
            tickingPosition = null;
            tickingEntity = null;
            effectCause = null;
            spreadPos = null;
            playerInteractCancelled = false;
            captureBlockPopRes = false;
            extraDrops = null;
            deathPlayerInv = null;
        }
    }

    private static final ThreadLocal<CaptureFrame> THREAD_FRAME = ThreadLocal.withInitial(CaptureFrame::new);

    private static CaptureFrame currentFrame() {
        if (Thread.currentThread() instanceof io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool.PrtsWorkerThread wt) {
            CaptureFrame frame = (CaptureFrame) wt.arclightWorkerCaptures;
            if (frame == null) {
                frame = new CaptureFrame();
                wt.arclightWorkerCaptures = frame;
            }
            return frame;
        }
        return THREAD_FRAME.get();
    }

    /** Returns the calling worker thread's existing capture frame without creating one, or null. */
    public static CaptureFrame currentWorkerFrameOrNull() {
        if (Thread.currentThread() instanceof io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool.PrtsWorkerThread wt) {
            return (CaptureFrame) wt.arclightWorkerCaptures;
        }
        return null;
    }

    /** Borrows {@code frame} onto the calling host thread for one escalated callback and returns
     * the previously bound frame to pass to {@link #restoreFrame(CaptureFrame)}. */
    public static CaptureFrame borrowFrame(CaptureFrame frame) {
        if (frame == null) {
            return null;
        }
        CaptureFrame prev = THREAD_FRAME.get();
        THREAD_FRAME.set(frame);
        return prev;
    }

    /** Restores the host thread's capture frame after an escalated worker callback completes. */
    public static void restoreFrame(CaptureFrame previous) {
        if (previous != null) {
            THREAD_FRAME.set(previous);
        }
    }

    /** Resets the calling worker thread's capture frame on unit exit so state never bleeds across tasks. */
    public static void resetCurrentWorkerFrame() {
        CaptureFrame frame = currentWorkerFrameOrNull();
        if (frame != null) {
            frame.resetAll();
        }
    }

    public static void captureEntityChangeBlock(Entity entity) {
        currentFrame().entityChangeBlock = entity;
    }

    public static Entity getEntityChangeBlock() {
        CaptureFrame frame = currentFrame();
        Entity e = frame.entityChangeBlock;
        frame.entityChangeBlock = null;
        return e;
    }

    public static boolean getLastEntityChangeBlockResult() {
        return currentFrame().lastEntityChangeBlockResult;
    }

    public static boolean setLastEntityChangeBlockResult(boolean b) {
        return currentFrame().lastEntityChangeBlockResult = b;
    }

    /**
     * Indicates that next BlockBreakEvent is fired directly by ServerPlayerGameMode#destroyBlock
     * and need to be captured as primary event.
     *
     * @see net.minecraft.server.level.ServerPlayerGameMode#destroyBlock(BlockPos)
     */
    public static void captureNextBlockBreakEventAsPrimaryEvent() {
        currentFrame().isPrimaryEvent = true;
    }

    /** Clears an unconsumed primary-event flag after fireBlockBreak returns. */
    public static void clearPendingPrimaryBlockBreakFlag() {
        currentFrame().isPrimaryEvent = false;
    }

    /** Returns whether the current thread is inside an active ServerPlayerGameMode#destroyBlock
     * capture scope that will pair and pop any pushed BlockBreakEventContext. */
    public static boolean isCapturingBlockBreak() {
        CaptureFrame frame = currentFrame();
        return frame.isPrimaryEvent || !frame.blockBreakEventStack.isEmpty();
    }

    public static void captureBlockBreakPlayer(BlockBreakEvent event) {
        CaptureFrame frame = currentFrame();
        frame.blockBreakEventStack.push(new BlockBreakEventContext(event, frame.isPrimaryEvent));
        frame.isPrimaryEvent = false;
    }

    public static List<ItemEntity> getBlockDrops() {
        CaptureFrame frame = currentFrame();
        if (!frame.blockBreakEventStack.isEmpty()) {
            return frame.blockBreakEventStack.peek().getBlockDrops();
        } else if (frame.captureBlockPopRes) {
            return Preconditions.checkNotNull(frame.extraDrops, "Not capturing drops!");
        }
        return null;
    }

    public static boolean getBlockBreakDropItems() {
        CaptureFrame frame = currentFrame();
        if (!frame.blockBreakEventStack.isEmpty()) {
            return frame.blockBreakEventStack.peek().isDropItems();
        }
        return true;
    }

    public static BlockBreakEventContext popPrimaryBlockBreakEvent() {
        ArrayDeque<BlockBreakEventContext> stack = currentFrame().blockBreakEventStack;
        if (!stack.isEmpty()) {
            BlockBreakEventContext eventContext = stack.pop();
            ArrayList<BlockBreakEventContext> unhandledEvents = new ArrayList<>();
            while (!stack.isEmpty() && !eventContext.isPrimary()) {
                unhandledEvents.add(eventContext);
                eventContext = stack.pop();
            }
            if (!unhandledEvents.isEmpty()) {
                eventContext.mergeAllDrops(unhandledEvents);
            }
            return eventContext;
        }
        return null;
    }

    public static BlockBreakEventContext popSecondaryBlockBreakEvent() {
        ArrayDeque<BlockBreakEventContext> stack = currentFrame().blockBreakEventStack;
        if (!stack.isEmpty()) {
            BlockBreakEventContext eventContext = stack.peek();
            if (!eventContext.isPrimary()) {
                return stack.pop();
            }
        }
        return null;
    }

    public static void clearBlockBreakEventContexts() {
        ArrayDeque<BlockBreakEventContext> stack = currentFrame().blockBreakEventStack;
        if (!stack.isEmpty()) {
            stack.clear();
        }
    }

    public static void captureQuitMessage(String quitMessage) {
        currentFrame().quitMessage = quitMessage;
    }

    public static String getQuitMessage() {
        CaptureFrame frame = currentFrame();
        String msg = frame.quitMessage;
        frame.quitMessage = null;
        return msg;
    }

    public static void capturePlaceEventDirection(Direction direction) {
        currentFrame().placeEventDirection = direction;
    }

    public static Direction getPlaceEventDirection() {
        CaptureFrame frame = currentFrame();
        Direction dir = frame.placeEventDirection;
        frame.placeEventDirection = null;
        return dir;
    }

    public static void capturePlaceEventHand(InteractionHand hand) {
        currentFrame().placeEventHand = hand;
    }

    public static InteractionHand getPlaceEventHand(InteractionHand hand) {
        CaptureFrame frame = currentFrame();
        InteractionHand prev = frame.placeEventHand;
        frame.placeEventHand = null;
        return prev == null ? hand : prev;
    }

    public static void captureWorkbenchContainer(AbstractContainerMenu container) {
        currentFrame().capturedContainer = container;
    }

    public static AbstractContainerMenu getWorkbenchContainer() {
        CaptureFrame frame = currentFrame();
        AbstractContainerMenu menu = frame.capturedContainer;
        frame.capturedContainer = null;
        return menu;
    }

    public static void captureDamageEventEntity(Entity entity) {
        currentFrame().damageEventEntity = entity;
    }

    public static Entity getDamageEventEntity() {
        CaptureFrame frame = currentFrame();
        Entity e = frame.damageEventEntity;
        frame.damageEventEntity = null;
        return e;
    }

    public static void captureDamageEventBlock(BlockPos blockState) {
        currentFrame().damageEventBlock = blockState;
    }

    public static BlockPos getDamageEventBlock() {
        CaptureFrame frame = currentFrame();
        BlockPos p = frame.damageEventBlock;
        frame.damageEventBlock = null;
        return p;
    }

    public static void captureContainerOwner(Player entity) {
        if (entity != null) {
            currentFrame().containerOwner.push(entity);
        }
    }

    public static Player getContainerOwner() {
        ArrayDeque<Player> stack = currentFrame().containerOwner;
        return stack.isEmpty() ? null : stack.peek();
    }

    public static void popContainerOwner(Player entity) {
        ArrayDeque<Player> stack = currentFrame().containerOwner;
        if (!stack.isEmpty() && entity == stack.peek()) {
            stack.pop();
        }
    }

    public static void captureCraftPortalEvent(CraftPortalEvent event) {
        currentFrame().craftPortalEvent = event;
    }

    public static CraftPortalEvent getCraftPortalEvent() {
        CaptureFrame frame = currentFrame();
        CraftPortalEvent ev = frame.craftPortalEvent;
        frame.craftPortalEvent = null;
        return ev;
    }

    public static void captureEndPortalEntity(Entity entity, boolean portal) {
        CaptureFrame frame = currentFrame();
        frame.endPortalEntity = entity;
        frame.spawnPortal = portal;
    }

    public static boolean getEndPortalSpawn() {
        return currentFrame().spawnPortal;
    }

    public static Entity getEndPortalEntity() {
        CaptureFrame frame = currentFrame();
        Entity e = frame.endPortalEntity;
        frame.endPortalEntity = null;
        frame.spawnPortal = false;
        return e;
    }

    public static void captureDamageContainer(ArclightDamageContainer container) {
        currentFrame().damageContainers.push(container);
    }

    public static ArclightDamageContainer getDamageContainer() {
        return currentFrame().damageContainers.peek();
    }

    public static void popDamageContainer() {
        ArrayDeque<ArclightDamageContainer> stack = currentFrame().damageContainers;
        if (!stack.isEmpty()) {
            stack.pop();
        }
    }

    public static void captureDataLoadContext(WorldLoader.DataLoadContext context) {
        currentFrame().dataLoadContext = context;
    }

    public static WorldLoader.DataLoadContext getDataLoadContext() {
        CaptureFrame frame = currentFrame();
        try {
            return Objects.requireNonNull(frame.dataLoadContext, "dataLoadContext");
        } finally {
            frame.dataLoadContext = null;
        }
    }

    public static void captureTickingBlockEntity(BlockEntity entity) {
        currentFrame().tickingBlockEntity = entity;
    }

    public static void resetTickingBlockEntity() {
        currentFrame().tickingBlockEntity = null;
    }

    @SuppressWarnings("unchecked")
    public static <T extends BlockEntity> T getTickingBlockEntity() {
        return (T) currentFrame().tickingBlockEntity;
    }

    public static void captureTickingBlock(ServerLevel level, BlockPos pos) {
        CaptureFrame frame = currentFrame();
        frame.tickingLevel = level;
        frame.tickingPosition = pos;
    }

    public static ServerLevel getTickingLevel() {
        return currentFrame().tickingLevel;
    }

    public static BlockPos getTickingPosition() {
        return currentFrame().tickingPosition;
    }

    public static void resetTickingBlock() {
        CaptureFrame frame = currentFrame();
        frame.tickingLevel = null;
        frame.tickingPosition = null;
    }

    public static void captureTickingEntity(Entity entity) {
        currentFrame().tickingEntity = entity;
    }

    public static Entity getTickingEntity() {
        return currentFrame().tickingEntity;
    }

    public static void resetTickingEntity() {
        currentFrame().tickingEntity = null;
    }

    public static void captureEffectCause(EntityPotionEffectEvent.Cause cause) {
        currentFrame().effectCause = cause;
    }

    public static EntityPotionEffectEvent.Cause getEffectCause() {
        CaptureFrame frame = currentFrame();
        EntityPotionEffectEvent.Cause c = frame.effectCause;
        frame.effectCause = null;
        return c;
    }

    public static BlockPos captureSpreadSource(BlockPos source) {
        CaptureFrame frame = currentFrame();
        BlockPos old = frame.spreadPos;
        frame.spreadPos = source.immutable();
        return old;
    }

    public static BlockPos getSpreadPos() {
        return currentFrame().spreadPos;
    }

    public static void resetSpreadSource(BlockPos old, BlockPos now) {
        CaptureFrame frame = currentFrame();
        if (frame.spreadPos == now) {
            frame.spreadPos = old;
        }
    }

    public static void cancelNextPlayerInteract() {
        currentFrame().playerInteractCancelled = true;
    }

    public static boolean shouldCancelPlayerInteract() {
        CaptureFrame frame = currentFrame();
        boolean v = frame.playerInteractCancelled;
        frame.playerInteractCancelled = false;
        return v;
    }

    public static void captureBlockPopResForExtraDrops(boolean state) {
        currentFrame().captureBlockPopRes = state;
    }

    /**
     * 1. Used by armor stands to capture their contents. <br/>
     * 2. Used by foxes to capture their drops. <br/>
     * 3. SENTINEL
     * @see io.izzel.arclight.common.mod.server.event.EntityEventHandler#monitorLivingDrops(LivingEntity, DamageSource, List, boolean)
     */
    public static void captureExtraDrops(List<ItemEntity> capturedDrops) {
        currentFrame().extraDrops = capturedDrops;
    }

    public static List<ItemEntity> consumeExtraDrops() {
        CaptureFrame frame = currentFrame();
        List<ItemEntity> d = frame.extraDrops;
        frame.extraDrops = null;
        return d;
    }

    public static void capturePlayerDeathInv(Inventory inventory) {
        currentFrame().deathPlayerInv = inventory;
    }

    public static Inventory getDeathPlayerInv() {
        CaptureFrame frame = currentFrame();
        Inventory inv = frame.deathPlayerInv;
        frame.deathPlayerInv = null;
        return inv;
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
