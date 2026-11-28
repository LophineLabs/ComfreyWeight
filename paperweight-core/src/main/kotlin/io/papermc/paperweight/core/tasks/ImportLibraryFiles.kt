/*
 * paperweight is a Gradle plugin for the PaperMC project.
 *
 * Copyright (c) 2023 Kyle Wood (DenWav)
 *                    Contributors
 *
 * This library is free software; you can redistribute it and/or
 * modify it under the terms of the GNU Lesser General Public
 * License as published by the Free Software Foundation;
 * version 2.1 only, no later versions.
 *
 * This library is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the GNU
 * Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public
 * License along with this library; if not, write to the Free Software
 * Foundation, Inc., 51 Franklin Street, Fifth Floor, Boston, MA  02110-1301
 * USA
 */

package io.papermc.paperweight.core.tasks

import com.github.salomonbrys.kotson.typeToken
import `fun`.bm.comfreyweight.core.config.ImportConfig
import io.papermc.paperweight.PaperweightException
import io.papermc.paperweight.tasks.*
import io.papermc.paperweight.util.*
import io.papermc.paperweight.util.constants.*
import java.nio.file.FileSystems
import java.nio.file.Path
import java.nio.file.PathMatcher
import java.util.concurrent.ConcurrentHashMap
import kotlin.io.path.*
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.logging.LogLevel
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault

private data class LibraryImport(val libraryFileName: String, val importFilePath: String)

@CacheableTask
abstract class IndexLibraryFiles : BaseTask() {

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val libraries: ConfigurableFileCollection

    @get:OutputFile
    abstract val outputFile: RegularFileProperty

    override fun init() {
        super.init()
        outputFile.set(layout.cache.resolve(paperTaskOutput("json.gz")))
    }

    @TaskAction
    fun run() {
        val possible = ioDispatcher("IndexLibraryFiles").use { dispatcher ->
            findPossibleLibraryImports(libraries.sourcesJars(), dispatcher)
                .sortedWith(compareBy(LibraryImport::libraryFileName, LibraryImport::importFilePath))
                .groupBy { it.libraryFileName }
                .mapValues {
                    it.value.map { v -> v.importFilePath }
                }
        }

        outputFile.path.cleanFile().outputStream().gzip().bufferedWriter().use { writer ->
            gson.toJson(possible, writer)
        }
    }

    private fun findPossibleLibraryImports(libFiles: List<Path>, dispatcher: CoroutineDispatcher): Collection<LibraryImport> = runBlocking {
        val found = ConcurrentHashMap.newKeySet<LibraryImport>()
        val suffix = ".java"
        libFiles.forEach { libFile ->
            launch(dispatcher) {
                libFile.openZipSafe().use { zipFile ->
                    zipFile.walkSequence()
                        .filter { it.isRegularFile() && it.name.endsWith(suffix) }
                        .map { sourceFile ->
                            LibraryImport(libFile.name, sourceFile.toString().substring(1))
                        }
                        .forEach(found::add)
                }
            }
        }
        return@runBlocking found
    }
}

@DisableCachingByDefault(because = "Importing library files is not expensive enough to justify caching")
abstract class ImportLibraryFiles : BaseTask() {

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val libraries: ConfigurableFileCollection

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val libraryFileIndex: RegularFileProperty

    @get:Optional
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val patches: ConfigurableFileCollection

    @get:Optional
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val devImports: RegularFileProperty

    // Section-based configuration file (build-data/comfreyweight.conf). Its [blacklist] section
    // lists glob patterns (matched against the library-relative import path, e.g.
    // "net/minecraft/server/Foo.java"); any import matching a pattern is skipped.
    @get:Optional
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val importConfig: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    override fun init() {
        super.init()
        outputDir.set(layout.cache.resolve(paperTaskOutput()))
    }

