/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import io.izzel.arclight.common.bridge.core.commands.CommandSourceStackBridge;
import io.izzel.arclight.common.bridge.core.entity.EntityBridge;
import io.izzel.arclight.common.bridge.core.world.level.WorldBridge;
import io.izzel.arclight.common.mod.server.ArclightServer;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import org.bukkit.Location;
import org.bukkit.command.CommandSender;
import org.bukkit.craftbukkit.v.entity.CraftEntity;
import org.bukkit.craftbukkit.v.entity.CraftPlayer;
import org.bukkit.entity.Entity;

final class PaperBrigadierCommandSource implements CommandSourceStack {

    private final CommandSender sender;
    private final Entity executor;
    private final Location location;
    private final net.minecraft.commands.CommandSourceStack handle;

    PaperBrigadierCommandSource(CommandSender sender) {
        this.sender = sender;
        this.executor = sender instanceof Entity entity ? entity : null;
        this.location = locationOf(sender);
        this.handle = vanillaSource(sender);
    }

    net.minecraft.commands.CommandSourceStack handle() {
        return this.handle;
    }

    @Override
    public Location getLocation() {
        return this.location.clone();
    }

    @Override
    public CommandSender getSender() {
        return this.sender;
    }

    @Override
    public Entity getExecutor() {
        return this.executor;
    }

    static net.minecraft.commands.CommandSourceStack vanilla(CommandSourceStack source) {
        if (source instanceof PaperBrigadierCommandSource paper) {
            return paper.handle;
        }
        return vanillaSource(source.getSender());
    }

    private static Location locationOf(CommandSender sender) {
        if (sender instanceof Entity entity) {
            return entity.getLocation();
        }
        MinecraftServer server = ArclightServer.getMinecraftServer();
        if (server != null) {
            Vec3 pos = server.createCommandSourceStack().getPosition();
            return new Location(
                    ((WorldBridge) server.overworld()).bridge$getWorld(),
                    pos.x,
                    pos.y,
                    pos.z
            );
        }
        return new Location(null, 0, 0, 0);
    }

    private static net.minecraft.commands.CommandSourceStack vanillaSource(CommandSender sender) {
        MinecraftServer server = ArclightServer.getMinecraftServer();
        if (sender instanceof CraftPlayer player) {
            return player.getHandle().createCommandSourceStack();
        }
        if (sender instanceof CraftEntity entity) {
            net.minecraft.world.entity.Entity handle = entity.getHandle();
            if (handle instanceof ServerPlayer player) {
                return player.createCommandSourceStack();
            }
            if (server != null) {
                return server.createCommandSourceStack().withEntity(handle);
            }
        }
        if (server != null) {
            return server.createCommandSourceStack();
        }
        throw new IllegalStateException("Command source is not available before the server starts");
    }

    static CommandSender bukkitSender(net.minecraft.commands.CommandSourceStack source) {
        CommandSender sender = ((CommandSourceStackBridge) source).bridge$getBukkitSender();
        if (sender != null) {
            return sender;
        }
        if (source.getEntity() != null) {
            return ((EntityBridge) source.getEntity()).bridge$getBukkitEntity();
        }
        return null;
    }

    static Location bukkitLocation(net.minecraft.commands.CommandSourceStack source) {
        Vec3 pos = source.getPosition();
        Vec2 rot = source.getRotation();
        return new Location(
                ((WorldBridge) source.getLevel()).bridge$getWorld(),
                pos.x,
                pos.y,
                pos.z,
                rot.y,
                rot.x
        );
    }
}
