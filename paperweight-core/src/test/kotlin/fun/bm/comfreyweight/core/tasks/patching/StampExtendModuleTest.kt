package `fun`.bm.comfreyweight.core.tasks.patching

import io.papermc.paperweight.tasks.TaskTest
import java.nio.file.Path
import kotlin.io.path.readText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.gradle.kotlin.dsl.register
import org.junit.jupiter.api.io.TempDir

class StampExtendModuleTest : TaskTest() {

    @Test
    fun `stamps added classes using the extend part to module mapping`(@TempDir tempDir: Path) {
        val project = setupProject()
        val task = project.tasks.register("stampExtendModule", StampExtendModule::class).get()

        // The patch declares `part=core`, the conf maps that part to the `carpet` module.
        val source = setupDir(tempDir, testInput, "src")
        val foo = source.resolve("foo")
        val extend = setupDir(tempDir, testInput, "extend")
        val conf = setupFile(tempDir, testInput, "comfreyweight.conf")

        task.sourceDir.set(source.toFile())
        task.extendPatchDir.set(extend.toFile())
        task.importConfig.set(conf.toFile())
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

    companion object {
        private val testResource: Path = Path.of("src/test/resources/stamp_extend_module")
        private val testInput: Path = testResource.resolve("input")
    }
}
