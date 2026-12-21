/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import com.google.common.base.Preconditions;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.DecoratedPotBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.block.state.properties.Property;
import org.bukkit.Location;
import org.bukkit.craftbukkit.v.CraftWorld;
import org.bukkit.craftbukkit.v.block.data.CraftBlockData;
import org.bukkit.craftbukkit.v.inventory.CraftItemStack;
import org.bukkit.craftbukkit.v.util.CraftLocation;
import org.bukkit.craftbukkit.v.util.CraftVoxelShape;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.VoxelShape;

public final class PaperBlockData {

    private PaperBlockData() {
    }

    public static VoxelShape getCollisionShape(CraftBlockData data, Location location) {
        Preconditions.checkArgument(location != null, "location must not be null");
        CraftWorld world = (CraftWorld) location.getWorld();
        Preconditions.checkArgument(world != null, "location must not have a null world");
        BlockPos position = CraftLocation.toBlockPosition(location);
        return new CraftVoxelShape(data.getState().getCollisionShape(world.getHandle(), position));
    }

    public static float getDestroySpeed(CraftBlockData data, ItemStack itemStack, boolean considerEnchants) {
        net.minecraft.world.item.ItemStack nmsItemStack = CraftItemStack.asNMSCopy(itemStack);
        BlockState state = data.getState();
        float speed = nmsItemStack.getDestroySpeed(state);
        if (speed > 1.0F && considerEnchants) {
            Holder<net.minecraft.world.entity.ai.attributes.Attribute> attribute = Attributes.MINING_EFFICIENCY;
            double[] modifiedBaseValue = {attribute.value().getDefaultValue()};
            double[] baseValMul = {1};
            double[] totalValMul = {1};
            EnchantmentHelper.forEachModifier(
                nmsItemStack,
                net.minecraft.world.entity.EquipmentSlot.MAINHAND,
                (attributeHolder, attributeModifier) -> {
                    switch (attributeModifier.operation()) {
                        case ADD_VALUE -> modifiedBaseValue[0] += attributeModifier.amount();
                        case ADD_MULTIPLIED_BASE -> baseValMul[0] += attributeModifier.amount();
                        case ADD_MULTIPLIED_TOTAL -> totalValMul[0] *= 1D + attributeModifier.amount();
                    }
                }
            );
            double actualModifier = modifiedBaseValue[0] * baseValMul[0] * totalValMul[0];
            speed += (float) attribute.value().sanitizeValue(actualModifier);
        }
        return speed;
    }

    public static boolean isRandomlyTicked(CraftBlockData data) {
        return data.getState().isRandomlyTicking();
    }

    public static int minimum(CraftBlockData data, String propertyName) {
        return integerProperty(data, propertyName).getPossibleValues().stream().mapToInt(Integer::intValue).min()
            .orElseThrow();
    }

    public static int maximum(CraftBlockData data, String propertyName) {
        return integerProperty(data, propertyName).getPossibleValues().stream().mapToInt(Integer::intValue).max()
            .orElseThrow();
    }

    public static void setOccupied(CraftBlockData data, boolean occupied) {
        data.set(BedBlock.OCCUPIED, occupied);
    }

    public static boolean isCracked(CraftBlockData data) {
        return data.getState().getValue(DecoratedPotBlock.CRACKED);
    }

    public static void setCracked(CraftBlockData data, boolean cracked) {
        data.set(DecoratedPotBlock.CRACKED, cracked);
    }

    private static IntegerProperty integerProperty(CraftBlockData data, String propertyName) {
        for (Property<?> property : data.getState().getProperties()) {
            if (property.getName().equals(propertyName) && property instanceof IntegerProperty integerProperty) {
                return integerProperty;
            }
        }
        throw new IllegalStateException("Missing integer property " + propertyName);
    }
}
