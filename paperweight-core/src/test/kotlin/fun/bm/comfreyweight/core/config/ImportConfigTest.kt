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
}
