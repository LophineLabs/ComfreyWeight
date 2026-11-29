package `fun`.bm.comfreyweight.core.tasks.patching

import io.papermc.paperweight.PaperweightException
import io.papermc.paperweight.core.tasks.patching.ApplyFeaturePatches
import io.papermc.paperweight.tasks.TaskTest
import io.papermc.paperweight.util.Git
import java.nio.file.Path
import kotlin.io.path.copyTo
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.isRegularFile
import kotlin.io.path.readText
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.gradle.kotlin.dsl.register
import org.junit.jupiter.api.io.TempDir

class FixupExtendPatchesTest : TaskTest() {

    private val testInput: Path = Path.of("src/test/resources/apply_patches/feature_patches/input")

    @Test
    fun `fixup rebases an extension patch keeping downstream changes and new classes`(@TempDir tempDir: Path) {
        val project = setupProject()
        val repo = setupDir(tempDir, testInput, "base")
        setupGitRepo(repo.toFile(), "main", "file")
        Git(repo)("config", "core.autocrlf", "false").executeSilently()

        val features = tempDir.resolve("features").createDirectories()
        testInput.resolve("patches/0001-Change-a.patch").copyTo(features.resolve("0001-Change-a.patch"))
        testInput.resolve("patches/0003-Change-b.patch").copyTo(features.resolve("0003-Change-b.patch"))

        // The fixture patch adds a brand-new class (applies cleanly) and changes Test.java on a line a
        // downstream patch already changed (conflicts). The fixup must keep the new class but drop the
        // Test.java change.
        val extend = setupDir(tempDir, testInput, "extend")

        val conflicts = tempDir.resolve("conflicts")

        val applyTask = project.tasks.register("applyFeaturePatches", ApplyFeaturePatches::class).get()
        applyTask.repo.set(repo.toFile())
        applyTask.patches.set(features.toFile())
        applyTask.extendPatches.set(extend.toFile())
        applyTask.extendConflictDir.set(conflicts.toFile())
        applyTask.printOutput.set(true)
        applyTask.verbose.set(true)
        applyTask.fixupTaskName.set("fixupExtendPatches")

        // The conflicting extension patch stops the build.
        assertFailsWith<PaperweightException> { applyTask.run() }
        assertTrue(repo.resolve(".git/patch-apply-failed").exists(), "continue state recorded after conflict")

        val fixupTask = project.tasks.register("fixupExtendPatches", FixupExtendPatches::class).get()
        fixupTask.repo.set(repo.toFile())
        fixupTask.extendPatches.set(extend.toFile())
        fixupTask.extendConflictDir.set(conflicts.toFile())
        fixupTask.printOutput.set(true)
        fixupTask.run()

        val source = repo.resolve("Test.java").readText()
        // Downstream wins on the shared class.
        assertTrue(source.contains("return \"a1\";"), "downstream change should remain")
        assertTrue(source.contains("return \"b3\";"), "downstream change should remain")
        assertFalse(source.contains("aEXT"), "conflicting extension change must be dropped")
        // Classes only the extension defines are kept.
        assertTrue(repo.resolve("NewClass.java").isRegularFile(), "extension-only class should be applied")
        // Failure state cleared.
        assertFalse(repo.resolve(".git/patch-apply-failed").exists(), "continue state cleared after fixup")

        // The rebased template now applies cleanly on a fresh apply.
        applyTask.run()
        val sourceAfter = repo.resolve("Test.java").readText()
        assertFalse(sourceAfter.contains("aEXT"), "re-applied rebased patch should not reintroduce the conflict")
        assertTrue(repo.resolve("NewClass.java").isRegularFile(), "re-applied rebased patch keeps the new class")
    }
}
