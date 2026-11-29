package io.papermc.paperweight.core.tasks.patching

import io.papermc.paperweight.tasks.TaskTest
import java.nio.file.Path
import kotlin.io.path.createFile
import kotlin.io.path.name
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.jupiter.api.io.TempDir

class ExtendModulePatchOrderingTest : TaskTest() {

    @Test
    fun `detects the extend module marker with and without numeric prefix`() {
        assertTrue(Path.of("0002-[ExtendModule] Foo.patch").isExtendModulePatch())
        assertTrue(Path.of("[ExtendModule] Foo.patch").isExtendModulePatch())
        assertTrue(Path.of("[Extend Module] Foo.patch").isExtendModulePatch())
        assertTrue(Path.of("0003-[extendmodule]-Bar.patch").isExtendModulePatch())

        assertFalse(Path.of("0001-Change-a.patch").isExtendModulePatch())
        // A number-like segment only counts when it is all digits.
        assertFalse(Path.of("foo-[ExtendModule] Bar.patch").isExtendModulePatch())
    }

    @Test
    fun `detects the marker from the patch subject when the file name lacks it`(@TempDir tempDir: Path) {
        // git format-patch strips the [ExtendModule] brackets from the file name, so only the
        // subject carries the marker in these two fixtures.
        val bySubject = setupFile(tempDir, testInput, "0004-Add-foo.patch")
        assertTrue(bySubject.isExtendModulePatch())

        val normal = setupFile(tempDir, testInput, "0005-Normal.patch")
        assertFalse(normal.isExtendModulePatch())
    }

    @Test
    fun `extend module patches are loaded last regardless of file name ordering`(@TempDir dir: Path) {
        val names = listOf(
            "[ExtendModule] zzz.patch",
            "0002-b.patch",
            "0001-a.patch",
            "0003-[ExtendModule] c.patch",
        )
        names.forEach { dir.resolve(it).createFile() }

        val ordered = loadPatchFiles(dir).map { it.name }
        assertEquals(
            listOf(
                "0001-a.patch",
                "0002-b.patch",
                "0003-[ExtendModule] c.patch",
                "[ExtendModule] zzz.patch",
            ),
            ordered,
        )
    }

    companion object {
        private val testResource: Path = Path.of("src/test/resources/extend_module_patch_ordering")
        private val testInput: Path = testResource.resolve("input")
    }
}
