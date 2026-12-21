/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import io.izzel.arclight.common.mod.server.ArclightServer;
import net.minecraft.server.MinecraftServer;
import org.bukkit.Location;
import org.bukkit.craftbukkit.v.entity.CraftEntity;
import org.bukkit.event.player.PlayerTeleportEvent;

import java.util.concurrent.CompletableFuture;

/**
 * Loads the destination chunk, then teleports the entity on the main thread.
 */
public final class PaperTeleports {

    private PaperTeleports() {
    }

    public static CompletableFuture<Boolean> teleportAsync(
            CraftEntity entity,
            Location location,
            PlayerTeleportEvent.TeleportCause cause
    ) {
        CompletableFuture<Boolean> done = new CompletableFuture<>();
        if (entity == null || location == null || location.getWorld() == null) {
            done.complete(false);
            return done;
        }
        location.getWorld().getChunkAtAsync(location).whenComplete((chunk, error) ->
            finish(done, entity, location, cause, error));
        return done;
    }

    private static void finish(
            CompletableFuture<Boolean> done,
            CraftEntity entity,
            Location location,
            PlayerTeleportEvent.TeleportCause cause,
            Throwable error
    ) {
        Runnable complete = () -> {
            if (error != null) {
                done.completeExceptionally(error);
                return;
            }
            try {
                done.complete(entity.teleport(location, cause));
            } catch (Throwable thrown) {
                done.completeExceptionally(thrown);
            }
        };
        MinecraftServer server = ArclightServer.getMinecraftServer();
        if (server == null || server.isSameThread()) {
            complete.run();
            return;
        }
        server.execute(complete);
    }
}
