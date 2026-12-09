/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.net;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.brigadier.ParseResults;
import io.izzel.arclight.common.prts.kernel.domain.player.PlayerCommandReloadRuntime;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import org.spongepowered.asm.mixin.Mixin;

/** Pins server command dispatches to the active ReloadVersionCoordinator epoch and records honest
 * permission/execution outcomes through CommandExecutionContract without altering command syntax. */
@Mixin(Commands.class)
public abstract class PrtsCommandsContractMixin {

    @WrapMethod(method = "performCommand(Lcom/mojang/brigadier/ParseResults;Ljava/lang/String;)V")
    private void prts$trackCommandContract(ParseResults<CommandSourceStack> parseResults,
                                           String command, Operation<Void> original) {
        boolean permitted = parseResults != null && parseResults.getExceptions().isEmpty()
            && !parseResults.getContext().getNodes().isEmpty();
        PlayerCommandReloadRuntime.CommandFlight flight =
            PlayerCommandReloadRuntime.beginCommand(command, permitted);
        if (flight == null) {
            original.call(parseResults, command);
            return;
        }
        boolean succeeded = false;
        try {
            original.call(parseResults, command);
            succeeded = permitted;
        } finally {
            PlayerCommandReloadRuntime.endCommand(flight, succeeded);
        }
    }
}
