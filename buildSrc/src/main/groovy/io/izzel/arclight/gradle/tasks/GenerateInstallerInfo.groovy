package io.izzel.arclight.gradle.tasks


import groovy.json.JsonOutput
import io.izzel.arclight.gradle.Utils
import org.gradle.api.DefaultTask
import org.gradle.api.artifacts.Configuration
import org.gradle.api.artifacts.DependencyArtifact
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.TaskAction

import java.nio.file.Files

class GenerateInstallerInfo extends DefaultTask {

    private String minecraftVersion, forgeVersion, neoforgeVersion, fabricLoaderVersion
    private Configuration configuration, fabricExtra

    @Classpath
    Configuration getConfiguration() {
        return configuration
    }

    void setConfiguration(Configuration configuration) {
        this.configuration = configuration
    }

    @Classpath
    Configuration getFabricExtra() {
        return fabricExtra
    }

    void setFabricExtra(Configuration fabricExtra) {
        this.fabricExtra = fabricExtra
    }

    @Input
    String getMinecraftVersion() {
        return minecraftVersion
    }

    void setMinecraftVersion(String minecraftVersion) {
        this.minecraftVersion = minecraftVersion
    }

    @Internal
    String getForgeVersion() {
        return forgeVersion
    }

    void setForgeVersion(String forgeVersion) {
        this.forgeVersion = forgeVersion
    }

    @Input
    String getNeoforgeVersion() {
        return neoforgeVersion
    }

    void setNeoforgeVersion(String neoforgeVersion) {
        this.neoforgeVersion = neoforgeVersion
    }

    @Input
    String getFabricLoaderVersion() {
        return fabricLoaderVersion
    }

    void setFabricLoaderVersion(String fabricLoaderVersion) {
        this.fabricLoaderVersion = fabricLoaderVersion
    }

    private static List<String> configurationDeps(Configuration conf) {
        return conf.dependencies.collect { dep ->
            def classifier = null
            if (dep.artifacts) {
                dep.artifacts.each { DependencyArtifact artifact ->
                    if (artifact.classifier) {
                        classifier = artifact.classifier
                    }
                }
            }
            if (classifier) {
                return "${dep.group}:${dep.name}:${dep.version}:$classifier"
            } else {
                return "${dep.group}:${dep.name}:${dep.version}"
            }
        } as List<String>
    }

    @TaskAction
    void run() {
        def libs = configurationDeps(this.configuration)
        def fabricLibs = configurationDeps(this.fabricExtra)
        def artifacts = { List<String> arts ->
            def ret = new HashMap<String, String>()
            def cfg = project.configurations.create("art_rev_" + System.currentTimeMillis())
            cfg.transitive = false
            arts.each {
                def dep = project.dependencies.create(it)
                cfg.dependencies.add(dep)
            }
            cfg.resolve()
            cfg.resolvedConfiguration.resolvedArtifacts.each { rev ->
                def art = [
                        group     : rev.moduleVersion.id.group,
                        name      : rev.moduleVersion.id.name,
                        version   : rev.moduleVersion.id.version,
                        classifier: rev.classifier,
                        extension : rev.extension,
                        file      : rev.file
                ]
                def desc = "${art.group}:${art.name}:${art.version}"
                if (art.classifier != null)
                    desc += ":${art.classifier}"
                if (art.extension != 'jar')
                    desc += "@${art.extension}"
                ret.put(desc.toString(), Utils.sha1(art.file))
            }
            return arts.collectEntries { [(it.toString()): ret.get(it.toString())] }
        }
        def resolveOrDownloadHash = { String notation, String fallbackUrl, String prefix ->
            try {
                def dep = project.dependencies.create(notation)
                def detached = project.configurations.detachedConfiguration(dep)
                detached.transitive = false
                def resolved = detached.resolve()
                if (resolved && !resolved.isEmpty()) {
                    return Utils.sha1(resolved.iterator().next())
                }
            } catch (Throwable ignored) {
                // Fall back to direct URL download when not present in local Gradle cache.
            }
            def tmp = Files.createTempFile(prefix, "jar")
            Utils.download(fallbackUrl, tmp.toFile())
            return Utils.sha1(tmp.toFile())
        }
        def forgeHashVal = forgeVersion ? resolveOrDownloadHash(
                "net.minecraftforge:forge:${minecraftVersion}-${forgeVersion}:installer@jar",
                "https://files.minecraftforge.net/maven/net/minecraftforge/forge/$minecraftVersion-$forgeVersion/forge-$minecraftVersion-$forgeVersion-installer.jar",
                "installer") : null
        def neoforgeHashVal = resolveOrDownloadHash(
                "net.neoforged:neoforge:${neoforgeVersion}:installer@jar",
                "https://maven.neoforged.net/releases/net/neoforged/neoforge/$neoforgeVersion/neoforge-$neoforgeVersion-installer.jar",
                "neoforge")
        def fabricHashVal = resolveOrDownloadHash(
                "net.fabricmc:fabric-loader:${fabricLoaderVersion}@jar",
                "https://maven.fabricmc.net/net/fabricmc/fabric-loader/$fabricLoaderVersion/fabric-loader-${fabricLoaderVersion}.jar",
                "fabric")
        def output = [
                installer  : [
                        minecraft       : minecraftVersion,
                        forge           : forgeVersion,
                        forgeHash       : forgeHashVal,
                        neoforge        : neoforgeVersion,
                        neoforgeHash    : neoforgeHashVal,
                        fabricLoader    : fabricLoaderVersion,
                        fabricLoaderHash: fabricHashVal,
                ],
                libraries  : artifacts(libs),
                fabricExtra: artifacts(fabricLibs)
        ]
        outputs.files.singleFile.text = JsonOutput.toJson(output)
    }
}