    @TaskAction
    fun run() {
        outputDir.path.deleteRecursive()
        outputDir.path.createDirectories()
        if (!libraries.isEmpty && !patches.isEmpty) {
            val index = libraryFileIndex.path.inputStream().gzip().bufferedReader().use { reader ->
                gson.fromJson<Map<String, List<String>>>(reader, typeToken<Map<String, List<String>>>())
            }.flatMap { entry -> entry.value.map { LibraryImport(entry.key, it) } }.toSet()
            val patchFiles = patches.files.flatMap { it.toPath().filesMatchingRecursive("*.patch") }
            val blacklistMatchers = buildImportBlacklist(readBlacklist())
            ioDispatcher("ImportLibraryFiles").use { dispatcher ->
                importLibraryFiles(
                    patchFiles,
                    devImports.pathOrNull,
                    outputDir.path,
                    libraries.sourcesJars(),
                    index,
                    true,
                    dispatcher,
                    blacklistMatchers,
                )
            }

            // Apply class/field name redirection to the imported sources only. Scoped to imports (and
            // other newly added classes) so existing upstream/Paper/Lophine patch text stays stable.
            val redirectRules = buildRedirectRules(readRedirect())
            if (!redirectRules.isEmpty) {
                rewriteImportedSources(outputDir.path, redirectRules)
            }
        }
    }

    private fun readBlacklist(): List<String> {
        val file = importConfig.pathOrNull ?: return emptyList()
        return ImportConfig.parse(file).blacklist
    }

    private fun readRedirect(): List<String> {
        val file = importConfig.pathOrNull ?: return emptyList()
        return ImportConfig.parse(file).redirect
    }

    private fun rewriteImportedSources(dir: Path, rules: RedirectRules) {
        if (!dir.isDirectory()) return
        var changed = 0
        dir.walk().filter { it.isRegularFile() && it.name.endsWith(".java") }.forEach { source ->
            val original = source.readText()
            val rewritten = applyRedirect(original, rules)
            if (rewritten != original) {
                source.writeText(rewritten)
                changed++
            }
        }
        if (changed > 0) {
            logger.lifecycle("Redirected class/field references in $changed imported source(s)")
        }
    }

    private fun importLibraryFiles(
        patches: Iterable<Path>,
        importsFile: Path?,
        targetDir: Path,
        libFiles: List<Path>,
        index: Set<LibraryImport>,
        printOutput: Boolean,
        dispatcher: CoroutineDispatcher,
        blacklistMatchers: List<PathMatcher>,
    ) = runBlocking {
        // Import library classes
        val allImports = findLibraryImports(importsFile, libFiles, index, patches, dispatcher)
        val imports = allImports.filterNot { isImportBlacklisted(it.importFilePath, blacklistMatchers) }
        val blocked = allImports.size - imports.size
        if (blocked > 0) {
            logger.log(
                if (printOutput) LogLevel.LIFECYCLE else LogLevel.DEBUG,
                "Skipped {} class(es) from library imports via the import blacklist...",
                blocked,
            )
        }
        val importsByLib = imports.groupBy { it.libraryFileName }
        logger.log(if (printOutput) LogLevel.LIFECYCLE else LogLevel.DEBUG, "Importing {} classes from library sources...", imports.size)

        for ((libraryFileName, libImports) in importsByLib) {
            val libFile = libFiles.firstOrNull { it.name == libraryFileName }
                ?: throw PaperweightException("Failed to find library: $libraryFileName for classes ${libImports.map { it.importFilePath }}")
            launch(dispatcher) {
                libFile.openZipSafe().use { zipFile ->
                    for (import in libImports) {
                        val outputFile = targetDir.resolve(import.importFilePath)
                        if (outputFile.exists()) {
                            continue
                        }
                        outputFile.parent.createDirectories()

                        val libEntry = zipFile.getPath(import.importFilePath)
                        libEntry.copyTo(outputFile)
                    }
                }
            }
        }
    }

    private suspend fun usePatchLines(patches: Iterable<Path>, dispatcher: CoroutineDispatcher, consumer: (String) -> Unit) = coroutineScope {
        for (patch in patches) {
            launch(dispatcher) {
                patch.useLines { lines ->
                    lines.forEach { consumer(it) }
                }
            }
        }
    }

    private suspend fun findLibraryImports(
        libraryImports: Path?,
        libFiles: List<Path>,
        index: Set<LibraryImport>,
        patchFiles: Iterable<Path>,
        dispatcher: CoroutineDispatcher,
    ): Set<LibraryImport> {
        val result = hashSetOf<LibraryImport>()

        // Imports from library-imports.txt
        libraryImports?.useLines { lines ->
            lines.filterNot { it.startsWith('#') }
                .map { it.split(' ') }
                .filter { it.size == 2 }
                .mapTo(result) { parts ->
                    val libFileName = libFiles.firstOrNull { it.name.startsWith(parts[0]) }?.name
                        ?: throw PaperweightException("Failed to read library line '${parts[0]} ${parts[1]}', no library file was found.")
                    LibraryImport(libFileName, parts[1].removeSuffix(".java").replace('.', '/') + ".java")
                }
        }

        // Scan patches for necessary imports
        result += findNeededLibraryImports(patchFiles, index, dispatcher)

        return result
    }

