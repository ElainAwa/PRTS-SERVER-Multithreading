/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.configuration.file.YamlConfigurationOptions.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.configuration.file.YamlConfigurationOptions.class, remap = false)
public abstract class PaperYamlConfigurationOptionsApiMixin {

    public int codePointLimit() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.configuration.file.YamlConfigurationOptions codePointLimit(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
