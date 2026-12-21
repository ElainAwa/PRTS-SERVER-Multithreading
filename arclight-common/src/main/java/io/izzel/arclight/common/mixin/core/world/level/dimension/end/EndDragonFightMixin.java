/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.core.world.level.dimension.end;

import io.izzel.arclight.common.bridge.core.world.level.dimension.end.EndDragonFightBridge;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.level.dimension.end.EndDragonFight;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import java.util.List;

@Mixin(EndDragonFight.class)
public abstract class EndDragonFightMixin implements EndDragonFightBridge {

    @Shadow
    @Final
    private static int GATEWAY_COUNT;

    @Shadow
    @Final
    private ObjectArrayList<Integer> gateways;

    @Shadow
    private List<EndCrystal> respawnCrystals;

    @Shadow
    @Final
    private ServerLevel level;

    @Shadow
    private void spawnNewGateway() {
        throw new AssertionError();
    }

    @Shadow
    private void spawnNewGateway(BlockPos pos) {
        throw new AssertionError();
    }

    @Override
    public int bridge$getGatewayCount() {
        return GATEWAY_COUNT;
    }

    @Override
    public int bridge$getRemainingGateways() {
        return this.gateways.size();
    }

    @Override
    public boolean bridge$spawnNewGatewayIfPossible() {
        if (this.gateways.isEmpty()) {
            return false;
        }
        this.spawnNewGateway();
        return true;
    }

    @Override
    public void bridge$spawnNewGateway(BlockPos pos) {
        this.spawnNewGateway(pos);
    }

    @Override
    public List<EndCrystal> bridge$getRespawnCrystals() {
        return this.respawnCrystals;
    }

    @Override
    public ServerLevel bridge$getLevel() {
        return this.level;
    }
}
