/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.logistics;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModWaveScope;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;

import java.lang.reflect.Field;

/** Defers off-thread wireless redstone link callbacks into Create: Factory Controller virtual
 * links back to the host thread so worker ticks never mutate host-owned controller graphs directly. */
@LoadIfMod(modid = "createfactorycontroller", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(
    targets = "io.github.nbcss.createfactorycontroller.content.component.VirtualRedstoneLinkBehaviour",
    remap = false
)
public abstract class PrtsCfcVirtualRedstoneLinkWorkerMixin {

    @Unique
    private static final Object prts$initLock = new Object();
    @Unique
    private static volatile boolean prts$controllerFieldResolved;
    @Unique
    private static volatile Field prts$controllerField;

    @WrapMethod(method = "setReceivedStrength(I)V", remap = false)
    private void prts$deferOffThreadRedstoneStrength(int strength, Operation<Void> original) {
        if (!KernelSettings.modParallel()) {
            original.call(strength);
            return;
        }
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server != null && !server.isSameThread()) {
            ModWaveScope scope = ModWaveScope.current();
            if (scope != null) {
                scope.deferWorldSyncAction(() -> prts$applyStrengthIfAlive(strength, original));
            } else {
                server.execute(() -> prts$applyStrengthIfAlive(strength, original));
            }
            return;
        }
        original.call(strength);
    }

    @Unique
    private void prts$applyStrengthIfAlive(int strength, Operation<Void> original) {
        Object ctrl = prts$readController();
        if (ctrl instanceof BlockEntity be && be.isRemoved()) {
            return;
        }
        original.call(strength);
    }

    @Unique
    private Object prts$readController() {
        prts$ensureControllerField(this.getClass());
        Field f = prts$controllerField;
        if (f == null) {
            return null;
        }
        try {
            return f.get(this);
        } catch (IllegalAccessException ignored) {
            return null;
        }
    }

    @Unique
    private static void prts$ensureControllerField(Class<?> cls) {
        if (prts$controllerFieldResolved) {
            return;
        }
        synchronized (prts$initLock) {
            if (prts$controllerFieldResolved) {
                return;
            }
            try {
                Class<?> cur = cls;
                while (cur != null && cur != Object.class) {
                    try {
                        Field f = cur.getDeclaredField("controller");
                        f.setAccessible(true);
                        prts$controllerField = f;
                        break;
                    } catch (NoSuchFieldException ignored) {
                        cur = cur.getSuperclass();
                    }
                }
            } catch (Throwable ignored) {
                prts$controllerField = null;
            } finally {
                prts$controllerFieldResolved = true;
            }
        }
    }
}
