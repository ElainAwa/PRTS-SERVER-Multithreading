/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.commit;

/** Maps a commit pair to one of a fixed number of lanes. The hash is stable across runs and the
 * pair is the only input, so every row of one pair reaches the same shard and no row of another
 * pair shares its commit state. */
final class CommitShardRouter {

    private static final long FNV_OFFSET = 0xcbf29ce484222325L;
    private static final long FNV_PRIME = 0x100000001b3L;

    private final int shards;

    CommitShardRouter(int shards) {
        if (shards < 1) {
            throw new IllegalArgumentException("at least one shard");
        }
        this.shards = shards;
    }

    int shards() {
        return shards;
    }

    int shard(String worldId, String domainId) {
        long hash = FNV_OFFSET;
        hash = fold(hash, worldId);
        hash = fold(hash, "\u0000");
        hash = fold(hash, domainId);
        return (int) Math.floorMod(hash, shards);
    }

    private static long fold(long hash, String text) {
        String value = text == null ? "" : text;
        long next = hash;
        for (int index = 0; index < value.length(); index++) {
            next ^= value.charAt(index);
            next *= FNV_PRIME;
        }
        return next;
    }
}
