package io.izzel.arclight.common.mixin.core.server.level;

import io.izzel.arclight.common.bridge.core.server.MinecraftServerBridge;
import io.izzel.arclight.common.bridge.core.server.level.ChunkMapBridge;
import io.izzel.arclight.common.bridge.core.world.server.ServerChunkCacheBridge;
import io.izzel.arclight.common.mod.server.ArclightServer;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.util.thread.BlockableEventLoop;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(targets = "net.minecraft.server.level.ServerChunkCache$MainThreadExecutor")
public abstract class ServerChunkCache_MainThreadExecutorMixin extends BlockableEventLoop<Runnable> {

    // @formatter:off
    @Shadow(aliases = {"this$0", "f_8491_", "field_18810"}, remap = false) @Final private ServerChunkCache outer;
    // @formatter:on

    protected ServerChunkCache_MainThreadExecutorMixin(String nameIn) {
        super(nameIn);
    }

    /**
     * @author IzzelAliz
     * @reason
     */
    @Overwrite
    public boolean pollTask() {
        try {
            if (((ServerChunkCacheBridge) outer).bridge$tickDistanceManager()) {
                return true;
            } else {
                ((ServerChunkCacheBridge) outer).bridge$getLightManager().tryScheduleUpdate();
                return super.pollTask();
            }
        } finally {
            if (ArclightServer.isPrimaryThread()) {
                ((ChunkMapBridge) outer.chunkMap).bridge$getCallbackExecutor().run();
                io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerReadDemand.service();
                io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerHostEventDispatch.service();
                ((MinecraftServerBridge) ArclightServer.getMinecraftServer()).bridge$drainQueuedTasks();
            } else {
                io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerReadDemand.serviceFor(outer);
            }
        }
    }
}
