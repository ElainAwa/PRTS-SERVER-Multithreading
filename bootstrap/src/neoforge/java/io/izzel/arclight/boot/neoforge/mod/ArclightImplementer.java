package io.izzel.arclight.boot.neoforge.mod;

import cpw.mods.modlauncher.api.NamedPath;
import cpw.mods.modlauncher.serviceapi.ILaunchPluginService;
import io.izzel.arclight.boot.asm.*;
import io.izzel.arclight.boot.log.ArclightI18nLogger;
import org.apache.logging.log4j.Logger;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.ClassNode;

import java.util.*;
import java.util.function.Consumer;

public class ArclightImplementer implements ILaunchPluginService {

    static final Logger LOGGER = ArclightI18nLogger.getLogger("Implementer");

    private static final EnumSet<Phase> OH_YES_SIR = EnumSet.of(Phase.AFTER);
    private static final EnumSet<Phase> NOT_TODAY = EnumSet.noneOf(Phase.class);

    // Native stage extraction composes in registration order; hash iteration is not a pipeline.
    private final Map<String, Implementer> implementers = new LinkedHashMap<>();
    private volatile Consumer<String[]> auditAcceptor;
    private ITransformerLoader transformerLoader;
    private final boolean logger;

    public ArclightImplementer() {
        this(detectTransformLogger());
    }

    public ArclightImplementer(boolean logger) {
        this.logger = logger;
    }

    private static boolean detectTransformLogger() {
        var transformLogger = !(java.util.logging.LogManager.getLogManager() instanceof org.apache.logging.log4j.jul.LogManager);
        if (transformLogger && !System.getProperties().contains("log4j.jul.LoggerAdapter")) {
            System.setProperty("log4j.jul.LoggerAdapter", "io.izzel.arclight.boot.log.ArclightLoggerAdapter");
        }
        return transformLogger;
    }

    @Override
    public String name() {
        return "arclight_implementer";
    }

    @Override
    public void initializeLaunch(ITransformerLoader transformerLoader, NamedPath[] specialPaths) {
        // runs after TX CL built
        ModBootstrap.postRun();
        this.transformerLoader = transformerLoader;
        this.implementers.put("inventory", new InventoryImplementer());
        this.implementers.put("switch", SwitchTableFixer.INSTANCE);
        this.implementers.put("async", AsyncCatcher.INSTANCE);
        this.implementers.put("enum", new EnumDefinalizer());
        this.implementers.put("paperBukkit", new PaperBukkitStaticsImplementer());
        this.implementers.put("paperTypes", new PaperTypeStaticsImplementer());
        this.implementers.put("paperConstructors", new PaperConstructorImplementer());
        this.implementers.put("prtsNavSpan", new io.izzel.arclight.boot.asm.PrtsNavSpanSuccessor());
        this.implementers.put("prtsAiStepLooting", new io.izzel.arclight.boot.asm.PrtsMobAiStepLooting());
        this.implementers.put("prtsLivingTickTail",
            new io.izzel.arclight.boot.asm.PrtsLivingEntityTickTail());
        this.implementers.put("prtsLivingAiStepTail",
            new io.izzel.arclight.boot.asm.PrtsLivingEntityAiStepTail());
        // Subclass tails must remain after movement when the superclass update is suspended.
        this.implementers.put("prtsInheritedTickTails",
            new io.izzel.arclight.boot.asm.PrtsInheritedTickTails());
        this.implementers.put("prtsMobTickTail", new io.izzel.arclight.boot.asm.PrtsMobTickTail());
        this.implementers.put("prtsMobAiStepPrefix",
            new io.izzel.arclight.boot.asm.PrtsMobServerAiStepPrefix());
        this.implementers.put("prtsMoveCollision", new io.izzel.arclight.boot.asm.PrtsMoveCollision());
        // The air cut runs last: it must see the final post-mixin tick shapes and every tail stage
        // the earlier extractors produced, so its moved regions keep those calls verbatim.
        this.implementers.put("prtsAirBaseTick",
            new io.izzel.arclight.boot.asm.PrtsAirBaseTick());
        this.implementers.put("prtsAirTickCallers",
            new io.izzel.arclight.boot.asm.PrtsAirTickCallers());
        this.implementers.put("prtsVillagerGossip", new io.izzel.arclight.boot.asm.PrtsVillagerGossip());
        this.implementers.put("prtsLevelTickTail", new PrtsLevelTickTail());
        if (this.logger) {
            this.implementers.put("logger", new LoggerTransformer());
        }
    }

    @Override
    public EnumSet<Phase> handlesClass(Type classType, boolean isEmpty, String reason) {
        if ("mixin".equals(reason)) {
            return NOT_TODAY;
        }
        return isEmpty ? NOT_TODAY : OH_YES_SIR;
    }

    @Override
    public EnumSet<Phase> handlesClass(Type classType, boolean isEmpty) {
        throw new IllegalStateException("Outdated ModLauncher");
    }

    @Override
    public void customAuditConsumer(String className, Consumer<String[]> auditDataAcceptor) {
        auditAcceptor = auditDataAcceptor;
    }

    @Override
    public boolean processClass(Phase phase, ClassNode classNode, Type classType, String reason) {
        if ("mixin".equals(reason)) {
            return false;
        }
        List<String> trails = new ArrayList<>();
        for (Map.Entry<String, Implementer> entry : implementers.entrySet()) {
            String key = entry.getKey();
            Implementer implementer = entry.getValue();
            if (implementer.processClass(classNode)) {
                trails.add(key);
            }
        }
        if (this.auditAcceptor != null && !trails.isEmpty()) {
            this.auditAcceptor.accept(new String[]{String.join(",", trails)});
        }
        if (Boolean.getBoolean("arclight.prts.stageTrace")) {
            StringBuilder stages = new StringBuilder();
            for (var method : classNode.methods) {
                if (method.name.startsWith("prts$")) {
                    stages.append(method.name).append(',');
                }
            }
            System.out.println("[PRTS-TRANSFORM] id=" + System.identityHashCode(classNode)
                + " reason=" + reason + " " + classNode.name + " trails=" + trails
                + " stages=" + stages);
        }
        return !trails.isEmpty();
    }

    @Override
    public boolean processClass(Phase phase, ClassNode classNode, Type classType) {
        throw new IllegalStateException("Outdated ModLauncher");
    }
}