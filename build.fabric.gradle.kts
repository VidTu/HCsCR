/*
 * HCsCR is a third-party mod for Minecraft Java Edition
 * that allows removing the end crystals faster.
 *
 * Copyright (c) 2023 Offenderify
 * Copyright (c) 2023-2026 VidTu
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 * SPDX-License-Identifier: Apache-2.0
 */

// This is the Fabric loader buildscript. It is processed by the
// Stonecutter multiple times, for each version. (compiled once)
// Based on Loom and LoomX, it processes the preparation/complation/building
// of the most of the mod that is not covered by the Stonecutter or Blossom.
// See "build.forge.gradle.kts" for Forge.
// See "build.neoforge.gradle.kts" for NeoForge 1.20.2+.
// See "build.neoforge-old.gradle.kts" for NeoForge 1.20.1.
// See "stonecutter.gradle.kts" for Stonecutter.
// See "settings.gradle.kts" for Gradle.

import com.google.gson.Gson
import com.google.gson.JsonElement
import net.fabricmc.loom.task.RunGameTask
import ru.vidtu.hcscr.buildsrc.Strip

// Plugins.
plugins {
    id("java")
    alias(libs.plugins.blossom)
    id("dev.kikugie.loom-back-compat")
}

// Extract versions.
val mc = sc.current
val mcv = mc.version // Literal version. (toString)
val mcp = mc.parsed // Comparable version. (operator overloading)

// Language.
val javaTarget = when {
    (mcp >= "26.1.2") -> 25
    (mcp >= "1.20.6") -> 21
    (mcp >= "1.18.2") -> 17
    (mcp >= "1.17.1") -> 16
    else -> 8
}
val javaVersion = JavaVersion.toVersion(javaTarget)
java {
    sourceCompatibility = javaVersion
    targetCompatibility = javaVersion
    // Don't require Java 16 on the system. (we will still compile for it, see below for the "-release" target)
    val javaToolchain = if (javaTarget == 16) 17 else javaTarget
    toolchain.languageVersion = JavaLanguageVersion.of(javaToolchain)
}

// Metadata.
group = "ru.vidtu.hcscr"
base.archivesName = "HCsCR"
version = "${version}+${name}"
description = "Remove your end crystals before the server even knows you hit 'em!"

sc {
    // Stonecutter constants.
    constants["fabric"] = true
    constants["forge"] = false
    constants["neoforge"] = false

    // Stonecutter property path.
    properties.tags(mcv, "fabric")

    // Stonecutter swaps.
    swaps["extract_level"] = if (mcp >= "1.20.1") "final Level $1 = $2.level();" else "final Level $1 = $2.level;"
    swaps["remove_entity"] = if (mcp >= "1.17.1") "$1.discard();" else "$1.remove();"
    swaps["set_screen"] = if (mcp >= "26.2") "$1.gui.setScreen($2);" else "$1.setScreen($2);"

    // Stonecutter replacements.
    replacements.string(mcp >= "1.21.11") {
        replace("ResourceLocation", "Identifier")
    }
    replacements.string(mcp >= "1.20.6") {
        replace("net.minecraft.util.Mth.clamp", "Math.clamp")
    }
    replacements.string(mcp >= "1.19.2") {
        replace("new net.minecraft.network.chat.TranslatableComponent", "Component.translatable")
    }
}

loom {
    // Use debug logging config.
    log4jConfigs.setFrom(rootDir.resolve("dev/log4j2.xml"))

    // Set up runs.
    runs {
        // Customize the client run.
        named("client") {
            // Set up debug VM args.
            if (javaVersion.isJava9Compatible) {
                jvmArguments.add("@../dev/args.vm.txt")
            } else {
                jvmArguments.addAll(rootDir.resolve("dev/args.vm.txt").readLines()
                    .filter { it.isNotEmpty() && !it.startsWith('#') && ("line.separator" !in it) })
            }

            // Set the run dir.
            runDirectory = rootDir.resolve("run")
        }

        // Remove server run, the mod is client-only.
        remove(findByName("server"))
    }
}

// Make the game run with the compatible Java. (e.g., Java 17 for 1.20.1)
tasks.withType<RunGameTask> {
    javaLauncher = javaToolchains.launcherFor(java.toolchain)
}

