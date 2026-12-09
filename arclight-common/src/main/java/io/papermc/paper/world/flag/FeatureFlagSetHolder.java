/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.world.flag;

import org.bukkit.FeatureFlag;

import java.util.Set;

/**
 * A holder of the feature flags that are enabled.
 */
public interface FeatureFlagSetHolder {

    default boolean isEnabled(FeatureDependant dependant) {
        return getFeatureFlags().containsAll(dependant.requiredFeatures());
    }

    Set<FeatureFlag> getFeatureFlags();
}
