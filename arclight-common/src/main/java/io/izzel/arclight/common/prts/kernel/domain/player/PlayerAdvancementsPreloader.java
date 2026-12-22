/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.player;

import com.google.gson.JsonElement;
import com.google.gson.internal.Streams;
import com.google.gson.stream.JsonReader;
import com.mojang.datafixers.DataFixer;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.JsonOps;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.storage.LevelResource;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Offloads player advancement JSON reading and DataFixer decoding onto the async login
 * authenticator thread so main-thread login does not stall for a second decoding legacy data.
 */
public final class PlayerAdvancementsPreloader {

    private static final long TTL_NANOS = 60_000_000_000L;
    private static final int MAX_ENTRIES = 256;
    private static final int ADVANCEMENTS_DATA_VERSION = 1343;

    private record Entry(Object data, long lastModifiedMillis, long size, long expiresAtNanos) {
    }

    private static final ConcurrentHashMap<Path, Entry> CACHE = new ConcurrentHashMap<>(32);
    private static final AtomicLong PRELOAD_HITS = new AtomicLong();
    private static final AtomicLong PRELOAD_STORES = new AtomicLong();

    private static volatile boolean codecLookupAttempted;
    private static volatile Codec<?> rawDataCodec;
    private static volatile DataFixer cachedFixer;
    private static volatile Codec<?> cachedWrappedCodec;

    private PlayerAdvancementsPreloader() {
    }

    /** Preloads and decodes one player's advancement file off the server thread during login. */
    public static void preloadOnAuthThread(MinecraftServer server, UUID playerUuid) {
        if (!KernelSettings.enabled() || server == null || playerUuid == null) {
            return;
        }
        try {
            Path savePath = server.getWorldPath(LevelResource.PLAYER_ADVANCEMENTS_DIR)
                .resolve(playerUuid + ".json").normalize();
            preloadPath(savePath, server.getFixerUpper());
        } catch (Throwable ignored) {
            // Leave cache empty so Server thread executes the exact vanilla load path.
        }
    }

    /** Preloads and decodes {@code savePath} with {@code fixer} into the short-lived cache. */
    public static boolean preloadPath(Path savePath, DataFixer fixer) {
        if (savePath == null || fixer == null) {
            return false;
        }
        Codec<?> wrapped = wrappedCodec(fixer);
        if (wrapped == null) {
            return false;
        }
        return preloadPathWithCodec(savePath, wrapped);
    }

    static boolean preloadPathWithCodec(Path savePath, Codec<?> codec) {
        if (savePath == null || codec == null) {
            return false;
        }
        Path key = savePath.normalize();
        try {
            if (!Files.isRegularFile(key)) {
                return false;
            }
            BasicFileAttributes attrs = Files.readAttributes(key, BasicFileAttributes.class);
            long mtime = attrs.lastModifiedTime().toMillis();
            long size = attrs.size();
            Object decoded;
            try (JsonReader reader = new JsonReader(Files.newBufferedReader(key, StandardCharsets.UTF_8))) {
                reader.setLenient(false);
                JsonElement element = Streams.parse(reader);
                DataResult<?> result = codec.parse(JsonOps.INSTANCE, element);
                decoded = result.result().orElse(null);
            }
            if (decoded == null) {
                return false;
            }
            evictExpiredIfNeeded();
            CACHE.put(key, new Entry(decoded, mtime, size, System.nanoTime() + TTL_NANOS));
            PRELOAD_STORES.incrementAndGet();
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** Consumes a pre-decoded advancement payload if present, unexpired, and unchanged on disk. */
    public static Object takeIfValid(Path savePath) {
        if (savePath == null || CACHE.isEmpty()) {
            return null;
        }
        Path key = savePath.normalize();
        Entry entry = CACHE.remove(key);
        if (entry == null || System.nanoTime() > entry.expiresAtNanos()) {
            return null;
        }
        try {
            if (!Files.isRegularFile(key)) {
                return null;
            }
            BasicFileAttributes attrs = Files.readAttributes(key, BasicFileAttributes.class);
            if (attrs.lastModifiedTime().toMillis() != entry.lastModifiedMillis()
                    || attrs.size() != entry.size()) {
                return null;
            }
            PRELOAD_HITS.incrementAndGet();
            return entry.data();
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** Returns cumulative cache hits consumed by {@code PlayerAdvancements.load}. */
    public static long hitCount() {
        return PRELOAD_HITS.get();
    }

    /** Returns cumulative entries preloaded off-thread. */
    public static long storeCount() {
        return PRELOAD_STORES.get();
    }

    /** Clears all cached preloaded entries (used on server shutdown or tests). */
    public static void clear() {
        CACHE.clear();
    }

    private static Codec<?> wrappedCodec(DataFixer fixer) {
        if (cachedFixer == fixer && cachedWrappedCodec != null) {
            return cachedWrappedCodec;
        }
        Codec<?> base = resolveRawDataCodec();
        if (base == null) {
            return null;
        }
        Codec<?> wrapped = DataFixTypes.ADVANCEMENTS.wrapCodec(base, fixer, ADVANCEMENTS_DATA_VERSION);
        cachedFixer = fixer;
        cachedWrappedCodec = wrapped;
        return wrapped;
    }

    private static Codec<?> resolveRawDataCodec() {
        if (codecLookupAttempted) {
            return rawDataCodec;
        }
        codecLookupAttempted = true;
        try {
            Class<?> dataClass = Class.forName("net.minecraft.server.PlayerAdvancements$Data");
            var field = dataClass.getDeclaredField("CODEC");
            field.setAccessible(true);
            Object value = field.get(null);
            if (value instanceof Codec<?> codec) {
                rawDataCodec = codec;
            }
        } catch (Throwable ignored) {
            rawDataCodec = null;
        }
        return rawDataCodec;
    }

    private static void evictExpiredIfNeeded() {
        if (CACHE.size() < MAX_ENTRIES) {
            return;
        }
        long now = System.nanoTime();
        Iterator<Map.Entry<Path, Entry>> it = CACHE.entrySet().iterator();
        while (it.hasNext()) {
            if (now > it.next().getValue().expiresAtNanos()) {
                it.remove();
            }
        }
        if (CACHE.size() >= MAX_ENTRIES) {
            CACHE.clear();
        }
    }
}
