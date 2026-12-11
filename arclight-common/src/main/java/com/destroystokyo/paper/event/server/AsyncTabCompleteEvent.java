/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.event.server;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class AsyncTabCompleteEvent extends org.bukkit.event.Event implements org.bukkit.event.Cancellable {

    public AsyncTabCompleteEvent(org.bukkit.command.CommandSender arg0, java.lang.String arg1, boolean arg2, org.bukkit.Location arg3) {
        super();
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public AsyncTabCompleteEvent(org.bukkit.command.CommandSender arg0, java.util.List<java.lang.String> arg1, java.lang.String arg2, boolean arg3, org.bukkit.Location arg4) {
        super();
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.command.CommandSender getSender() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.List<java.lang.String> getCompletions() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setCompletions(java.util.List<java.lang.String> arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.List<com.destroystokyo.paper.event.server.AsyncTabCompleteEvent.Completion> completions() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void completions(java.util.List<com.destroystokyo.paper.event.server.AsyncTabCompleteEvent.Completion> arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.lang.String getBuffer() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isCommand() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.Location getLocation() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isHandled() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setHandled(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isCancelled() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setCancelled(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    private static final org.bukkit.event.HandlerList HANDLERS = new org.bukkit.event.HandlerList();

    public org.bukkit.event.HandlerList getHandlers() {
        return HANDLERS;
    }

    public static org.bukkit.event.HandlerList getHandlerList() {
        return HANDLERS;
    }

    static final class CompletionImpl implements com.destroystokyo.paper.event.server.AsyncTabCompleteEvent.Completion {

        CompletionImpl(java.lang.String arg0, net.kyori.adventure.text.Component arg1) {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public java.lang.String suggestion() {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public net.kyori.adventure.text.Component tooltip() {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public boolean equals(java.lang.Object arg0) {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public int hashCode() {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public java.lang.String toString() {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }
    }

    public interface Completion extends net.kyori.examination.Examinable {

        public java.lang.String suggestion();

        public net.kyori.adventure.text.Component tooltip();

        public default java.util.stream.Stream<? extends net.kyori.examination.ExaminableProperty> examinableProperties() {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public static com.destroystokyo.paper.event.server.AsyncTabCompleteEvent.Completion completion(java.lang.String arg0) {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public static com.destroystokyo.paper.event.server.AsyncTabCompleteEvent.Completion completion(java.lang.String arg0, net.kyori.adventure.text.Component arg1) {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }
    }
}
