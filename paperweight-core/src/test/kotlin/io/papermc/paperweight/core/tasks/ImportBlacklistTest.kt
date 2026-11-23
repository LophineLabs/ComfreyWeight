package io.papermc.paperweight.core.tasks

import `fun`.bm.comfreyweight.core.config.ImportConfig
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ImportBlacklistTest {

    @Test
    fun `empty blacklist blocks nothing`() {
        assertTrue(buildImportBlacklist(null).isEmpty())
        assertTrue(buildImportBlacklist(emptyList()).isEmpty())
        assertTrue(buildImportBlacklist(listOf("  ")).isEmpty())

        val matchers = buildImportBlacklist(listOf("net/minecraft/**"))
        assertFalse(isImportBlacklisted("com/mojang/Foo.java", emptyList()))
        assertFalse(isImportBlacklisted("com/mojang/Foo.java", matchers))
        assertTrue(isImportBlacklisted("net/minecraft/Foo.java", matchers))
    }

    @Test
    fun `matches by file name across directories`() {
        val matchers = buildImportBlacklist(listOf("**/Secret.java"))
        assertTrue(isImportBlacklisted("net/minecraft/Secret.java", matchers))
        assertTrue(isImportBlacklisted("a/b/c/Secret.java", matchers))
        assertFalse(isImportBlacklisted("net/minecraft/Other.java", matchers))
    }

    @Test
    fun `directory prefix pattern only blocks that subtree`() {
        val matchers = buildImportBlacklist(listOf("net/minecraft/server/**"))
        assertTrue(isImportBlacklisted("net/minecraft/server/Packet.java", matchers))
        assertTrue(isImportBlacklisted("net/minecraft/server/a/B.java", matchers))
        assertFalse(isImportBlacklisted("net/minecraft/client/Packet.java", matchers))
    }

    @Test
    fun `single star does not cross directory separators`() {
        val matchers = buildImportBlacklist(listOf("net/minecraft/*.java"))
        assertTrue(isImportBlacklisted("net/minecraft/Foo.java", matchers))
        assertFalse(isImportBlacklisted("net/minecraft/sub/Foo.java", matchers))
    }

    @Test
    fun `parses sections and ignores comments and leading entries`() {
        val config = ImportConfig.parse(
            listOf(
                "orphan = should be dropped",
                "",
                "# a comment",
                "// another comment",
                "[Repos]",
                "carpet = https://github.com/gnembon/fabric-carpet.git@master",
                "[redirect]",
                "class com.mojang.old.Name net.minecraft.newName",
                "[blacklist]",
                "  **/AutoConfigManager.java  ",
                "com/mojang/brush/**",
            )
        )

        assertEquals(emptyList(), config.section("nonexistent"))
        assertEquals(listOf("carpet = https://github.com/gnembon/fabric-carpet.git@master"), config.repos)
        assertEquals(listOf("class com.mojang.old.Name net.minecraft.newName"), config.redirect)
        assertEquals(listOf("**/AutoConfigManager.java", "com/mojang/brush/**"), config.blacklist)
    }

    @Test
    fun `blacklist entries from parsed config are used for matching`() {
        val config = ImportConfig.parse(listOf("[blacklist]", "**/Secret.java"))
        val matchers = buildImportBlacklist(config.blacklist)
        assertTrue(isImportBlacklisted("net/minecraft/Secret.java", matchers))
        assertFalse(isImportBlacklisted("net/minecraft/Other.java", matchers))
    }
}
