/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.world.flag;

import org.bukkit.FeatureFlag;

import java.util.Set;

/**
 * A value that depends on feature flags.
 */
public interface FeatureDependant {

    default Set<FeatureFlag> requiredFeatures() {
        return FeatureFlagProvider.provider().requiredFeatures(this);
    }
}
