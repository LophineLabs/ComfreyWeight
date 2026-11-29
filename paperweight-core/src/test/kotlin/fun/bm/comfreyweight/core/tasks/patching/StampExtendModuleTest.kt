package `fun`.bm.comfreyweight.core.tasks.patching

import io.papermc.paperweight.tasks.TaskTest
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.gradle.kotlin.dsl.register
import org.junit.jupiter.api.io.TempDir

class StampExtendModuleTest : TaskTest() {

    private val barPatch = """From 0000000000000000000000000000000000000000 Mon Sep 17 00:00:00 2001
From: A <a@example.com>
Date: Sun, 20 Oct 2024 09:24:36 +0200
Subject: [PATCH] [ExtendModule] part=core Add bar

diff --git a/foo/Bar.java b/foo/Bar.java
new file mode 100644
index 0000000000000000000000000000000000000000..1111111111111111111111111111111111111111
--- /dev/null
+++ b/foo/Bar.java
@@ -0,0 +1,3 @@
+package foo;
+
+public class Bar {

"""

    @Test
    fun `stamps added classes using the extend part to module mapping`(@TempDir tempDir: Path) {
        val project = setupProject()
        val task = project.tasks.register("stampExtendModule", StampExtendModule::class).get()

        val source = tempDir.resolve("src").createDirectories()
        val foo = source.resolve("foo").createDirectories()
        foo.resolve("Bar.java").writeText("package foo;\n\npublic class Bar {\n}\n")

        val extend = tempDir.resolve("extend").createDirectories()
        extend.resolve("0001-Add-bar.patch").writeText(barPatch)

        tempDir.resolve("conf.conf").writeText("[extend]\ncore = carpet\n")

        task.sourceDir.set(source.toFile())
        task.extendPatchDir.set(extend.toFile())
        task.importConfig.set(tempDir.resolve("conf.conf").toFile())
        task.run()

        val result = foo.resolve("Bar.java").readText()
        assertTrue(result.contains("import fun.bm.morninggloryclip.annotation.ExtendModule;"), "import added:\n$result")
        assertTrue(result.contains("""@ExtendModule(module = "carpet", part = "core")"""), "annotation added:\n$result")
        // Annotation sits directly above the type declaration.
        val lines = result.lines()
        val typeLine = lines.indexOfFirst { it.startsWith("public class Bar") }
        assertEquals("@ExtendModule(module = \"carpet\", part = \"core\")", lines[typeLine - 1])

        // Idempotent: running again does not duplicate the annotation.
        task.run()
        assertEquals(1, foo.resolve("Bar.java").readText().lines().count { it.startsWith("@ExtendModule") })
    }
}
