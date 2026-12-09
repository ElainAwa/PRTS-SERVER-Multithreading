/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.world.flag;

import org.bukkit.FeatureFlag;

import java.util.Optional;
import java.util.ServiceLoader;
import java.util.Set;

interface FeatureFlagProvider {

    Optional<FeatureFlagProvider> PROVIDER = ServiceLoader.load(FeatureFlagProvider.class).findFirst();

    static FeatureFlagProvider provider() {
        return PROVIDER.orElseThrow(() -> new UnsupportedOperationException("UNSUPPORTED"));
    }

    Set<FeatureFlag> requiredFeatures(FeatureDependant dependant);
}
