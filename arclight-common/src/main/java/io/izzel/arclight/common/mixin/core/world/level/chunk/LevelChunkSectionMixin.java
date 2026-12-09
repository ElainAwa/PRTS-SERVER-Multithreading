package io.izzel.arclight.common.mixin.core.world.level.chunk;

import io.izzel.arclight.common.bridge.core.world.level.chunk.LevelChunkSectionBridge;
import io.izzel.arclight.common.prts.support.PrtsWorldWriteTaps;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.PalettedContainerRO;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LevelChunkSection.class)
public class LevelChunkSectionMixin implements LevelChunkSectionBridge {

    @Shadow private PalettedContainerRO<Holder<Biome>> biomes;

    // The section's state replacement count. The setter returns the previous state, so a different
    // returned reference is the actual replacement; the counter is advanced after that call only
    // then and only under the section monitor. The advance is not atomic with the palette swap, so
    // this is a source reading, not a seqlock: a reader may compare it only while it also holds the
    // section resource exclusion across the whole setter, and must bind the section object identity
    // because a replaced section restarts at zero. On overflow it saturates at Long.MAX_VALUE, which
    // a consumer must reject rather than treat as a usable revision.
    @Unique private volatile long arclight$stateRevision;

    public void setBiome(int i, int j, int k, Holder<net.minecraft.world.level.biome.Biome> biome) {
        ((PalettedContainer<Holder<Biome>>) this.biomes).set(i, j, k, biome);
    }

    @Override
    public void bridge$setBiome(int x, int y, int z, Holder<Biome> biome) {
        this.setBiome(x, y, z, biome);
    }

    @Inject(method = "setBlockState(IIILnet/minecraft/world/level/block/state/BlockState;Z)Lnet/minecraft/world/level/block/state/BlockState;", at = @At("RETURN"))
    private void arclight$noticeStateReplacement(int x, int y, int z, BlockState state,
                                                 boolean useLocks,
                                                 CallbackInfoReturnable<BlockState> cir) {
        BlockState previous = cir.getReturnValue();
        if (previous != null && previous != state) {
            long updated;
            synchronized (this) {
                if (this.arclight$stateRevision != Long.MAX_VALUE) {
                    this.arclight$stateRevision++;
                }
                updated = this.arclight$stateRevision;
            }
            if (PrtsWorldWriteTaps.installed()) {
                PrtsWorldWriteTaps.noteDirectSectionMutation(this, updated);
            }
        }
    }

    @Override
    public long bridge$stateRevision() {
        return this.arclight$stateRevision;
    }
}
