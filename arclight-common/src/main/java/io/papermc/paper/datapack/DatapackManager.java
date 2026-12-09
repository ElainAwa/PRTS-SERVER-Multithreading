/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.datapack;

import java.util.Collection;

/**
 * Lists datapacks. Refreshing the pack set is unsupported.
 */
public interface DatapackManager {

    void refreshPacks();

    Datapack getPack(String name);

    Collection<Datapack> getPacks();

    Collection<Datapack> getEnabledPacks();
}
