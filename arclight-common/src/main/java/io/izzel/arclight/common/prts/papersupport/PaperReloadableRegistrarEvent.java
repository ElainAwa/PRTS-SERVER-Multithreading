/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import io.papermc.paper.plugin.lifecycle.event.LifecycleEventOwner;
import io.papermc.paper.plugin.lifecycle.event.registrar.Registrar;
import io.papermc.paper.plugin.lifecycle.event.registrar.ReloadableRegistrarEvent;

final class PaperReloadableRegistrarEvent<R extends Registrar> implements ReloadableRegistrarEvent<R> {

    private final R registrar;
    private final Class<? extends LifecycleEventOwner> ownerClass;
    private final Cause cause;

    PaperReloadableRegistrarEvent(R registrar, Class<? extends LifecycleEventOwner> ownerClass, Cause cause) {
        this.registrar = registrar;
        this.ownerClass = ownerClass;
        this.cause = cause;
    }

    @Override
    public R registrar() {
        return this.registrar;
    }

    @Override
    public Cause cause() {
        return this.cause;
    }

    void setOwner(LifecycleEventOwner owner) {
        if (this.registrar instanceof PaperBrigadierCommands commands) {
            commands.setCurrentOwner(owner != null && this.ownerClass.isInstance(owner) ? owner : null);
        }
    }
}
