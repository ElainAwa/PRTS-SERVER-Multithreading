/* SPDX-License-Identifier: GPL-3.0-or-later */
package org.bukkit;

import java.util.function.Consumer;

/**
 * Nest host for the paper chunk callback. The host class is not shipped.
 */
public class World {

    public interface ChunkLoadCallback extends Consumer<Chunk> {

        void onLoad(Chunk chunk);

        @Override
        default void accept(Chunk chunk) {
            onLoad(chunk);
        }
    }
}
