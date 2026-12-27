/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.logistics;

import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModWaveScope;
import io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool;
import net.minecraft.server.MinecraftServer;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Map;
import java.util.UUID;

/** Aligns worker-thread GlobalLogisticsManager.getUnloadedLinkCount with Higher Logistics Patch's
 * LinkCoverage.missingCount so parallel panels and host queries observe identical coverage counts. */
@LoadIfMod(modid = "createhigherlogisticspatch", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(
    targets = "com.simibubi.create.content.logistics.packagerLink.GlobalLogisticsManager",
    priority = 1500,
    remap = false
)
public abstract class PrtsHlpGlobalLogisticsWorkerMixin {

    @Unique
    private static final Object prts$initLock = new Object();
    @Unique
    private static volatile boolean prts$handlesResolved;
    @Unique
    private static volatile MethodHandle prts$storageReload;
    @Unique
    private static volatile MethodHandle prts$missingCount;

    @Shadow(remap = false)
    public Map<UUID, Object> logisticsNetworks;

    @Inject(method = "getUnloadedLinkCount(Ljava/util/UUID;)I", at = @At("RETURN"), cancellable = true, remap = false)
    private void prts$includeHlpMissingOnWorker(UUID networkId, CallbackInfoReturnable<Integer> cir) {
        if (!KernelSettings.modParallel() || networkId == null) {
            return;
        }
        if (!(Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread) && !ModWaveScope.active()) {
            return;
        }
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null || server.isSameThread()) {
            return;
        }
        if (this.logisticsNetworks == null || !this.logisticsNetworks.containsKey(networkId)) {
            return;
        }
        prts$ensureHandles(this.getClass().getClassLoader());
        MethodHandle storageReload = prts$storageReload;
        MethodHandle missingCount = prts$missingCount;
        if (storageReload == null || missingCount == null) {
            return;
        }
        try {
            if (!(boolean) storageReload.invokeExact()) {
                return;
            }
            int missing = (int) missingCount.invokeExact(server, networkId);
            if (missing > cir.getReturnValueI()) {
                cir.setReturnValue(missing);
            }
        } catch (Throwable ignored) {
            // Preserve base unloaded link count on reflection failure.
        }
    }

    @Unique
    private static void prts$ensureHandles(ClassLoader loader) {
        if (prts$handlesResolved) {
            return;
        }
        synchronized (prts$initLock) {
            if (prts$handlesResolved) {
                return;
            }
            try {
                MethodHandles.Lookup lookup = MethodHandles.publicLookup();
                Class<?> cfgCls = Class.forName(
                    "io.github.nbcss.higherlogisticspatch.ServerConfig", false, loader);
                Class<?> covCls = Class.forName(
                    "io.github.nbcss.higherlogisticspatch.helper.LinkCoverage", false, loader);
                prts$storageReload = lookup.unreflect(cfgCls.getMethod("storageReload"))
                    .asType(MethodType.methodType(boolean.class));
                prts$missingCount = lookup.unreflect(
                        covCls.getMethod("missingCount", MinecraftServer.class, UUID.class))
                    .asType(MethodType.methodType(int.class, MinecraftServer.class, UUID.class));
            } catch (Throwable ignored) {
                prts$storageReload = null;
                prts$missingCount = null;
            } finally {
                prts$handlesResolved = true;
            }
        }
    }
}
