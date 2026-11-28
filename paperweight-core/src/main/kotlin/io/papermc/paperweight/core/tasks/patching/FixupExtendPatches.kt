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

import io.papermc.paperweight.tasks.ControllableOutputTask
import io.papermc.paperweight.util.*
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault

/**
 * Rebases interrupted ExtendModule patches onto the current, already-patched tree after an apply
 * stopped on an extension conflict, then continues applying the remaining extension patches.
 *
 * Resolution rule: when a downstream patch already changed a class that an ExtendModule patch also
 * touches, the downstream change wins and the extension hunks for that class are dropped; classes
 * defined only by the extension are still applied. The ExtendModule template under [extendPatches]
 * is overwritten with the rebased patch so the next apply runs cleanly.
 *
 * Run this after an apply reports a conflicting ExtendModule patch.
 */
@DisableCachingByDefault(because = "Mutates the Git repository and its ExtendModule templates")
abstract class FixupExtendPatches : ControllableOutputTask() {

    @get:OutputDirectory
    abstract val repo: DirectoryProperty

    // Same directory ApplyFeaturePatches reads ExtendModule templates from; rebased patches are
    // written back here so future applies succeed.
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val extendPatches: DirectoryProperty

    @get:Internal
    abstract val extendConflictDir: DirectoryProperty

    @get:Internal
    abstract val fixupTaskName: Property<String>

    override fun init() {
        printOutput.convention(true)
        fixupTaskName.convention(name)
    }

    @TaskAction
    fun run() {
        val taskName = fixupTaskName.orNull ?: name
        FeaturePatchOperations(
            logger = logger,
            continueTaskName = taskName,
            printOutput = printOutput.get(),
            verbose = false,
            extendConflictDir = extendConflictDir.orNull?.path,
            fixupTaskName = taskName,
        ).fixupInterruptedExtension(repo.path, extendPatches.path)
    }
}
