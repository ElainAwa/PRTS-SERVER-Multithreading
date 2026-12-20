/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import io.izzel.arclight.common.bridge.core.world.entity.animal.FoxBridge;
import org.bukkit.craftbukkit.v.entity.CraftFox;

public final class PaperFoxes {

    private PaperFoxes() {
    }

    public static boolean isInterested(CraftFox fox) {
        return fox.getHandle().isInterested();
    }

    public static void setInterested(CraftFox fox, boolean interested) {
        fox.getHandle().setIsInterested(interested);
    }

    public static boolean isLeaping(CraftFox fox) {
        return fox.getHandle().isPouncing();
    }

    public static void setLeaping(CraftFox fox, boolean leaping) {
        fox.getHandle().setIsPouncing(leaping);
    }

    public static boolean isDefending(CraftFox fox) {
        return ((FoxBridge) fox.getHandle()).bridge$isDefending();
    }

    public static void setDefending(CraftFox fox, boolean defending) {
        ((FoxBridge) fox.getHandle()).bridge$setDefending(defending);
    }

    public static void setFaceplanted(CraftFox fox, boolean faceplanted) {
        ((FoxBridge) fox.getHandle()).bridge$setFaceplanted(faceplanted);
    }
}
