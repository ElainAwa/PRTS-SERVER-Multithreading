package io.izzel.arclight.gradle.tasks

import groovy.json.JsonOutput
import groovy.json.JsonSlurper
import net.fabricmc.lorenztiny.TinyMappingsReader
import net.fabricmc.mappingio.MappingReader
import net.fabricmc.mappingio.tree.MemoryMappingTree
import org.cadixdev.bombe.type.signature.MethodSignature
import org.gradle.api.DefaultTask
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.TaskAction
import org.objectweb.asm.ClassReader

import java.util.jar.JarFile

abstract class RenameAsyncCatcherTask extends DefaultTask {

    @InputFile
    abstract RegularFileProperty getInputFile()

    @Input
    abstract Property<String> getMapping()

    @Optional
    @InputFile
    abstract RegularFileProperty getTinyMappings()

    @Optional
    @InputFile
    abstract RegularFileProperty getNamedMinecraftJar()

    @TaskAction
    void run() {
        def input = inputFile.get().asFile
        def output = outputs.files.singleFile
        // The source already uses Mojang names. Only Fabric needs namespace conversion.
        if (mapping.get() == 'named') {
            output.bytes = input.bytes
            return
        }
        def tree = new MemoryMappingTree()
        MappingReader.read(tinyMappings.get().asFile.toPath(), tree)
        def set = new TinyMappingsReader(tree, "named", mapping.get()).read()
        def map = new JsonSlurper().parse(input) as Map<String, Map<String, String>>
        def mapped = new JarFile(namedMinecraftJar.get().asFile).withCloseable { jar ->
            map.collectEntries { ent ->
                def clMap = set.getOrCreateClassMapping(ent.key)
                def methods = ent.value.collectEntries { key, reason ->
                    def sig = MethodSignature.of(key)
                    def method = clMap.getMethodMapping(sig).orElse(null)
                    // Overrides such as ServerLevel.getEntities only have a Tiny entry on Level.
                    // Keep the injection on the subclass while resolving the inherited name.
                    def owner = ent.key
                    while (method == null && owner != null) {
                        def entry = jar.getJarEntry(owner + '.class')
                        if (entry == null) break
                        owner = jar.getInputStream(entry).withCloseable { new ClassReader(it).superName }
                        if (owner != null) {
                            method = set.getClassMapping(owner).orElse(null)?.getMethodMapping(sig)?.orElse(null)
                        }
                    }
                    def target = method ?: clMap.getOrCreateMethodMapping(sig)
                    [(target.deobfuscatedSignature.toJvmsIdentifier()): reason]
                }
                [(clMap.fullDeobfuscatedName): methods]
            }
        }
        output.text = JsonOutput.toJson(mapped)
    }
}