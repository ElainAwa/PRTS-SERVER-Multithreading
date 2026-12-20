package io.izzel.arclight.common.mixin.core.world.level.block.entity;

import io.izzel.arclight.common.bridge.core.world.level.block.SculkSpreaderBridge;
import io.izzel.arclight.common.bridge.core.tileentity.SculkCatalystListenerBridge;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.SculkSpreader;
import net.minecraft.world.level.block.entity.SculkCatalystBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(SculkCatalystBlockEntity.CatalystListener.class)
public class SculkCatalystBlockEntity_CatalystListenerMixin implements SculkCatalystListenerBridge {

    @Shadow @Final SculkSpreader sculkSpreader;

    @Shadow
    private void bloom(ServerLevel level, BlockPos pos, BlockState state, RandomSource random) {
        throw new AssertionError();
    }

    @Override
    public void bridge$setLevel(Level level) {
        ((SculkSpreaderBridge) this.sculkSpreader).bridge$setLevel(level);
    }

    @Override
    public void bridge$bloom(ServerLevel level, BlockPos pos, BlockState state, RandomSource random) {
        this.bloom(level, pos, state, random);
    }
}
