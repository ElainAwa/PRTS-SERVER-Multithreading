package io.izzel.arclight.common.mixin.core.server;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import io.izzel.arclight.common.bridge.core.advancements.AdvancementHolderBridge;
import io.izzel.arclight.common.bridge.core.entity.EntityBridge;
import io.izzel.arclight.common.prts.kernel.domain.player.PlayerAdvancementsPreloader;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.server.PlayerAdvancements;
import net.minecraft.server.ServerAdvancementManager;
import net.minecraft.server.level.ServerPlayer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.io.BufferedReader;
import java.io.StringReader;
import java.nio.charset.Charset;
import java.nio.file.Path;

@Mixin(PlayerAdvancements.class)
public class PlayerAdvancementsMixin {

    @Shadow private ServerPlayer player;
    @Shadow @Final private Path playerSavePath;
    @Unique private Object prts$preloadedData;

    @Inject(method = "load", at = @At("HEAD"))
    private void prts$claimPreloadedAdvancements(ServerAdvancementManager manager, CallbackInfo ci) {
        this.prts$preloadedData = PlayerAdvancementsPreloader.takeIfValid(this.playerSavePath);
    }

    @Inject(method = "load", at = @At("RETURN"))
    private void prts$clearPreloadedAdvancements(ServerAdvancementManager manager, CallbackInfo ci) {
        this.prts$preloadedData = null;
    }

    @WrapOperation(method = "load",
        at = @At(value = "INVOKE", target = "Ljava/nio/file/Files;newBufferedReader(Ljava/nio/file/Path;Ljava/nio/charset/Charset;)Ljava/io/BufferedReader;"))
    private BufferedReader prts$skipDiskReadWhenPreloaded(Path path, Charset cs,
                                                          Operation<BufferedReader> original) {
        if (this.prts$preloadedData != null) {
            return new BufferedReader(new StringReader("{}"));
        }
        return original.call(path, cs);
    }

    @WrapOperation(method = "load",
        at = @At(value = "INVOKE", target = "Lcom/mojang/serialization/Codec;parse(Lcom/mojang/serialization/DynamicOps;Ljava/lang/Object;)Lcom/mojang/serialization/DataResult;"))
    private DataResult<Object> prts$reusePreloadedDecode(Codec<Object> codec, DynamicOps<Object> ops,
                                                         Object input,
                                                         Operation<DataResult<Object>> original) {
        Object preloaded = this.prts$preloadedData;
        if (preloaded != null) {
            return DataResult.success(preloaded);
        }
        return original.call(codec, ops, input);
    }

    @Inject(method = "award",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/advancements/AdvancementRewards;grant(Lnet/minecraft/server/level/ServerPlayer;)V"))
    public void arclight$callEvent(AdvancementHolder advancementHolder, String criterionKey, CallbackInfoReturnable<Boolean> cir) {
        Bukkit.getPluginManager().callEvent(new org.bukkit.event.player.PlayerAdvancementDoneEvent((Player) this.player.bridge$getBukkitEntity(), ((AdvancementHolderBridge) (Object) advancementHolder).bridge$getBukkit()));
    }
}