// Repositories for dependencies.
repositories {
    // By default, Loom adds:
    // 1. Local repos. (we don't care much them, they are local, useful)
    // 2. "Fabric" repo pointing to "maven.fabricmc.net". (we reconfigure it to use only some artifacts)
    // 3. "Mojang" repo pointing to "libraries.minecraft.net". (we reconfigure it to use only some artifacts)
    // 4. "MavenRepo" repo pointing to Maven central, we remove it to add it in the end later.
    named("Fabric") { // RECONFIGURE: FabricMC. (aka Fabric)
        content {
            includeGroupAndSubgroups("net.fabricmc")
        }
    }
    named("Mojang") { // RECONFIGURE: Mojang.
        content {
            includeGroupAndSubgroups("com.mojang")
            includeGroupAndSubgroups("oshi-project") // Mojang-only artifact.
            includeGroupAndSubgroups("at.yawk.lz4") // Mojang-patched builds probably to fix some vulnerability.
            includeGroupAndSubgroups("net.java.dev.jna") // Mojang-patched builds probably to fix some vulnerability.
            includeGroupAndSubgroups("org.lwjgl") // Mojang-patched builds for the "minecraft2shell" vulnerability.
        }
    }
    remove(getByName("MavenRepo")) // REMOVE: Maven Central. (Main)

    // Declare additional repositories.
    maven("https://maven.terraformersmc.com/releases/") { // ModMenu.
        content {
            includeGroupAndSubgroups("com.terraformersmc")
        }
    }
    maven("https://maven-central.storage-download.googleapis.com/maven2/") // Maven Central. (Mirror)
    mavenCentral() // Maven Central. (Main)
}

// Dependencies.
dependencies {
    // Annotations.
    compileOnly(libs.jspecify)
    compileOnly(libs.jetbrains.annotations)
    compileOnly(libs.error.prone.annotations)

    // Minecraft. The dependency may be manually specified for example for snapshots.
    val minecraftProperty = findProperty("minecraft")
    require(minecraftProperty != mcv) { "Unneeded 'minecraft' property set to ${minecraftProperty} in ${project}, it already uses this version." }
    val minecraft = minecraftProperty ?: mcv
    minecraft("com.mojang:minecraft:${minecraft}")

    // Mappings.
    loomx.applyMojangMappings()

    // Force non-vulnerable Log4J, so that vulnerability scanners don't scream loud.
    // It's also cool for our logging config. (see the "dev/log4j2.xml" file)
    implementation(libs.log4j) {
        exclude("biz.aQute.bnd")
        exclude("com.github.spotbugs")
        exclude("org.osgi")
    }

    // Fabric Loader.
    modImplementation(libs.fabric.loader)

    // Modular Fabric API.
    val fapi = "${property("api")}"
    require(fapi.isNotBlank() && fapi != "null") { "Fabric API version is not provided via 'api' in ${project}." }
    val fabricKeyApiName = if (mcp >= "26.1.2") "mapping" else "binding"
    val fabricResourceLoaderRevision = if (mcp >= "1.21.10") "v1" else "v0"
    modImplementation(fabricApi.module("fabric-key-${fabricKeyApiName}-api-v1", fapi)) // Handles the keybinds.
    modImplementation(fabricApi.module("fabric-lifecycle-events-v1", fapi)) // Handles game ticks.
    modImplementation(fabricApi.module("fabric-networking-api-v1", fapi)) // Registers the channel, see README.
    modImplementation(fabricApi.module("fabric-resource-loader-${fabricResourceLoaderRevision}", fapi)) // Loads languages.

    // ModMenu.
    val modmenu = "${property("modmenu")}"
    require(modmenu.isNotBlank() && modmenu != "null") { "ModMenu version is not provided via 'modmenu' in ${project}." }
    // Sometimes, ModMenu is not yet updated for the version. (it almost never updates to snapshots nowadays)
    // So we should depend on it compile-time (it is really an optional dependency for us) to allow both
    // compilation of an optional ModMenu compatibility class (HModMenu.java) and launching the game.
    // Just prefix the ModMenu version with '$' to make it compile-only.
    if (modmenu.startsWith('$')) {
        modCompileOnly("com.terraformersmc:modmenu:${modmenu.substring(1)}") {
            // ModMenu on 1.20.4 specifically loves to bring TextPlaceholderAPI, which we don't want.
            // On all versions we'd prefer our (newer) Fabric API dependencies, which aren't needed at compile time.
            isTransitive = false
        }
    } else {
        modImplementation("com.terraformersmc:modmenu:${modmenu}") {
            // ModMenu on 1.20.4 specifically loves to bring TextPlaceholderAPI, which we don't want.
            // On all versions we'd prefer our (newer) Fabric API dependencies, which are provided below. (and above)
            isTransitive = false
        }
        if (mcp eq "1.21.10") {
            modImplementation(fabricApi.module("fabric-resource-loader-v0", fapi)) // ModMenu dependency.
        }
        modImplementation(fabricApi.module("fabric-screen-api-v1", fapi)) // ModMenu dependency.
    }
}

