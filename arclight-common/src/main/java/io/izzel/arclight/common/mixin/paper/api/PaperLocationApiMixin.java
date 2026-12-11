/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.Location.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.Location.class, remap = false)
public abstract class PaperLocationApiMixin {

    public boolean isChunkLoaded() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isGenerated() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.Location set(double arg0, double arg1, double arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.Location add(org.bukkit.Location arg0, double arg1, double arg2, double arg3) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.Location subtract(org.bukkit.Location arg0, double arg1, double arg2, double arg3) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.Location toBlockLocation() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public long toBlockKey() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.Location toCenterLocation() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.Location toHighestLocation() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.Location toHighestLocation(org.bukkit.HeightMap arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean createExplosion(float arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean createExplosion(float arg0, boolean arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean createExplosion(float arg0, boolean arg1, boolean arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean createExplosion(org.bukkit.entity.Entity arg0, float arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean createExplosion(org.bukkit.entity.Entity arg0, float arg1, boolean arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean createExplosion(org.bukkit.entity.Entity arg0, float arg1, boolean arg2, boolean arg3) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.Collection<org.bukkit.entity.Entity> getNearbyEntities(double arg0, double arg1, double arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.Collection<org.bukkit.entity.LivingEntity> getNearbyLivingEntities(double arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.Collection<org.bukkit.entity.LivingEntity> getNearbyLivingEntities(double arg0, double arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.Collection<org.bukkit.entity.LivingEntity> getNearbyLivingEntities(
            double arg0, double arg1, double arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.Collection<org.bukkit.entity.LivingEntity> getNearbyLivingEntities(
            double arg0, java.util.function.Predicate<? super org.bukkit.entity.LivingEntity> arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.Collection<org.bukkit.entity.LivingEntity> getNearbyLivingEntities(
            double arg0, double arg1, java.util.function.Predicate<? super org.bukkit.entity.LivingEntity> arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.Collection<org.bukkit.entity.LivingEntity> getNearbyLivingEntities(
            double arg0, double arg1, double arg2, java.util.function.Predicate<? super org.bukkit.entity.LivingEntity> arg3) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.Collection<org.bukkit.entity.Player> getNearbyPlayers(double arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.Collection<org.bukkit.entity.Player> getNearbyPlayers(double arg0, double arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.Collection<org.bukkit.entity.Player> getNearbyPlayers(double arg0, double arg1, double arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.Collection<org.bukkit.entity.Player> getNearbyPlayers(
            double arg0, java.util.function.Predicate<? super org.bukkit.entity.Player> arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.Collection<org.bukkit.entity.Player> getNearbyPlayers(
            double arg0, double arg1, java.util.function.Predicate<? super org.bukkit.entity.Player> arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.Collection<org.bukkit.entity.Player> getNearbyPlayers(
            double arg0, double arg1, double arg2, java.util.function.Predicate<? super org.bukkit.entity.Player> arg3) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public <T extends org.bukkit.entity.Entity> java.util.Collection<T> getNearbyEntitiesByType(
            java.lang.Class<? extends T> arg0, double arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public <T extends org.bukkit.entity.Entity> java.util.Collection<T> getNearbyEntitiesByType(
            java.lang.Class<? extends T> arg0, double arg1, double arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public <T extends org.bukkit.entity.Entity> java.util.Collection<T> getNearbyEntitiesByType(
            java.lang.Class<? extends T> arg0, double arg1, double arg2, double arg3) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public <T extends org.bukkit.entity.Entity> java.util.Collection<T> getNearbyEntitiesByType(
            java.lang.Class<? extends T> arg0, double arg1, java.util.function.Predicate<? super T> arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public <T extends org.bukkit.entity.Entity> java.util.Collection<T> getNearbyEntitiesByType(
            java.lang.Class<? extends T> arg0, double arg1, double arg2, java.util.function.Predicate<? super T> arg3) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public <T extends org.bukkit.entity.Entity> java.util.Collection<T> getNearbyEntitiesByType(
            java.lang.Class<? extends org.bukkit.entity.Entity> arg0, double arg1, double arg2, double arg3, java.util.function.Predicate<? super T> arg4) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public double x() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public double y() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public double z() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isFinite() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.Location toLocation(org.bukkit.World arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
