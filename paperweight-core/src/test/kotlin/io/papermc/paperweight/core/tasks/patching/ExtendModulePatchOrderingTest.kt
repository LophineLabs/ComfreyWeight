package io.papermc.paperweight.core.tasks.patching

import java.nio.file.Path
import kotlin.io.path.createFile
import kotlin.io.path.name
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.jupiter.api.io.TempDir

class ExtendModulePatchOrderingTest {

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
    fun `detects the marker from the patch subject when the file name lacks it`(@TempDir dir: Path) {
        // git format-patch strips the [ExtendModule] brackets from the file name, so only the
        // subject carries the marker here.
        val bySubject = dir.resolve("0004-Add-foo.patch")
        bySubject.writeText("From 0000000000000000000000000000000000000000 Mon Sep 17 00:00:00 2001\nSubject: [PATCH 1/1] [ExtendModule] Add foo\n\ndiff --git a/x b/x\n")
        assertTrue(bySubject.isExtendModulePatch())

        val normal = dir.resolve("0005-Normal.patch")
        normal.writeText("From 0000000000000000000000000000000000000000 Mon Sep 17 00:00:00 2001\nSubject: [PATCH 1/1] Normal change\n\ndiff --git a/x b/x\n")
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
}
