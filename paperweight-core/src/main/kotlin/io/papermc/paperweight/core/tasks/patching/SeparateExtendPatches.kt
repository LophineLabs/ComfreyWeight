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

package io.papermc.paperweight.core.tasks.patching

import io.papermc.paperweight.tasks.BaseTask
import io.papermc.paperweight.util.*
import kotlin.io.path.*
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault

/**
 * Separates [ExtendModule] feature patches from normal ones at generation time.
 *
 * After a feature-patch rebuild, the ExtendModule-marked patches (see [isExtendModulePatch]) are
 * moved out of the normal patches directory into [extendDir]. That directory acts as the template
 * / secondary-patch carrier: it is applied last, after all downstream patches, and holds the
 * rebased adaptation once a conflict has been resolved.
 */
@DisableCachingByDefault(because = "Moves patch files between directories based on repository content")
abstract class SeparateExtendPatches : BaseTask() {

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val sourceDir: DirectoryProperty

    @get:OutputDirectory
    abstract val extendDir: DirectoryProperty

    @TaskAction
    fun run() {
        val source = sourceDir.orNull?.path ?: return
        if (!source.exists()) {
            return
        }
        val extend = extendDir.path.createDirectories()

        // The extend dir is fully regenerated from the source each run; clear stale templates
        // so patches that are no longer marked ExtendModule do not linger.
        extend.useDirectoryEntries("*.patch") { it.toList() }.forEach { it.deleteForcefully() }

        val extendPatches = source.useDirectoryEntries("*.patch") { it.toList() }
            .filter { it.isExtendModulePatch() }

        for (patch in extendPatches) {
            patch.moveTo(extend.resolve(patch.fileName.toString()), overwrite = true)
        }

        if (extendPatches.isNotEmpty()) {
            logger.lifecycle("Separated ${extendPatches.size} ExtendModule patch(es) into $extend")
        }
    }
}
