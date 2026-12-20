/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import io.izzel.arclight.common.bridge.core.world.entity.animal.CatBridge;
import net.minecraft.world.entity.animal.Cat;
import org.bukkit.craftbukkit.v.entity.CraftCat;

public final class PaperCats {

    private PaperCats() {
    }

    public static boolean isLyingDown(CraftCat cat) {
        return handle(cat).isLying();
    }

    public static void setLyingDown(CraftCat cat, boolean lyingDown) {
        handle(cat).setLying(lyingDown);
    }

    public static boolean isHeadUp(CraftCat cat) {
        return ((CatBridge) handle(cat)).bridge$isRelaxStateOne();
    }

    public static void setHeadUp(CraftCat cat, boolean headUp) {
        ((CatBridge) handle(cat)).bridge$setRelaxStateOne(headUp);
    }

    private static Cat handle(CraftCat cat) {
        return cat.getHandle();
    }
}
