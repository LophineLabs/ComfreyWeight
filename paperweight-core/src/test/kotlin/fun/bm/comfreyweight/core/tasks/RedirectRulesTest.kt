package `fun`.bm.comfreyweight.core.tasks

import io.papermc.paperweight.core.tasks.applyRedirect
import io.papermc.paperweight.core.tasks.buildRedirectRules
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RedirectRulesTest {

    @Test
    fun `parses class and var entries`() {
        val rules = buildRedirectRules(
            listOf(
                "class com.mojang.old.Name net.minecraft.newName",
                "var net.minecraft.newName#oldField newField",
                "a.b.C d.e.F",
            )
        )
        assertEquals(
            listOf("com.mojang.old.Name" to "net.minecraft.newName", "a.b.C" to "d.e.F"),
            rules.classNames,
        )
        assertEquals(listOf("oldField" to "newField"), rules.fieldNames)
        assertTrue(rules.classNames.isNotEmpty())
    }

    @Test
    fun `rewrites dotted fqn, slash resource paths and field accesses`() {
        val rules = buildRedirectRules(
            listOf(
                "class com.mojang.old.Name net.minecraft.newName",
                "var net.minecraft.newName#oldField newField",
            )
        )
        val source = """
            import com.mojang.old.Name;
            class T {
                Object o = other.oldField;
                String p = "com/mojang/old/Name.json";
                Object partial = com.mojang.old.NameExtra.X;
            }
        """.trimIndent()

        val out = applyRedirect(source, rules)

        assertTrue(out.contains("import net.minecraft.newName;"), "import rewritten:\n$out")
        assertTrue(out.contains("other.newField"), "field access rewritten:\n$out")
        assertTrue(out.contains("net/minecraft/newName.json"), "slash resource path rewritten:\n$out")
        // Word-boundary: a longer, different FQN segment must not be partially rewritten.
        assertTrue(out.contains("com.mojang.old.NameExtra.X"), "no partial FQN rewrite:\n$out")
    }

    @Test
    fun `empty rules leave text unchanged`() {
        val text = "class X { com.mojang.old.Name n; }"
        assertEquals(text, applyRedirect(text, buildRedirectRules(emptyList())))
    }
}
