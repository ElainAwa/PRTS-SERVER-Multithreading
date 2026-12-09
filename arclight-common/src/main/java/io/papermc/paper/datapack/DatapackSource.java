/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.datapack;

/**
 * Where a datapack was loaded from.
 */
public interface DatapackSource {

    DatapackSource DEFAULT = create("default");

    DatapackSource BUILT_IN = create("built_in");

    DatapackSource FEATURE = create("feature");

    DatapackSource WORLD = create("world");

    DatapackSource SERVER = create("server");

    private static DatapackSource create(String name) {
        return new DatapackSourceImpl(name);
    }
}
