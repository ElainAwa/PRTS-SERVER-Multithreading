/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.datapack;

import net.kyori.adventure.text.Component;
import org.bukkit.FeatureFlag;

import java.util.Set;

/**
 * One datapack. Changing whether it is enabled is unsupported.
 */
public interface Datapack {

    String getName();

    Component getTitle();

    Component getDescription();

    boolean isRequired();

    Compatibility getCompatibility();

    Set<FeatureFlag> getRequiredFeatures();

    boolean isEnabled();

    void setEnabled(boolean enabled);

    DatapackSource getSource();

    Component computeDisplayName();

    enum Compatibility {
        TOO_OLD,
        TOO_NEW,
        COMPATIBLE
    }
}
