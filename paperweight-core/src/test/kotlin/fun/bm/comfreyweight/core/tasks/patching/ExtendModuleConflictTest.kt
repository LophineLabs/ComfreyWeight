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
import kotlin.io.path.writeText
import kotlin.test.BeforeTest
import kotlin.test.assertFailsWith
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.gradle.kotlin.dsl.register
import org.junit.jupiter.api.io.TempDir

class ExtendModuleConflictTest : TaskTest() {
    private lateinit var applyTask: ApplyFeaturePatches

    @BeforeTest
    fun setup() {
        val project = setupProject()
        applyTask = project.tasks.register("applyFeaturePatches", ApplyFeaturePatches::class).get()
    }

    @Test
    fun `skips a conflicting extension patch and writes adaptation artifacts`(@TempDir tempDir: Path) {
        val repo = setupDir(tempDir, testInput, "base")
        setupGitRepo(repo.toFile(), "main", "file")
        Git(repo)("config", "core.autocrlf", "false").executeSilently()

        val patches = tempDir.resolve("patches").createDirectories()
        testInput.resolve("patches/0001-Change-a.patch").copyTo(patches.resolve("0001-Change-a.patch"))
        testInput.resolve("patches/0003-Change-b.patch").copyTo(patches.resolve("0003-Change-b.patch"))
        // An extension patch whose context no longer exists -> git am fails (conflict).
        patches.resolve("0004-[ExtendModule] Conflict.patch").writeText(EXTENSION_PATCH)

        val conflicts = tempDir.resolve("conflicts")

        applyTask.repo.set(repo.toFile())
        applyTask.patches.set(patches.toFile())
        applyTask.extendConflictDir.set(conflicts.toFile())
        applyTask.printOutput.set(true)
        applyTask.verbose.set(true)

        // A conflicting extension patch now stops the build so it can be rebased via the fixup task.
        assertFailsWith<PaperweightException> { applyTask.run() }

        val source = repo.resolve("Test.java").readText()
        assertTrue(source.contains("return \"a1\";"), "normal patch 0001 should be applied")
        assertTrue(source.contains("return \"b3\";"), "normal patch 0003 should be applied")
        assertFalse(source.contains("EXT_MARKER"), "conflicting extension patch must not be applied")
        // The failure is retained so the fixup task can pick it up.
        assertTrue(repo.resolve(".git/patch-apply-failed").exists(), "continue state should be recorded")

        // The original extension patch is preserved for adaptation.
        assertTrue(
            conflicts.resolve("patches/0004-[ExtendModule] Conflict.patch").isRegularFile(),
            "original extension patch should be copied into the conflict dir",
        )
        // A record of the skipped patch is written for follow-up processing.
        assertTrue(
            conflicts.resolve("index.txt").readText().contains("0004-[ExtendModule] Conflict.patch"),
            "skipped extension patch should be recorded in index.txt",
        )
    }

    companion object {
        private val testResource: Path = Path.of("src/test/resources/apply_patches/feature_patches")
        private val testInput: Path = testResource.resolve("input")

        private const val EXTENSION_PATCH = """From 0000000000000000000000000000000000000000 Mon Sep 17 00:00:00 2001
From: Ext Author <ext@example.com>
Date: Sun, 20 Oct 2024 09:24:36 +0200
Subject: [PATCH] [ExtendModule] Conflict

diff --git a/Test.java b/Test.java
index 1111111111111111111111111111111111111111..2222222222222222222222222222222222222222 100644
--- a/Test.java
+++ b/Test.java
@@ -1,5 +1,5 @@
 public class Test {
-    public String EXT_MARKER_removed() { return "nope"; }
+    public String EXT_MARKER() { return "ext"; }
 }

"""
    }
}
