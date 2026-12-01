package `fun`.bm.comfreyweight.core.config

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ImportConfigTest {

    @Test
    fun `parses repos with optional refs`() {
        val cfg = ImportConfig.parse(
            listOf(
                "[repos]",
                "carpet = https://github.com/gnembon/fabric-carpet.git@master",
                "tis = https://github.com/TISUnion/Carpet-TIS-Addition.git",
                "ssh = git@github.com:x/y.git",
            )
        )
        val repos = cfg.parsedRepos()
        assertEquals(
            RepoSpec("carpet", "https://github.com/gnembon/fabric-carpet.git", "master"),
            repos[0],
        )
        assertEquals(RepoSpec("tis", "https://github.com/TISUnion/Carpet-TIS-Addition.git", null), repos[1])
        // scp-style git@ URLs are not split on their internal '@'.
        assertEquals(RepoSpec("ssh", "git@github.com:x/y.git", null), repos[2])
    }

    @Test
    fun `extend maps part to module`() {
        val cfg = ImportConfig.parse(listOf("[extend]", "core = carpet", "fakeplayer : leaves"))
        assertEquals("carpet", cfg.moduleFor("core"))
        assertEquals("leaves", cfg.moduleFor("fakeplayer"))
        assertNull(cfg.moduleFor("missing"))
    }

    @Test
    fun `entries before any section are dropped`() {
        val cfg = ImportConfig.parse(listOf("ignored = value", "[blacklist]", "com.example.*"))
        assertEquals(listOf("com.example.*"), cfg.blacklist)
        assertEquals(0, cfg.parsedRepos().size)
    }

    @Test
    fun `imports resolves per-repo config files in declaration order`() {
        val dir = java.nio.file.Files.createTempDirectory("cw-imports")
        val sub = dir.resolve("comfreyweight")
        java.nio.file.Files.createDirectories(sub)
        java.nio.file.Files.writeString(sub.resolve("carpet.conf"), buildString {
            appendLine("[repo]")
            appendLine("url = https://example.com/carpet.git")
            appendLine("ref = abc123")
            appendLine("module = carpet")
            appendLine("part = fabric-carpet")
            appendLine("[blacklist]")
            appendLine("carpet/mixins")
        })
        java.nio.file.Files.writeString(sub.resolve("scarpet.conf"), buildString {
            appendLine("[repo]")
            appendLine("url = https://example.com/scarpet.git")
            appendLine("ref = def456")
            appendLine("module = carpet")
        })
        val main = dir.resolve("comfreyweight.conf")
        java.nio.file.Files.writeString(main, buildString {
            appendLine("[imports]")
            appendLine("carpet = comfreyweight/carpet.conf")
            appendLine("scarpet = comfreyweight/scarpet.conf")
        })
        val repos = ImportConfig.parse(main).resolvedRepos()
        assertEquals(2, repos.size)
        assertEquals("abc123", repos[0].ref)
        assertEquals("fabric-carpet", repos[0].part)
        assertEquals(listOf("carpet/mixins"), repos[0].blacklist)
        assertEquals("def456", repos[1].ref)
        assertEquals("carpet", repos[1].module)
        assertEquals("scarpet", repos[1].part) // part falls back to the repo name
    }
}
