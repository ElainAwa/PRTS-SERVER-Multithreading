package io.izzel.arclight.common.mixin.core;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.api.ArclightVersion;
import io.izzel.arclight.common.mod.server.ArclightServer;
import net.minecraft.CrashReport;
import net.minecraft.CrashReportCategory;
import net.minecraft.SystemReport;
import org.bukkit.craftbukkit.v.CraftCrashReport;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(CrashReport.class)
public class CrashReportMixin {

    @Shadow @Final private SystemReport systemReport;
    @Shadow @Final private Throwable exception;
    @Shadow private boolean trackingStackTrace;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void arclight$additional(String string, Throwable throwable, CallbackInfo ci) {
        this.systemReport.setDetail("PRTS Release", ArclightVersion.current()::getReleaseName);
        if (ArclightServer.isInitialized()) {
            this.systemReport.setDetail("PRTS", new CraftCrashReport());
        } else {
            this.systemReport.setDetail("Arclight", "The crash happens before the server initialization.");
        }
    }

    @Inject(method = "forThrowable(Ljava/lang/Throwable;Ljava/lang/String;)Lnet/minecraft/CrashReport;",
        at = @At("RETURN"), cancellable = true)
    private static void prts$neverReturnNullReport(Throwable cause, String description,
                                                   CallbackInfoReturnable<CrashReport> cir) {
        if (cir.getReturnValue() == null) {
            cir.setReturnValue(new CrashReport(
                description != null ? description : "Unknown crash",
                cause != null ? cause : new IllegalStateException("Null crash cause")));
        }
    }

    @Inject(method = "addCategory(Ljava/lang/String;I)Lnet/minecraft/CrashReportCategory;", at = @At("HEAD"))
    private void prts$guardAddCategoryStackTracking(String categoryName, int stacktraceLength,
                                                    CallbackInfoReturnable<CrashReportCategory> cir) {
        if (this.trackingStackTrace) {
            Throwable ex = this.exception;
            if (ex == null) {
                this.trackingStackTrace = false;
                return;
            }
            StackTraceElement[] trace = ex.getStackTrace();
            if (trace == null || trace.length == 0) {
                this.trackingStackTrace = false;
            }
        }
    }

    @WrapOperation(method = "addCategory(Ljava/lang/String;I)Lnet/minecraft/CrashReportCategory;",
        at = @At(value = "INVOKE",
            target = "Lnet/minecraft/CrashReportCategory;validateStackTrace(Ljava/lang/StackTraceElement;Ljava/lang/StackTraceElement;)Z"))
    private boolean prts$guardValidateStackTrace(CrashReportCategory category,
                                                 StackTraceElement s1,
                                                 StackTraceElement s2,
                                                 Operation<Boolean> original) {
        try {
            return original.call(category, s1, s2);
        } catch (Throwable ignored) {
            return false;
        }
    }
}
