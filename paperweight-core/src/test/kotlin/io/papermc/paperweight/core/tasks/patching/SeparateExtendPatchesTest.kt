package io.papermc.paperweight.core.tasks.patching

import io.papermc.paperweight.tasks.TaskTest
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.isRegularFile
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

        // 0002 carries the marker in its file name, 0003 only in its subject (git format-patch
        // mangles the name), 0001 is a normal patch.
        val source = setupDir(tempDir, testInput, "features")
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
        val extend = setupDir(tempDir, testInput, "extend")

        task.sourceDir.set(source.toFile())
        task.extendDir.set(extend.toFile())

        // No extension patches in source -> stale template is removed.
        task.run()

        assertFalse(extend.resolve("[ExtendModule] Stale.patch").exists())
    }

    companion object {
        private val testResource: Path = Path.of("src/test/resources/separate_extend_patches")
        private val testInput: Path = testResource.resolve("input")
    }
}
