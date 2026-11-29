package `fun`.bm.comfreyweight.core.tasks

import io.papermc.paperweight.tasks.TaskTest
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertTrue
import org.gradle.kotlin.dsl.register
import org.junit.jupiter.api.io.TempDir

class GenerateRedirectDraftTest : TaskTest() {

    private fun writeAt(root: Path, rel: String, text: String) {
        val f = root.resolve(rel)
        f.parent.createDirectories()
        f.writeText(text)
    }

    @Test
    fun `proposes reference redirects and skips owned and external classes`(@TempDir tempDir: Path) {
        val project = setupProject()
        val target = tempDir.resolve("target")
        writeAt(target, "net/minecraft/server/MinecraftServer.java", "package net.minecraft.server;\npublic class MinecraftServer {}\n")
        writeAt(target, "a/Block.java", "package a;\npublic class Block {}\n")
        writeAt(target, "b/Block.java", "package b;\npublic class Block {}\n")

        val imported = tempDir.resolve("imported")
        writeAt(imported, "carpet/Mod.java", (
            "package carpet;\n" +
            "import net.legacy.MinecraftServer;\n" +
            "import net.legacy.Block;\n" +
            "import carpet.helper.Owned;\n" +
            "import java.util.List;\n" +
            "public class Mod {}\n"
        ))
        writeAt(imported, "carpet/helper/Owned.java", "package carpet.helper;\npublic class Owned {}\n")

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
}
