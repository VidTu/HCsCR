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

// This is the NeoForge (1.20.2+) loader buildscript. It is processed
// by the Stonecutter multiple times, for each version. (compiled once)
// Based on NeoGradle, it processes the preparation/complation/building
// of the most of the mod that is not covered by the Stonecutter or Blossom.
// See "build.fabric.gradle.kts" for Fabric.
// See "build.forge.gradle.kts" for Forge.
// See "build.neoforge-old.gradle.kts" for NeoForge 1.20.1.
// See "stonecutter.gradle.kts" for Stonecutter.
// See "settings.gradle.kts" for Gradle.

import com.google.gson.Gson
import com.google.gson.JsonElement
import ru.vidtu.hcscr.buildsrc.Strip

// Plugins.
plugins {
    id("java")
    alias(libs.plugins.blossom)
    alias(libs.plugins.neogradle)
}

// Extract versions.
val mc = sc.current
val mcv = mc.version // Literal version. (toString)
val mcp = mc.parsed // Comparable version. (operator overloading)

// Language.
val javaTarget = when {
    (mcp >= "26.1.2") -> 25
    (mcp >= "1.20.6") -> 21
    else -> 17
}
val javaVersion = JavaVersion.toVersion(javaTarget)
java {
    sourceCompatibility = javaVersion
    targetCompatibility = javaVersion
    toolchain.languageVersion = JavaLanguageVersion.of(javaTarget)
}

// Metadata.
group = "ru.vidtu.hcscr"
base.archivesName = "HCsCR"
version = "${version}+${name}"
description = "Remove your end crystals before the server even knows you hit 'em!"

sc {
    // Stonecutter constants.
    constants["fabric"] = false
    constants["forge"] = false
    constants["neoforge"] = true

    // Stonecutter property path.
    properties.tags(mcv, "neoforge")

    // Stonecutter replacements.
    replacements.string(mcp >= "1.21.11") {
        replace("ResourceLocation", "Identifier")
    }
    replacements.string(mcp >= "1.20.6") {
        replace("net.minecraft.util.Mth.clamp", "Math.clamp")
    }
    replacements.string(true) { // (mcp >= "1.19.2") = true
        replace("new net.minecraft.network.chat.TranslatableComponent", "Component.translatable")
    }

    // Stonecutter swaps.
    swaps["extract_level"] = "final Level $1 = $2.level();" // NeoForge is always >=1.20.1.
    swaps["remove_entity"] = "$1.discard();" // NeoForge is always >=1.17.1.
    swaps["set_screen"] = if (mcp >= "26.2") "$1.gui.setScreen($2);" else "$1.setScreen($2);"
}

// Set up runs.
runs {
    // Customize the client run.
    register("client") {
        // Set up debug VM args.
        jvmArguments("@../dev/args.vm.txt")

        // Set the run dir.
        workingDirectory = rootDir.resolve("run")
    }
}

// Repositories for dependencies.
repositories {
    // By default, NeoGradle adds:
    // 1. Local repos. (we don't touch them)
    // 2. "MavenRepo" repo pointing to Maven central, we remove it to add it in the end later.
    // 3. "maven" (unnamed) repo pointing to "libraries.minecraft.net". (we reconfigure it to use only some artifacts)
    // 4. "Mojang LWJGL Free Type" repo pointing to "libraries.minecraft.net" only for lwjgl-freetype. (we don't touch it)
    // 5. "NeoForm Maven" repo pointing to "maven.neoforged.net/releases".
    named("maven") { // RECONFIGURE: Mojang.
        content {
            includeGroupAndSubgroups("com.mojang")
            includeGroupAndSubgroups("at.yawk.lz4") // Mojang-patched builds probably to fix some vulnerability.
            includeGroupAndSubgroups("net.java.dev.jna") // Mojang-patched builds probably to fix some vulnerability.
            includeGroupAndSubgroups("org.lwjgl") // Mojang-patched builds for the "minecraft2shell" vulnerability.
        }
    }
    named("NeoForm Maven") { // RECONFIGURE: NeoForged. (aka NeoForge)
        content {
            includeGroupAndSubgroups("net.neoforged")
            includeGroupAndSubgroups("cpw.mods") // FML. (by cpw)
            includeGroupAndSubgroups("net.minecraftforge") // Minecraft Forge. (aka Forge)
            includeGroupAndSubgroups("org.spongepowered") // Mixin.
        }
    }
    remove(getByName("MavenRepo")) // REMOVE: Maven Central. (Main)

    // Declare actual repositories.
    maven("https://maven-central.storage-download.googleapis.com/maven2/") // Maven Central. (Mirror)
    mavenCentral() // Maven Central. (Main)
}

