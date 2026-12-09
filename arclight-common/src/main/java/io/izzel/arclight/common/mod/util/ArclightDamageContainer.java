package io.izzel.arclight.common.mod.util;

import io.izzel.arclight.common.bridge.bukkit.EntityDamageEventBridge;
import org.bukkit.event.entity.EntityDamageEvent;

public class ArclightDamageContainer {
    private final EntityDamageEvent bukkit;
    private final float entryDamage;
    private boolean entryStage = true;
    private float currentDamage;

    /**
     * @param bukkit the dispatched event
     * @param entryDamage the damage the host passed into the event; the first stage's vanilla
     *     result was computed from this value, while later stages consume the running damage this
     *     container returns
     */
    public ArclightDamageContainer(EntityDamageEvent bukkit, double entryDamage) {
        this.bukkit = bukkit;
        this.entryDamage = (float) entryDamage;
        setCurrentDamage(bukkit.getDamage());
    }

    public EntityDamageEvent getBukkit() {
        return bukkit;
    }

    public float getCurrentDamage() {
        return currentDamage;
    }

    public void setCurrentDamage(double currentDamage) {
        this.currentDamage = (float) currentDamage;
    }

    public void applyOffset(double offset) {
        this.currentDamage += (float) offset;
        // Why don't we try to be branchless
        // currentDamage = (currentDamage + Float.intBitsToFloat(Float.floatToIntBits(currentDamage) & Integer.MAX_VALUE)) / 2;
        if (currentDamage < 0) {
            currentDamage = 0.0F;
        }
    }

    public float calculateStage(EntityDamageEvent.DamageModifier stage, float original) {
        final EntityDamageEventBridge bridge = (EntityDamageEventBridge) getBukkit();
        double before = getCurrentDamage();
        // The first stage's vanilla result was produced from the pre-event damage, before this
        // container's running value existed; comparing it against the running value would read a
        // plugin base change as a modded stage and restore the old damage. Later stages consume
        // this container's return value, so the running value is their real input.
        double comparedInput = entryStage ? entryDamage : before;
        entryStage = false;
        if (bridge.arclight$applicable(stage) && bridge.arclight$isStillOriginal(stage, comparedInput, original)) {
            // If not applicable then it won't be overridden.
            // If the offset fits vanilla result, override damage using Bukkit value
            applyOffset(getBukkit().getDamage(stage));
        } else {
            // Or else, we have to use Modded / Vanilla result. Add the stage offset the host
            // computed, not the absolute host value: the first stage's offset is relative to the
            // pre-event damage, and adopting its absolute value would undo a plugin base change.
            applyOffset(original - comparedInput);
        }
        return getCurrentDamage();
    }
}
