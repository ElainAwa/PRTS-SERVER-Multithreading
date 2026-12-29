/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.kinetics;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModWaveScope;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

import java.lang.reflect.Field;

/** Defers WindmillBearingBlockEntity reassembly ticks atomically on parallel workers so superclass
 * disassembly and subclass queuedReassembly checks never split across worker and host threads. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.content.contraptions.bearing.WindmillBearingBlockEntity", remap = false)
public abstract class PrtsCreateWindmillBearingDeferMixin extends BlockEntity {

    @Unique
    private static volatile Field prts$assembleNextTickField;

    @Unique
    private static volatile boolean prts$assembleNextTickResolved;

    @Shadow(remap = false)
    protected boolean queuedReassembly;

    protected PrtsCreateWindmillBearingDeferMixin(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    @Unique
    private boolean prts$readAssembleNextTick() {
        Field f = prts$assembleNextTickField;
        if (f == null && !prts$assembleNextTickResolved) {
            Class<?> c = this.getClass();
            while (c != null && c != Object.class) {
                try {
                    Field found = c.getDeclaredField("assembleNextTick");
                    found.setAccessible(true);
                    f = found;
                    prts$assembleNextTickField = found;
                    break;
                } catch (NoSuchFieldException ignored) {
                    c = c.getSuperclass();
                } catch (Throwable ignored) {
                    break;
                }
            }
            prts$assembleNextTickResolved = true;
        }
        if (f == null) {
            return true;
        }
        try {
            return f.getBoolean(this);
        } catch (Throwable ignored) {
            return true;
        }
    }

    @WrapMethod(method = "tick()V", remap = false)
    private void prts$deferWindmillReassemblyTick(Operation<Void> original) {
        if ((this.queuedReassembly || this.prts$readAssembleNextTick())
                && ModWaveScope.active() && this.level != null && !this.level.isClientSide) {
            ModWaveScope.deferWorldSyncOnActiveWorkerScope(() -> {
                if (!this.isRemoved() && this.level != null && !this.level.isClientSide) {
                    original.call();
                }
            });
            return;
        }
        original.call();
    }

    @WrapMethod(method = "disassembleForMovement()V", remap = false)
    private void prts$deferDisassembleForMovement(Operation<Void> original) {
        if (ModWaveScope.active() && this.level != null && !this.level.isClientSide) {
            ModWaveScope.deferWorldSyncOnActiveWorkerScope(() -> {
                if (!this.isRemoved() && this.level != null && !this.level.isClientSide) {
                    original.call();
                }
            });
            return;
        }
        original.call();
    }
}
