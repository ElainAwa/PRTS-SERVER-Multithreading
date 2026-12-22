/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.owner;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.neoforged.neoforge.attachment.AttachmentHolder;
import net.neoforged.neoforge.attachment.AttachmentType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Replaces NeoForge's unsynchronized lazy IdentityHashMap in AttachmentHolder with a
 * double-checked ConcurrentHashMap. Keeps hot attachment reads lock-free while synchronizing
 * cold lazy creation so default suppliers and syncData run at most once across parallel waves. */
@Mixin(value = AttachmentHolder.class, remap = false)
public abstract class PrtsAttachmentHolderMixin {

    @Shadow
    Map<AttachmentType<?>, Object> attachments;

    @WrapMethod(method = "getAttachmentMap", remap = false)
    private Map<AttachmentType<?>, Object> prts$concurrentAttachmentMap(
            Operation<Map<AttachmentType<?>, Object>> original) {
        Map<AttachmentType<?>, Object> map = this.attachments;
        if (map != null) {
            return map;
        }
        synchronized (this) {
            map = this.attachments;
            if (map == null) {
                map = new ConcurrentHashMap<>(4);
                this.attachments = map;
            }
            return map;
        }
    }

    @WrapMethod(method = "getData", remap = false)
    private <T> T prts$threadSafeGetData(AttachmentType<T> type, Operation<T> original) {
        Map<AttachmentType<?>, Object> map = this.attachments;
        if (map != null && type != null) {
            @SuppressWarnings("unchecked")
            T existing = (T) map.get(type);
            if (existing != null) {
                return existing;
            }
        }
        synchronized (this) {
            return original.call(type);
        }
    }
}
