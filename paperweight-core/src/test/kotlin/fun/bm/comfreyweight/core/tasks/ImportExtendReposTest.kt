package `fun`.bm.comfreyweight.core.tasks

import io.papermc.paperweight.tasks.TaskTest
import java.nio.file.Path
import kotlin.io.path.isRegularFile
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertTrue
import org.gradle.kotlin.dsl.register
import org.junit.jupiter.api.io.TempDir

class ImportExtendReposTest : TaskTest() {

    @Test
    fun `clones repos then redirects and stamps the imported sources`(@TempDir tempDir: Path) {
        val project = setupProject()

        // Build a local "remote" repository from the fixture sources, which reference an old name.
        val remote = setupDir(tempDir, testInput, "remote")
        setupGitRepo(remote.toFile(), "main")

        // The conf fixture points at that repo through the {{remote}} placeholder.
        val conf = tempDir.resolve("comfreyweight.conf")
        val template = testInput.resolve("comfreyweight.conf").readText()
        conf.writeText(template.replace("{{remote}}", remote.toString()))

        val task = project.tasks.register("importExtendRepos", ImportExtendRepos::class).get()
        task.importConfig.set(conf.toFile())
        task.reposDir.set(tempDir.resolve("repos").toFile())
        task.run()

        val cloned = tempDir.resolve("repos/carpet/carpet/Mod.java")
        assertTrue(cloned.isRegularFile(), "cloned source exists at $cloned")
        val text = cloned.readText()
        assertTrue(text.contains("net.minecraft.newName.get()"), "redirect applied:\n$text")
        assertTrue(text.contains("""@ExtendModule(module = "carpetmod", part = "carpet")"""), "stamped:\n$text")
        assertTrue(text.contains("import fun.bm.morninggloryclip.annotation.ExtendModule;"), "import added:\n$text")
    }

    companion object {
        private val testResource: Path = Path.of("src/test/resources/import_extend_repos")
        private val testInput: Path = testResource.resolve("input")
    }
}
