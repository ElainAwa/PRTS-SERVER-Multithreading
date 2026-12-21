/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import com.google.common.base.Preconditions;
import io.izzel.arclight.common.bridge.core.world.entity.decoration.ArmorStandBridge;
import io.papermc.paper.math.Rotations;
import net.minecraft.world.entity.decoration.ArmorStand;
import org.bukkit.craftbukkit.v.CraftEquipmentSlot;
import org.bukkit.craftbukkit.v.entity.CraftArmorStand;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

public final class PaperArmorStands {

    private PaperArmorStands() {
    }

    public static void addDisabledSlots(CraftArmorStand stand, EquipmentSlot[] slots) {
        Set<EquipmentSlot> disabled = getDisabledSlots(stand);
        Collections.addAll(disabled, slots);
        setDisabledSlots(stand, disabled.toArray(EquipmentSlot[]::new));
    }

    public static boolean canMove(CraftArmorStand stand) {
        return bridge(stand).bridge$canMove();
    }

    public static boolean canTick(CraftArmorStand stand) {
        return bridge(stand).bridge$canTick();
    }

    public static Rotations getBodyRotations(CraftArmorStand stand) {
        return fromNms(handle(stand).getBodyPose());
    }

    public static Set<EquipmentSlot> getDisabledSlots(CraftArmorStand stand) {
        Set<EquipmentSlot> disabled = new HashSet<>();
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            if (isSlotDisabled(stand, slot)) {
                disabled.add(slot);
            }
        }
        return disabled;
    }

    public static Rotations getHeadRotations(CraftArmorStand stand) {
        return fromNms(handle(stand).getHeadPose());
    }

    public static ItemStack getItem(CraftArmorStand stand, EquipmentSlot slot) {
        Preconditions.checkArgument(slot != null, "slot");
        Preconditions.checkArgument(slot != EquipmentSlot.BODY, "Cannot get body item");
        return stand.getEquipment().getItem(slot);
    }

    public static Rotations getLeftArmRotations(CraftArmorStand stand) {
        return fromNms(handle(stand).getLeftArmPose());
    }

    public static Rotations getLeftLegRotations(CraftArmorStand stand) {
        return fromNms(handle(stand).getLeftLegPose());
    }

    public static Rotations getRightArmRotations(CraftArmorStand stand) {
        return fromNms(handle(stand).getRightArmPose());
    }

    public static Rotations getRightLegRotations(CraftArmorStand stand) {
        return fromNms(handle(stand).getRightLegPose());
    }

    public static boolean isSlotDisabled(CraftArmorStand stand, EquipmentSlot slot) {
        Preconditions.checkArgument(slot != null, "slot");
        if (slot == EquipmentSlot.BODY) {
            return false;
        }
        return bridge(stand).bridge$isSlotDisabled(CraftEquipmentSlot.getNMS(slot));
    }

    public static void removeDisabledSlots(CraftArmorStand stand, EquipmentSlot[] slots) {
        Set<EquipmentSlot> disabled = getDisabledSlots(stand);
        for (EquipmentSlot slot : slots) {
            disabled.remove(slot);
        }
        setDisabledSlots(stand, disabled.toArray(EquipmentSlot[]::new));
    }

    public static void setBodyRotations(CraftArmorStand stand, Rotations rotations) {
        handle(stand).setBodyPose(toNms(rotations));
    }

    public static void setCanMove(CraftArmorStand stand, boolean move) {
        bridge(stand).bridge$setCanMove(move);
    }

    public static void setCanTick(CraftArmorStand stand, boolean tick) {
        bridge(stand).bridge$setCanTick(tick);
    }

    public static void setDisabledSlots(CraftArmorStand stand, EquipmentSlot[] slots) {
        int disabled = 0;
        for (EquipmentSlot slot : slots) {
            if (slot == EquipmentSlot.OFF_HAND || slot == EquipmentSlot.BODY) {
                continue;
            }
            int flag = CraftEquipmentSlot.getNMS(slot).getFilterFlag();
            disabled += (1 << flag) + (1 << flag + 8) + (1 << flag + 16);
        }
        bridge(stand).bridge$setDisabledSlots(disabled);
    }

    public static void setHeadRotations(CraftArmorStand stand, Rotations rotations) {
        handle(stand).setHeadPose(toNms(rotations));
    }

    public static void setItem(CraftArmorStand stand, EquipmentSlot slot, ItemStack item) {
        Preconditions.checkArgument(slot != null, "slot");
        Preconditions.checkArgument(slot != EquipmentSlot.BODY, "Cannot set body item");
        stand.getEquipment().setItem(slot, item);
    }

    public static void setLeftArmRotations(CraftArmorStand stand, Rotations rotations) {
        handle(stand).setLeftArmPose(toNms(rotations));
    }

    public static void setLeftLegRotations(CraftArmorStand stand, Rotations rotations) {
        handle(stand).setLeftLegPose(toNms(rotations));
    }

    public static void setRightArmRotations(CraftArmorStand stand, Rotations rotations) {
        handle(stand).setRightArmPose(toNms(rotations));
    }

    public static void setRightLegRotations(CraftArmorStand stand, Rotations rotations) {
        handle(stand).setRightLegPose(toNms(rotations));
    }

    private static ArmorStand handle(CraftArmorStand stand) {
        return (ArmorStand) stand.getHandle();
    }

    private static ArmorStandBridge bridge(CraftArmorStand stand) {
        return (ArmorStandBridge) handle(stand);
    }

    private static Rotations fromNms(net.minecraft.core.Rotations pose) {
        return Rotations.ofDegrees(pose.getX(), pose.getY(), pose.getZ());
    }

    private static net.minecraft.core.Rotations toNms(Rotations rotations) {
        Preconditions.checkArgument(rotations != null, "rotations");
        return new net.minecraft.core.Rotations((float) rotations.x(), (float) rotations.y(), (float) rotations.z());
    }
}