    private suspend fun findNeededLibraryImports(
        patchFiles: Iterable<Path>,
        index: Set<LibraryImport>,
        dispatcher: CoroutineDispatcher,
    ): Set<LibraryImport> {
        val knownImportMap = index.associateBy { it.importFilePath }
        val prefix = "+++ b/"
        val needed = ConcurrentHashMap.newKeySet<LibraryImport>()
        usePatchLines(patchFiles, dispatcher) { line ->
            if (!line.startsWith(prefix)) {
                return@usePatchLines
            }
            val key = line.substring(prefix.length)
            val value = knownImportMap[key]
            if (value != null) {
                needed += value
            }
        }
        return needed
    }
}

private fun FileCollection.sourcesJars(): List<Path> {
    val libFiles = files.map { it.toPath() }.flatMap { it.filesMatchingRecursive("*-sources.jar") }
    if (libFiles.isEmpty()) {
        throw PaperweightException("No library files found")
    }
    return libFiles
}

// Builds path matchers for the import blacklist. Patterns are treated as globs and are matched
// against the library-relative import path using the default filesystem, so matching is consistent
// with how the import path is turned into a Path in [isImportBlacklisted].
internal fun buildImportBlacklist(patterns: List<String>?): List<PathMatcher> {
    val fs = FileSystems.getDefault()
    return patterns?.filter { it.isNotBlank() }?.map { fs.getPathMatcher("glob:${it.trim()}") } ?: emptyList()
}

internal fun isImportBlacklisted(importFilePath: String, matchers: List<PathMatcher>): Boolean {
    if (matchers.isEmpty()) {
        return false
    }
    val path = FileSystems.getDefault().getPath(importFilePath)
    return matchers.any { it.matches(path) }
}

/**
 * Parsed `[redirect]` rules. `classNames` maps a fully-qualified name (e.g.
 * "com.mojang.old.Name") to its replacement ("net.minecraft.newName"); `fieldNames` maps a field
 * name to its replacement (entries of the form `Class#oldField newField` contribute the field pair).
 */
internal data class RedirectRules(
    val classNames: List<Pair<String, String>>,
    val fieldNames: List<Pair<String, String>>,
) {
    val isEmpty: Boolean get() = classNames.isEmpty() && fieldNames.isEmpty()
}

internal fun buildRedirectRules(entries: List<String>): RedirectRules {
    val classes = mutableListOf<Pair<String, String>>()
    val fields = mutableListOf<Pair<String, String>>()
    for (entry in entries) {
        val tokens = entry.trim().split(Regex("\\s+"))
        when {
            tokens.size == 3 && tokens[0] == "class" -> classes += tokens[1] to tokens[2]
            tokens.size == 3 && tokens[0] == "var" -> {
                val field = tokens[1].substringAfterLast('#', "")
                if (field.isNotEmpty() && field != tokens[2]) fields += field to tokens[2]
            }
            tokens.size == 2 -> classes += tokens[0] to tokens[1]
        }
    }
    return RedirectRules(classes, fields)
}

// Rewrites references at word boundaries. Handles the dotted FQN and the slash form used inside
// resource-path string constants. Applied only to imported sources by the caller.
internal fun applyRedirect(text: String, rules: RedirectRules): String {
    if (rules.isEmpty) return text
    var out = text
    for ((from, to) in rules.classNames) {
        if (from == to) continue
        out = out.replace(Regex("(?<![\\w.$])${Regex.escape(from)}(?![\\w])"), to)
        val slashFrom = Regex.escape(from.replace('.', '/'))
        val slashTo = to.replace('.', '/')
        out = out.replace(Regex("(?<![\\w/])$slashFrom(?![\\w])"), slashTo)
    }
    for ((from, to) in rules.fieldNames) {
        if (from == to) continue
        // Allow a preceding '.' so member accesses (obj.oldField) are rewritten.
        out = out.replace(Regex("(?<![\\w$])${Regex.escape(from)}(?![\\w$])"), to)
    }
    return out
}