// Dependencies.
dependencies {
    // Annotations.
    compileOnly(libs.jspecify)
    compileOnly(libs.jetbrains.annotations)
    compileOnly(libs.error.prone.annotations)

    // Force non-vulnerable Log4J, so that vulnerability scanners don't scream loud.
    // It's also cool for our logging config. (see the "dev/log4j2.xml" file)
    implementation(libs.log4j) {
        exclude("biz.aQute.bnd")
        exclude("com.github.spotbugs")
        exclude("org.osgi")
    }

    // Minecraft and NeoForge.
    val neoforge = "${property("loader")}"
    require(neoforge.isNotBlank() && neoforge != "null") { "NeoForge version is not provided via 'loader' in ${project}." }
    val extractedMinecraft = if (mcp >= "26.1.2") neoforge.substringBeforeLast('.') else "1.${neoforge.substringBeforeLast('.')}"
    require(mcp eq extractedMinecraft) { "NeoForge version '${neoforge}' provides Minecraft ${extractedMinecraft} in ${project}, but we want ${mcv}." }
    implementation("net.neoforged:neoforge:${neoforge}")
}

tasks.withType<JavaCompile> {
    // Don't process NeoForge internal tasks. (which are exposed?)
    if (name != "neoFormRecompile") {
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
        options.release = javaTarget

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
    if (mcp >= "1.20.6") {
        exclude("fabric.mod.json", "META-INF/mods.toml")
    } else {
        exclude("fabric.mod.json", "META-INF/neoforge.mods.toml")
    }

    // Determine and expand the loader version constraints.
    val constraints = "${project.property("constraints")}"
    require(constraints.isNotBlank() && constraints != "null") { "Constraints are not provided via 'constraints' in ${project}." }
    inputs.property("constraints", constraints)

    // Expand the updater URL.
    inputs.property("forgeUpdaterUrl", "https://raw.githubusercontent.com/VidTu/HCsCR/main/updater_hcscr_neoforge.json")

    // Expand Mixin Java target, Minecraft version constraints, version, and platform.
    inputs.property("mixinJava", javaTarget)
    inputs.property("minecraft", mcv)
    inputs.property("version", version)
    inputs.property("platform", "neoforge")

    // Expand contributors.
    val contributors = "${findProperty("contributors")}"
        .split(',')
        .map { it.trim() }
        .joinToString(", ")
    inputs.property("contributors", contributors)

    // Replace properties.
    filesMatching(listOf("hcscr.mixins.json", "META-INF/mods.toml", "META-INF/neoforge.mods.toml")) {
        expand(inputs.properties)
    }

    // Minify JSON-alike (including ".mcmeta") and TOML files.
    if (!"${findProperty("ru.vidtu.hcscr.debug.resources") ?: findProperty("ru.vidtu.hcscr.debug")}".toBoolean()) {
        val files = fileTree(outputs.files.asPath)
        doLast {
            val jsonAlike = Regex("^.*\\.(?:json|mcmeta)$", RegexOption.IGNORE_CASE)
            files.forEach {
                if (it.name.matches(jsonAlike)) {
                    it.writeText(Gson().fromJson(it.readText(), JsonElement::class.java).toString())
                } else if (it.name.endsWith(".toml", ignoreCase = true)) {
                    it.writeText(it.readLines()
                        .filter { it.isNotEmpty() && !it.startsWith('#') }
                        .joinToString("\n")
                        .replace(" = ", "="))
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

    // Add manifest.
    manifest {
        attributes("MixinConfigs" to "hcscr.mixins.json")
    }
}

// Output into "build/libs" instead of "versions/<version>/build/libs".
tasks.withType<Jar> {
    destinationDirectory = rootDir.resolve("build/libs")
}
