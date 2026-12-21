/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import io.papermc.paper.plugin.bootstrap.BootstrapContext;
import io.papermc.paper.plugin.lifecycle.event.registrar.ReloadableRegistrarEvent;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEventType;
import io.papermc.paper.plugin.lifecycle.event.types.TagEventTypeProvider;
import io.papermc.paper.registry.RegistryKey;
import io.papermc.paper.tag.PostFlattenTagRegistrar;
import io.papermc.paper.tag.PreFlattenTagRegistrar;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

// Tag events belong to bootstrap. Types still have to exist so LifecycleEvents can finish class init.
final class PaperTagEventTypeProvider implements TagEventTypeProvider {

    private final Map<RegistryKey<?>, LifecycleEventType.Prioritizable<BootstrapContext, ?>> preFlatten =
            new ConcurrentHashMap<>();
    private final Map<RegistryKey<?>, LifecycleEventType.Prioritizable<BootstrapContext, ?>> postFlatten =
            new ConcurrentHashMap<>();

    @Override
    @SuppressWarnings("unchecked")
    public <T> LifecycleEventType.Prioritizable<BootstrapContext, ReloadableRegistrarEvent<PreFlattenTagRegistrar<T>>>
            preFlatten(RegistryKey<T> registryKey) {
        return (LifecycleEventType.Prioritizable<BootstrapContext, ReloadableRegistrarEvent<PreFlattenTagRegistrar<T>>>)
                this.preFlatten.computeIfAbsent(registryKey, key -> {
                    var type = new PaperPrioritizedLifecycleEventType<
                            BootstrapContext,
                            ReloadableRegistrarEvent<PreFlattenTagRegistrar<T>>
                            >("tags/pre_flatten", BootstrapContext.class);
                    PaperLifecycleEventRunner.INSTANCE.add(type);
                    return type;
                });
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T> LifecycleEventType.Prioritizable<BootstrapContext, ReloadableRegistrarEvent<PostFlattenTagRegistrar<T>>>
            postFlatten(RegistryKey<T> registryKey) {
        return (LifecycleEventType.Prioritizable<BootstrapContext,
                ReloadableRegistrarEvent<PostFlattenTagRegistrar<T>>>)
                (LifecycleEventType.Prioritizable<?, ?>) this.postFlatten.computeIfAbsent(registryKey, key -> {
                    var created = new PaperPrioritizedLifecycleEventType<
                            BootstrapContext,
                            ReloadableRegistrarEvent<PostFlattenTagRegistrar<T>>
                            >("tags/post_flatten", BootstrapContext.class);
                    PaperLifecycleEventRunner.INSTANCE.add(created);
                    return created;
                });
    }
}
