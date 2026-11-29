package `fun`.bm.comfreyweight.core.tasks

import io.papermc.paperweight.tasks.TaskTest
import java.nio.file.Path
import kotlin.io.path.readText
import kotlin.test.Test
import kotlin.test.assertTrue
import org.gradle.kotlin.dsl.register
import org.junit.jupiter.api.io.TempDir

class GenerateRedirectDraftTest : TaskTest() {

    @Test
    fun `proposes reference redirects and skips owned and external classes`(@TempDir tempDir: Path) {
        val project = setupProject()
        // Both source trees are plain fixture directories under the test resources.
        val target = setupDir(tempDir, testInput, "target")
        val imported = setupDir(tempDir, testInput, "imported")

        val draft = tempDir.resolve("draft.txt")
        val task = project.tasks.register("generateRedirectDraft", GenerateRedirectDraft::class).get()
        task.importedSourcesDir.set(imported.toFile())
        task.targetSourcesDir.set(target.toFile())
        task.outputDraft.set(draft.toFile())
        task.run()

        val text = draft.readText()
        assertTrue(text.contains("class net.legacy.MinecraftServer net.minecraft.server.MinecraftServer"), "unique ref:\n$text")
        assertTrue(text.contains("# ambiguous net.legacy.Block"), "ambiguous ref flagged:\n$text")
        assertTrue(!text.contains("carpet.helper.Owned"), "owned class not redirected:\n$text")
        assertTrue(!text.contains("java.util.List"), "external not redirected:\n$text")
    }

    companion object {
        private val testResource: Path = Path.of("src/test/resources/generate_redirect_draft")
        private val testInput: Path = testResource.resolve("input")
    }
}
