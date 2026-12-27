/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.IntPredicate;

/** Authoritative inventory mutation epoch tracking and compact non-empty slot bitmaps for
 * zero-wait inventory trackers and fast non-empty vault scanning. */
public final class PrtsInventoryEpoch {

    private static final AtomicLong SOURCE_ID_GEN = new AtomicLong(1L);

    private static final String ITEM_STACK_HANDLER_CLASS = "net.neoforged.neoforge.items.ItemStackHandler";
    private static final String ITEM_VAULT_PREFIX = "com.simibubi.create.content.logistics.vault.ItemVaultBlockEntity$";
    private static final String ITEM_SILO_PREFIX = "com.hlysine.create_connected.content.itemsilo.ItemSiloBlockEntity$";
    private static final String MINECOLONIES_API_RACK_INV = "com.minecolonies.api.tileentities.AbstractTileEntityRack$RackInventory";
    private static final String MINECOLONIES_CORE_RACK_INV = "com.minecolonies.core.tileentities.AbstractTileEntityRack$RackInventory";
    private static final String SAME_SIZE_COMBINED_CLASS = "com.simibubi.create.foundation.utility.SameSizeCombinedInvWrapper";

    private static final ClassValue<Boolean> AUTHORITATIVE_STACK_HANDLER = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            return checkAuthoritativeItemStackHandler(type);
        }
    };

    private static final ClassValue<Boolean> AUTHORITATIVE_VANILLA_CONTAINER = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            return checkAuthoritativeVanillaContainer(type);
        }
    };

    private static final ClassValue<Boolean> AUTHORITATIVE_COMBINED_CLASS = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            String name = type.getName();
            return "net.neoforged.neoforge.items.wrapper.CombinedInvWrapper".equals(name)
                || SAME_SIZE_COMBINED_CLASS.equals(name);
        }
    };

    private PrtsInventoryEpoch() {
    }

    /** Implemented by containers and item handlers that maintain an authoritative mutation epoch. */
    public interface EpochTracked {

        long prts$epochId();

        long prts$inventoryEpoch();

        boolean prts$isEpochAuthoritative();

        void prts$bumpInventoryEpoch();
    }

    /** Marker implemented by verified third-party ItemStackHandler mixins whose mutation hooks are active. */
    public interface VerifiedExternalEpochHandler {
    }

    /** Implemented by handlers that must run an explicit callback when a menu mutates a stack in place. */
    public interface InPlaceSlotChangeBridge {

        void prts$onInPlaceSlotChanged(int slot);
    }

    /** Implemented by authoritative handlers that expose a compact ascending non-empty slot bitmap. */
    public interface NonEmptyBitmapHandler {

        boolean prts$bitmapReady();

        int prts$nextNonEmptySlot(int fromSlot);

        int prts$nonEmptyCount();

        void prts$invalidateBitmap();
    }

    /** Allocates a process-unique non-zero source identifier for an inventory instance. */
    public static long nextEpochSourceId() {
        return SOURCE_ID_GEN.getAndIncrement();
    }

    /** Mixes a child inventory epoch into a combined aggregate epoch without heap allocation. */
    public static long mixChildEpoch(long acc, long childEpoch) {
        long mixed = childEpoch + 0x9E3779B97F4A7C15L;
        mixed = (mixed ^ (mixed >>> 30)) * 0xBF58476D1CE4E5B9L;
        mixed = (mixed ^ (mixed >>> 27)) * 0x94D049BB133111EBL;
        return acc * 31L + (mixed ^ (mixed >>> 31));
    }

    /** Returns true only when the given ItemStackHandler runtime class is proven to route all slot
     * mutations through ItemStackHandler hooks or verified safe overrides. */
    public static boolean isAuthoritativeItemStackHandler(Class<?> type) {
        return type != null && AUTHORITATIVE_STACK_HANDLER.get(type);
    }

    /** Returns true only for vanilla container block entities and SimpleContainer without unknown
     * third-party overrides that might mutate slots silently. */
    public static boolean isAuthoritativeVanillaContainer(Class<?> type) {
        return type != null && AUTHORITATIVE_VANILLA_CONTAINER.get(type);
    }

    /** Returns true only for exact CombinedInvWrapper or Create SameSizeCombinedInvWrapper. */
    public static boolean isAuthoritativeCombinedClass(Class<?> type) {
        return type != null && AUTHORITATIVE_COMBINED_CLASS.get(type);
    }

    /** Returns true for exact whitelisted ItemStackHandler class names verified to route mutations safely. */
    public static boolean isWhitelistedItemStackHandlerName(String name) {
        return name != null && (ITEM_STACK_HANDLER_CLASS.equals(name)
            || name.startsWith(ITEM_VAULT_PREFIX)
            || name.startsWith(ITEM_SILO_PREFIX)
            || MINECOLONIES_API_RACK_INV.equals(name)
            || MINECOLONIES_CORE_RACK_INV.equals(name));
    }

    /** Notifies an underlying item handler that a container slot was mutated in place (e.g. menu merge). */
    public static void notifySlotChanged(Object handler) {
        notifySlotChanged(handler, -1);
    }

    /** Notifies an underlying item handler that {@code slotIndex} was mutated in place. */
    public static void notifySlotChanged(Object handler, int slotIndex) {
        if (handler instanceof InPlaceSlotChangeBridge bridge && slotIndex >= 0) {
            bridge.prts$onInPlaceSlotChanged(slotIndex);
        }
        if (handler instanceof NonEmptyBitmapHandler bmp) {
            bmp.prts$invalidateBitmap();
        } else if (handler instanceof EpochTracked et) {
            et.prts$bumpInventoryEpoch();
        }
    }

    private static boolean checkAuthoritativeItemStackHandler(Class<?> type) {
        if (isWhitelistedItemStackHandlerName(type.getName())) {
            return true;
        }
        // Only admit subclasses that inherit insertItem/extractItem/setStackInSlot directly from
        // ItemStackHandler; any subclass overriding those methods may bypass onContentsChanged.
        for (Class<?> cur = type; cur != null && cur != Object.class; cur = cur.getSuperclass()) {
            if (ITEM_STACK_HANDLER_CLASS.equals(cur.getName())) {
                return true;
            }
            for (Method m : cur.getDeclaredMethods()) {
                String mn = m.getName();
                if ("insertItem".equals(mn) || "extractItem".equals(mn) || "setStackInSlot".equals(mn)) {
                    return false;
                }
            }
        }
        return false;
    }

    private static boolean checkAuthoritativeVanillaContainer(Class<?> type) {
        String name = type.getName();
        if ("net.minecraft.world.SimpleContainer".equals(name)) {
            return true;
        }
        return name.startsWith("net.minecraft.world.level.block.entity.");
    }

    /** Compact bitset tracking non-empty slots in ascending slot order via trailing-zero scan. */
    public static final class SlotBitmap {

        private static final long[] EMPTY_WORDS = new long[0];

        private long[] words = EMPTY_WORDS;
        private int slotCount;
        private volatile boolean valid;

        public boolean isValid() {
            return this.valid;
        }

        public void invalidate() {
            this.valid = false;
        }

        public void rebuild(int slots, IntPredicate nonEmptyPredicate) {
            int n = Math.max(0, slots);
            int wordCount = (n + 63) >>> 6;
            long[] next = wordCount == 0 ? EMPTY_WORDS : new long[wordCount];
            for (int i = 0; i < n; i++) {
                if (nonEmptyPredicate.test(i)) {
                    next[i >>> 6] |= (1L << (i & 63));
                }
            }
            this.words = next;
            this.slotCount = n;
            this.valid = true;
        }

        public void updateSlot(int slot, boolean nonEmpty) {
            if (!this.valid) {
                return;
            }
            if (slot < 0 || slot >= this.slotCount) {
                this.valid = false;
                return;
            }
            int wordIdx = slot >>> 6;
            long bit = 1L << (slot & 63);
            if (nonEmpty) {
                this.words[wordIdx] |= bit;
            } else {
                this.words[wordIdx] &= ~bit;
            }
        }

        public int nextNonEmptySlot(int fromSlot) {
            if (!this.valid || fromSlot >= this.slotCount) {
                return -1;
            }
            int start = Math.max(0, fromSlot);
            long[] arr = this.words;
            int wordIdx = start >>> 6;
            if (wordIdx >= arr.length) {
                return -1;
            }
            long word = arr[wordIdx] & (~0L << (start & 63));
            while (true) {
                if (word != 0L) {
                    int slot = (wordIdx << 6) + Long.numberOfTrailingZeros(word);
                    return slot < this.slotCount ? slot : -1;
                }
                wordIdx++;
                if (wordIdx >= arr.length) {
                    return -1;
                }
                word = arr[wordIdx];
            }
        }

        public int nonEmptyCount() {
            if (!this.valid) {
                return 0;
            }
            long[] arr = this.words;
            int count = 0;
            for (int i = 0; i < arr.length; i++) {
                count += Long.bitCount(arr[i]);
            }
            return count;
        }
    }
}
