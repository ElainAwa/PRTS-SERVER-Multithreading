/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.modsupport.sable;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import io.izzel.arclight.common.prts.support.PrtsSableLocks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

import java.util.List;

/**
 * Runs the rope calls under the same native lock as the physics pipeline: the server thread
 * creates, reads and removes ropes while the physics thread is inside the same library.
 */
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@LoadIfMod(modid = "sable", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "dev.ryanhcode.sable.physics.impl.rapier.rope.RapierRopeHandle", remap = false)
public abstract class PrtsSableRopeMixin {

    @WrapMethod(method = "readPose", remap = false)
    private void prts$serializeReadPose(List<?> out, Operation<Void> original) {
        if (!PrtsSableLocks.NativeCalls.enabled()) {
            original.call(out);
            return;
        }
        PrtsSableLocks.NativeCalls.lock();
        try {
            PrtsSableLocks.NativeCalls.noteSerializedCall();
            original.call(out);
        } finally {
            PrtsSableLocks.NativeCalls.unlock();
        }
    }

    @WrapMethod(method = "remove", remap = false)
    private void prts$serializeRemove(Operation<Void> original) {
        if (!PrtsSableLocks.NativeCalls.enabled()) {
            original.call();
            return;
        }
        PrtsSableLocks.NativeCalls.lock();
        try {
            PrtsSableLocks.NativeCalls.noteSerializedCall();
            original.call();
        } finally {
            PrtsSableLocks.NativeCalls.unlock();
        }
    }
}
