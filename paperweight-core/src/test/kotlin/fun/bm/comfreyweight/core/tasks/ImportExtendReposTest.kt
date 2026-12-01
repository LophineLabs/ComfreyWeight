package `fun`.bm.comfreyweight.core.tasks

import io.papermc.paperweight.tasks.TaskTest
import io.papermc.paperweight.util.Git
import java.nio.file.Path
import kotlin.io.path.isRegularFile
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.gradle.kotlin.dsl.register
import org.junit.jupiter.api.io.TempDir

class ImportExtendReposTest : TaskTest() {

    @Test
    fun `clones repos then redirects and stamps the imported sources`(@TempDir tempDir: Path) {
        // The import base is resolved against the project dir, so the run stays inside the sandbox.
        val project = setupProject(tempDir)

        // Build a local "remote" repository from the fixture sources, which reference an old name.
        val remote = setupDir(tempDir, testInput, "remote")
        setupGitRepo(remote.toFile(), "main")

        // The conf fixture points at that repo through the {{remote}} placeholder.
        val conf = tempDir.resolve("comfreyweight.conf")
        val template = testInput.resolve("comfreyweight.conf").readText()
        conf.writeText(template.replace("{{remote}}", remote.toString()))

        val task = project.tasks.register("importExtendRepos", ImportExtendRepos::class).get()
        task.importConfig.set(conf.toFile())
        task.run()

        // reposDir is the resolved [settings] importDir the task reports back for downstream tasks.
        val base = task.reposDir.get().asFile.toPath()

        // Only the configured [sources] root is imported, and it keeps its repo-relative layout,
        // landing under <importDir>/<repo path>.
        val imported = base.resolve("carpet/src/main/java/carpet/Mod.java")
        assertTrue(imported.isRegularFile(), "imported source exists at $imported")
        val text = imported.readText()
        assertTrue(text.contains("net.minecraft.newName.get()"), "redirect applied:\n$text")
        assertTrue(text.contains("""@ExtendModule(module = "carpetmod", part = "carpet")"""), "stamped:\n$text")
        assertTrue(text.contains("import fun.bm.morninggloryclip.annotation.ExtendModule;"), "import added:\n$text")

        // Only code is imported; the repo's build files / docs stay out of the tracked tree.
        assertTrue(!base.resolve("carpet/build.gradle").isRegularFile(), "non-source files are not imported")
        assertTrue(!base.resolve("carpet/README.md").isRegularFile(), "non-source files are not imported")
        // The processed tree is the committed base, so it holds no uncommitted diff that would
        // leak into generated carpet patches.
        assertEquals("", Git(base.resolve("carpet"))("status", "--porcelain").getText().trim())
    }

    companion object {
        private val testResource: Path = Path.of("src/test/resources/import_extend_repos")
        private val testInput: Path = testResource.resolve("input")
    }
}
