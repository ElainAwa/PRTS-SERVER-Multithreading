package io.izzel.arclight.neoforge.mixin.core.server.level;

import io.izzel.arclight.common.bridge.core.server.level.DistanceManagerBridge;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.server.level.DistanceManager;
import net.minecraft.server.level.Ticket;
import net.minecraft.util.SortedArraySet;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(DistanceManager.class)
public abstract class DistanceManagerMixin_NeoForge implements DistanceManagerBridge {

    // @formatter:off
    @Shadow(remap = false) @Final private Long2ObjectOpenHashMap<SortedArraySet<Ticket<?>>> forcedTickets;
    // @formatter:on

    @Override
    public boolean bridge$platform$isTicketForceTick(Ticket<?> ticket) {
        return ticket.isForceTicks();
    }

    @Override
    public void bridge$forge$addForcedTicket(long chunkPosIn, Ticket<?> ticketIn) {
        SortedArraySet<Ticket<?>> tickets = this.forcedTickets.computeIfAbsent(chunkPosIn, e -> SortedArraySet.create(4));
        tickets.addOrGet(ticketIn);
    }

    @Override
    public void bridge$forge$removeForcedTicket(long chunkPosIn, Ticket<?> ticketIn) {
        SortedArraySet<Ticket<?>> tickets = this.forcedTickets.get(chunkPosIn);
        if (tickets != null) {
            tickets.remove(ticketIn);
        }
    }

    // Skip Long2ObjectOpenHashMap probe when no forced chunk tickets exist in this dimension.
    @Inject(method = "shouldForceTicks", remap = false, at = @At("HEAD"), cancellable = true)
    private void prts$fastEmptyForcedTicks(long chunkPos, CallbackInfoReturnable<Boolean> cir) {
        if (this.forcedTickets.isEmpty()) {
            cir.setReturnValue(false);
        }
    }
}
