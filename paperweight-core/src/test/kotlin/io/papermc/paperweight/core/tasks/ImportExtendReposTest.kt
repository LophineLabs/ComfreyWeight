package io.papermc.paperweight.core.tasks

import io.papermc.paperweight.tasks.TaskTest
import java.nio.file.Path
import kotlin.io.path.createDirectories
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

        // Build a local "remote" repository containing a fabric-style source referencing an old name.
        val remote = tempDir.resolve("remote").createDirectories()
        remote.resolve("carpet").createDirectories()
        remote.resolve("carpet/Mod.java").writeText(
            "package carpet;\n\npublic class Mod {\n    Object o = com.mojang.old.Name.get();\n}\n"
        )
        setupGitRepo(remote.toFile(), "main")

        val conf = tempDir.resolve("comfreyweight.conf")
        conf.writeText(
            "[repos]\ncarpet = " + remote + "@main\n\n[redirect]\nclass com.mojang.old.Name net.minecraft.newName\n\n[extend]\ncarpet = carpetmod\n"
        )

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
}