tasks.withType<JavaCompile> {
    // Compile with UTF-8.
    options.encoding = "UTF-8"

    // Set the compiler debug options.
    if ("${findProperty("ru.vidtu.hcscr.debug.javac") ?: findProperty("ru.vidtu.hcscr.debug")}".toBoolean()) {
        // Enable local variable names, source file names, line numbers, method parameters, and all compiler warnings.
        options.compilerArgs.addAll(listOf("-g", "-parameters", "-Xlint:all"))
    } else if ("${findProperty("ru.vidtu.hcscr.slim")}".toBoolean()) {
        // Enable all compiler warnings.
        options.compilerArgs.addAll(listOf("-g:none", "-Xlint:all"))
    } else {
        // Enable local variable names, source file names, line numbers, and all compiler warnings.
        options.compilerArgs.addAll(listOf("-g", "-Xlint:all"))
    }

    // Set the compatible Java target.
    // JDK 8 (used by 1.16.x) doesn't support the "-release" flag and
    // uses "-source" and "-target" ones (see the top of the file),
    // so we must NOT specify it, or the "javac" will fail.
    // JDK 9+ does listen to this option.
    if (javaVersion.isJava9Compatible) {
        options.release = javaTarget
    }

    // Post-process classes. (strip metadata)
    if (!"${findProperty("ru.vidtu.hcscr.debug.metadata") ?: findProperty("ru.vidtu.hcscr.debug")}".toBoolean()) {
        doLast {
            Strip(destinationDirectory.get().asFile, classpath).use { strip ->
                destinationDirectory.asFileTree
                    .filter { ((it.name != "package-info.class") && it.name.endsWith(".class")) }
                    .forEach { strip.stripBytecode(it) }
            }
        }
    }
}

sourceSets.main {
    // Add compile-time stub classes.
    java.srcDir("src/main/java-compile")

    blossom.javaSources {
        // Point to root directory.
        templates(rootDir.resolve("src/main/java-templates"))

        // Expand compile-time variables.
        val fallbackProvider = providers.gradleProperty("ru.vidtu.hcscr.debug").orElse("false")
        property("debugAsserts", providers.gradleProperty("ru.vidtu.hcscr.debug.asserts").orElse(fallbackProvider))
        property("debugLogs", providers.gradleProperty("ru.vidtu.hcscr.debug.logs").orElse(fallbackProvider))
        property("debugProfiler", providers.gradleProperty("ru.vidtu.hcscr.debug.profiler").orElse(fallbackProvider))
        property("version", "${version}")
        property("minecraft", "${mcv}")
    }
}

tasks.withType<ProcessResources> {
    // Filter with UTF-8.
    filteringCharset = "UTF-8"

    // Exclude not needed loader entrypoint files.
    exclude("META-INF/mods.toml", "META-INF/neoforge.mods.toml", "pack.mcmeta")

    // Determine and expand the Fabric Resource Loader version.
    val fabricResourceLoaderRevision = if (mcp >= "1.21.10") "v1" else "v0"
    inputs.property("fabricResourceLoaderRevision", fabricResourceLoaderRevision)

    // Determine and expand Fabric Keybinding/Keymapping module name.
    val fabricKeyApiName = if (mcp >= "26.1.2") "mapping" else "binding"
    inputs.property("fabricKeyApiName", fabricKeyApiName)

    // Determine and expand the Fabric API module name.
    val fabricApiName = if (mcp >= "1.18.2") "fabric-api" else "fabric"
    inputs.property("fabricApiName", fabricApiName)

    // Expand Minecraft version constraints that can be manually overridden for reasons. (e.g., snapshots)
    val constraintsProperty = findProperty("constraints")
    require(constraintsProperty != mcv) { "Unneeded 'constraints' property set to ${constraintsProperty} in ${project}, it already uses this version." }
    val constraints = constraintsProperty ?: mcv
    inputs.property("minecraft", constraints)

    // Expand Mixin Java target and version.
    inputs.property("mixinJava", javaTarget)
    inputs.property("version", version)

    // Expand contributors.
    val contributors = "${findProperty("contributors")}"
        .split(',')
        .map { it.trim() }
        .joinToString("\", \"")
    inputs.property("contributors", contributors)

    // Replace properties.
    filesMatching(listOf("fabric.mod.json", "hcscr.mixins.json")) {
        expand(inputs.properties)
    }

    // Minify JSON files.
    if (!"${findProperty("ru.vidtu.hcscr.debug.resources") ?: findProperty("ru.vidtu.hcscr.debug")}".toBoolean()) {
        val files = fileTree(outputs.files.asPath)
        doLast {
            files.forEach {
                if (it.name.endsWith(".json", ignoreCase = true)) {
                    it.writeText(Gson().fromJson(it.readText(), JsonElement::class.java).toString())
                }
            }
        }
    }
}

tasks.withType<Jar> {
    // Add LICENSE and NOTICE.
    from(rootDir.resolve("LICENSE"))
    from(rootDir.resolve("NOTICE"))

    // Exclude compile-only code.
    exclude("ru/vidtu/hcscr/compile/**")

    // Remove package-info.class, unless package debug is on. (to save space)
    if (!"${findProperty("ru.vidtu.hcscr.debug.package") ?: findProperty("ru.vidtu.hcscr.debug")}".toBoolean()) {
        exclude("**/package-info.class")
    }
}

// Output into "build/libs" instead of "versions/<version>/build/libs".
loomx.modJar {
    destinationDirectory = rootDir.resolve("build/libs")
}
