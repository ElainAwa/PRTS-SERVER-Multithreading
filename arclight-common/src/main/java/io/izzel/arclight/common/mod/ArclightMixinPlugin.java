package io.izzel.arclight.common.mod;

import io.izzel.arclight.common.mod.mixins.*;
import io.izzel.arclight.mixin.MixinTools;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

public class ArclightMixinPlugin implements IMixinConfigPlugin {

    private final List<MixinProcessor> preProcessors = List.of(
    );

    private final List<MixinProcessor> postProcessors = List.of(
        new RenameIntoProcessor(),
        new TransformAccessProcessor(),
        new CreateConstructorProcessor(),
        new InlineMethodProcessor(),
        new InlineFieldProcessor(),
        new InvokeSpecialProcessor()
    );

    @Override
    public void onLoad(String mixinPackage) {
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (mixinClassName.contains(".compat.railways.")
                && ArclightCommon.api() != null && !ArclightCommon.api().isModLoaded("create")) {
            return false;
        }
        return ShouldApplyProcessor.shouldApply(targetClassName, mixinClassName);
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {

    }

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
        if (CreeperSevenArgInjector.TARGET.equals(targetClassName)
            && CreeperSevenArgInjector.HOOK.equals(mixinClassName)) {
            CreeperSevenArgInjector.inject(targetClass);
        }
        if (RailwaysInjectors.ABSTRACT_BOGEY.equals(targetClassName)
            && mixinClassName.endsWith("AbstractBogeyBlockHook")) {
            RailwaysInjectors.injectAbstractBogey(targetClass);
        } else if (RailwaysInjectors.TRACK_BLOCK.equals(targetClassName)
            && mixinClassName.endsWith("TrackBlockHook")) {
            RailwaysInjectors.injectTrackBlock(targetClass);
        } else if (RailwaysInjectors.STATION_BLOCK.equals(targetClassName)
            && mixinClassName.endsWith("StationBlockHook")) {
            RailwaysInjectors.injectStationBlock(targetClass);
        } else if (RailwaysInjectors.GLOBAL_STATION.equals(targetClassName)
            && mixinClassName.endsWith("GlobalStationHook")) {
            RailwaysInjectors.injectGlobalStation(targetClass);
        } else if (RailwaysInjectors.CARRIAGE_CONTRAPTION_ENTITY.equals(targetClassName)
            && mixinClassName.endsWith("CarriageContraptionEntityHook")) {
            RailwaysInjectors.injectCarriageContraptionEntity(targetClass);
        }
        for (var processor : this.preProcessors) {
            processor.accept(targetClassName, targetClass, mixinInfo);
        }
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
        for (var processor : this.postProcessors) {
            processor.accept(targetClassName, targetClass, mixinInfo);
        }
        MixinTools.onPostMixin(targetClass);
    }
}
