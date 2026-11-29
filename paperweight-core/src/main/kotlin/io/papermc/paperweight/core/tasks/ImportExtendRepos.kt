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

import io.papermc.paperweight.tasks.BaseTask
import io.papermc.paperweight.util.*
import io.papermc.paperweight.util.constants.*
import `fun`.bm.comfreyweight.core.config.ImportConfig
import io.papermc.paperweight.core.tasks.patching.stampExtendModuleAnnotation
import kotlin.io.path.*
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.work.DisableCachingByDefault
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

/**
 * Imports the configured extension repositories into a single, ready-to-add source tree:
 * clones each `[repos]` entry at its ref, applies `[redirect]` class/field renaming, then stamps
 * every newly added class with `@ExtendModule(module = ..., part = <repo>)`.
 *
 * This is the entry point for the "import carpet directly, big-mark + redirect, then author our
 * own adaptation patches" model: the cloned tree is added as an extend source set that is excluded
 * from the version-1 (base) compile and included in the full compile, so the clip can disable it
 * per part at runtime.
 *
 * Module for a repo is resolved from `[extend]` (`<repo> = <module>`), falling back to the repo name.
 */
@DisableCachingByDefault(because = "Clones git repositories and rewrites their sources")
abstract class ImportExtendRepos : BaseTask() {

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    @get:Optional
    abstract val importConfig: RegularFileProperty

    @get:OutputDirectory
    abstract val reposDir: DirectoryProperty

    @get:Input
    abstract val annotationImport: Property<String>

    override fun init() {
        super.init()
        reposDir.set(layout.cache.resolve(paperTaskOutput()))
        annotationImport.convention("fun.bm.morninggloryclip.annotation.ExtendModule")
    }

    @TaskAction
    fun run() {
        Git.checkForGit()
        reposDir.path.createDirectories()
        val file = importConfig.pathOrNull ?: run {
            logger.lifecycle("No comfreyweight.conf; skipping import repos")
            return
        }
        val cfg = ImportConfig.parse(file)
        val repos = cfg.parsedRepos()
        if (repos.isEmpty()) {
            logger.lifecycle("No [repos] configured; nothing to import")
            return
        }
        val rules = buildRedirectRules(cfg.redirect)
        val outRoot = reposDir.path
        outRoot.deleteRecursive()
        outRoot.createDirectories()

        for (repo in repos) {
            val ref = repo.ref
            if (ref == null) {
                logger.warn("Skipping [repos] ${repo.name}: no @ref specified")
                continue
            }
            val dir = outRoot.resolve(repo.name).createDirectories()
            Git(dir)("init", "--quiet").executeSilently(silenceErr = true)
            Git(dir)("remote", "remove", "origin").runSilently(silenceErr = true)
            Git(dir)("remote", "add", "origin", repo.url).executeSilently(silenceErr = true)
            Git(dir)("fetch", "--depth", "1", "origin", ref).executeSilently(silenceErr = true)
            Git(dir)("checkout", "-f", "FETCH_HEAD").executeSilently(silenceErr = true)

            val module = cfg.moduleFor(repo.name) ?: repo.name
            var rewritten = 0
            var stamped = 0
            dir.walk().filter { it.isRegularFile() && it.name.endsWith(".java") }.forEach { source ->
                if (!rules.isEmpty) {
                    val original = source.readText()
                    val redirected = applyRedirect(original, rules)
                    if (redirected != original) { source.writeText(redirected); rewritten++ }
                }
                if (stampExtendModuleAnnotation(source, module, repo.name, annotationImport.get())) stamped++
            }
            logger.lifecycle("Imported [repos] ${repo.name}@${ref}: $rewritten redirected, $stamped stamped")
        }
    }
}
