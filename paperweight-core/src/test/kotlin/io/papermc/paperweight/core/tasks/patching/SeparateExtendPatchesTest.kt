package io.papermc.paperweight.core.tasks.patching

import io.papermc.paperweight.tasks.TaskTest
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.isRegularFile
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.gradle.kotlin.dsl.register
import org.junit.jupiter.api.io.TempDir

class SeparateExtendPatchesTest : TaskTest() {

    @Test
    fun `moves ExtendModule patches out of the normal patches dir`(@TempDir tempDir: Path) {
        val project = setupProject()
        val task = project.tasks.register("separateExtendPatches", SeparateExtendPatches::class).get()

        val source = tempDir.resolve("features").createDirectories()
        source.resolve("0001-Normal.patch").writeText("Subject: [PATCH] Normal change\n\ndiff --git a/x b/x\n")
        source.resolve("0002-[ExtendModule] Foo.patch").writeText("Subject: [PATCH] [ExtendModule] Foo\n\ndiff --git a/x b/x\n")
        // Only the subject carries the marker (file name was mangled by git format-patch).
        source.resolve("0003-Add-bar.patch").writeText("Subject: [PATCH] [ExtendModule] Add bar\n\ndiff --git a/x b/x\n")

        val extend = tempDir.resolve("extend")
        task.sourceDir.set(source.toFile())
        task.extendDir.set(extend.toFile())

        task.run()

        // Normal patch stays; both extension patches are moved (by file name and by subject).
        assertTrue(source.resolve("0001-Normal.patch").isRegularFile())
        assertFalse(source.resolve("0002-[ExtendModule] Foo.patch").exists())
        assertFalse(source.resolve("0003-Add-bar.patch").exists())
        assertTrue(extend.resolve("0002-[ExtendModule] Foo.patch").isRegularFile())
        assertTrue(extend.resolve("0003-Add-bar.patch").isRegularFile())
    }

    @Test
    fun `re-running clears stale templates`(@TempDir tempDir: Path) {
        val project = setupProject()
        val task = project.tasks.register("separateExtendPatches", SeparateExtendPatches::class).get()

        val source = tempDir.resolve("features").createDirectories()
        val extend = tempDir.resolve("extend").createDirectories()
        extend.resolve("[ExtendModule] Stale.patch").writeText("Subject: [PATCH] [ExtendModule] Stale\n\n")

        task.sourceDir.set(source.toFile())
        task.extendDir.set(extend.toFile())

        // No extension patches in source -> stale template is removed.
        task.run()

        assertFalse(extend.resolve("[ExtendModule] Stale.patch").exists())
    }
}
