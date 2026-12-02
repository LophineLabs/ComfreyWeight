package `fun`.bm.comfreyweight.core.config

import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.readLines

/**
 * Parsed view of a ComfreyWeight configuration file. Supports two shapes:
 *
 * 1. A top-level index that lists per-repo config files in apply order:
 * ```
 * [imports]
 * carpet = comfreyweight/carpet.conf
 * tis    = comfreyweight/tis.conf
 * ```
 * 2. A per-repo config file (referenced above) holding its own coordinates and filters:
 * ```
 * [repo]
 * url = https://github.com/gnembon/fabric-carpet.git
 * ref = <commit-sha-or-tag>
 * module = carpet
 * part = carpet
 *
 * [redirect]
 * class <from.fqcn> <to.fqcn>
 *
 * [blacklist]
 * carpet/mixins (the fabric mixin package)
 * ```
 *
 * For backward compatibility, when a file has no `[imports]`, the legacy global `[repos]`
 * (`name = url[@ref]`) plus this file's `[redirect]`/`[blacklist]`/`[extend]` are used as a single scope.
 *
 * Blank lines and lines starting with `#` or `//` are ignored; entries before any section header are
 * dropped. Section names are matched case-insensitively.
 */
class ImportConfig private constructor(
    private val sections: Map<String, List<String>>,
    private val baseDir: Path? = null,
) {
    fun section(name: String): List<String> = sections[normalize(name)] ?: emptyList()

    /** Glob patterns of files that must not be imported (this scope). */
    val blacklist: List<String> get() = section(SECTION_BLACKLIST)

    /** Legacy raw imported repository entries of this file. */
    val repos: List<String> get() = section(SECTION_REPOS)

    /** Ordered `[imports]` entries of a top-level index (`name = relative-config-path`). */
    val imports: List<String> get() = section(SECTION_IMPORTS)

    /** Raw class and variable redirection entries (this scope). */
    val redirect: List<String> get() = section(SECTION_REDIRECT)

    /** Raw `[extend]` entries mapping a slice/part to its owning module (this scope). */
    val extend: List<String> get() = section(SECTION_EXTEND)

    /** Top-level base directory (relative to the project) that imported repos are cloned under; default "undefined". */
    val importDir: String get() = keyInSection(SECTION_SETTINGS, "importDir") ?: "undefined"

    /** Module that owns the given slice/part, resolved from `[extend]`; null when unmapped. */
    fun moduleFor(part: String): String? =
        extend.firstNotNullOfOrNull { line ->
            val pair = line.split('=', ':', limit = 2)
            if (pair.size == 2 && pair[0].trim().equals(part, ignoreCase = true)) pair[1].trim() else null
        }

    /** First `key = value` entry inside a section, used by per-repo `[repo]` metadata. */
    private fun keyInSection(sectionName: String, key: String): String? =
        section(sectionName).firstNotNullOfOrNull { line ->
            val eq = line.indexOf('=')
            if (eq < 0) null else {
                val k = line.substring(0, eq).trim()
                if (k.equals(key, ignoreCase = true)) line.substring(eq + 1).trim().ifEmpty { null } else null
            }
        }

    /** Parse legacy `[repos]` entries of the form `name = url[@ref]`. */
    fun parsedRepos(): List<RepoSpec> = repos.mapNotNull { line ->
        val eq = line.indexOf('=')
        if (eq < 0) return@mapNotNull null
        val name = line.substring(0, eq).trim()
        val value = line.substring(eq + 1).trim()
        if (name.isEmpty() || value.isEmpty()) return@mapNotNull null
        if (value.startsWith("git@")) RepoSpec(name, value, null)
        else {
            val at = value.lastIndexOf('@')
            if (at > 0) RepoSpec(name, value.substring(0, at).trim(), value.substring(at + 1).trim())
            else RepoSpec(name, value, null)
        }
    }

    /**
     * Ordered repositories to import. Preferred: `[imports]` (each `name = <path>` loads that repo's own
     * config file, providing url/ref/module/part plus its redirect & blacklist); declaration order is the
     * import order. Fallback (no `[imports]`): legacy `[repos]` with this file's global redirect/blacklist.
     */
    fun resolvedRepos(): List<RepoSpec> {
        val out = ArrayList<RepoSpec>()
        for (line in imports) {
            val eq = line.indexOf('=')
            if (eq < 0) continue
            val name = line.substring(0, eq).trim()
            val rel = line.substring(eq + 1).trim()
            if (name.isEmpty() || rel.isEmpty()) continue
            val file = resolvePath(rel) ?: continue
            val sub = parse(file.readLines(), file.toAbsolutePath().parent)
            val url = sub.keyInSection(SECTION_REPO, "url") ?: continue
            val ref = sub.keyInSection(SECTION_REPO, "ref")
            val module = sub.keyInSection(SECTION_REPO, "module") ?: name
            val part = sub.keyInSection(SECTION_REPO, "part") ?: name
            val path = sub.keyInSection(SECTION_REPO, "path") ?: name
            val sources = sub.section(SECTION_SOURCES).ifEmpty { listOf("src/main/java") }
            val patchDir = sub.keyInSection(SECTION_REPO, "patchDir")
            out += RepoSpec(name, url, ref, module, part, path, sources, sub.redirect, sub.blacklist, patchDir)
        }
        if (out.isNotEmpty()) return out
        return parsedRepos().map { it.copy(module = moduleFor(it.name) ?: it.name, part = it.name, path = it.name, sources = listOf("src/main/java"), redirect = redirect, blacklist = blacklist) }
    }

    private fun resolvePath(rel: String): Path? {
        // Ensure paths are resolved relative to a consistent base - prefer explicit "/" paths first
        rel.trimStart('/').ifEmpty { return@resolvePath null }
        val abs = try { Path.of(rel) } catch (e: Throwable) { null }
        if (abs != null && abs.exists()) return abs

        // For backward compatibility, also attempt to resolve relative to the file's directory
        baseDir?.let { val p = it.resolve(rel); if (p.exists()) return p }
        return null
    }

    companion object {
        const val SECTION_REPO = "repo"
        const val SECTION_REPOS = "repos"
        const val SECTION_IMPORTS = "imports"
        const val SECTION_REDIRECT = "redirect"
        const val SECTION_BLACKLIST = "blacklist"
        const val SECTION_EXTEND = "extend"
        const val SECTION_SETTINGS = "settings"
        const val SECTION_SOURCES = "sources"

        private fun normalize(name: String) = name.trim().lowercase()

        val EMPTY = ImportConfig(emptyMap(), null)

        fun parse(lines: Iterable<String>, baseDir: Path? = null): ImportConfig {
            val collected = LinkedHashMap<String, MutableList<String>>()
            var current: String? = null
            for (raw in lines) {
                val line = raw.trim()
                if (line.isEmpty() || line.startsWith("#") || line.startsWith("//")) continue
                if (line.startsWith("[") && line.endsWith("]")) {
                    current = normalize(line.substring(1, line.length - 1))
                    collected.getOrPut(current) { mutableListOf() }
                    continue
                }
                current?.let { collected.getValue(it).add(line) }
            }
            return ImportConfig(collected, baseDir)
        }

        fun parse(file: Path): ImportConfig = parse(file.readLines(), file.toAbsolutePath().parent)
    }
}

/**
 * A repository to import. [module] and [part] drive the `@ExtendModule` stamping; [redirect]/[blacklist]
 * are this repository's own scopes. When built from the legacy global form, they carry the top-level values.
 */
data class RepoSpec(
    val name: String,
    val url: String,
    val ref: String?,
    val module: String = name,
    val part: String = name,
    /** Repository subdirectory (relative to the top-level [settings] importDir) where this repo is cloned; default the repo name. */
    val path: String = name,
    /** Source roots (relative to the repo) whose code is imported and merged into the target; multiple merge together. */
    val sources: List<String> = listOf("src/main/java"),
    val redirect: List<String> = emptyList(),
    val blacklist: List<String> = emptyList(),
    /** Directory (relative to the importing project) with tracked patches applied to the imported tree after the base commit. */
    val patchDir: String? = null,
)
