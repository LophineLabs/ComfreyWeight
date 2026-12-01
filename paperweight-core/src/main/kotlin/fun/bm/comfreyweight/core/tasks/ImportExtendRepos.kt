package `fun`.bm.comfreyweight.core.tasks

import io.papermc.paperweight.tasks.BaseTask
import io.papermc.paperweight.util.*
import io.papermc.paperweight.util.constants.*
import `fun`.bm.comfreyweight.core.config.ImportConfig
import `fun`.bm.comfreyweight.core.tasks.patching.stampExtendModuleAnnotation
import io.papermc.paperweight.core.tasks.applyRedirect
import io.papermc.paperweight.core.tasks.buildRedirectRules
import java.nio.file.FileSystems
import java.nio.file.Path
import java.nio.file.PathMatcher
import kotlin.io.path.*
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.work.DisableCachingByDefault
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

/**
 * Imports each configured extension repository into a ready-to-add source tree, in `[imports]` order:
 * clone at its ref, apply that repo's own `[redirect]`, drop that repo's `[blacklist]` files, then stamp
 * every remaining class with `@ExtendModule(module = ..., part = ...)` from the repo config.
 *
 * Prefer the per-repo file layout (top-level `[imports]` -> `comfreyweight/<name>.conf`); a legacy
 * single-file `[repos]` + global `[redirect]`/`[blacklist]`/`[extend]` still works via resolvedRepos().
 */
@DisableCachingByDefault(because = "Clones git repositories and rewrites their sources")
abstract class ImportExtendRepos : BaseTask() {

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    @get:Optional
    abstract val importConfig: RegularFileProperty

    /** Base directory (tracked working tree, e.g. <project>/carpet) holding the imported git repos. */
    @get:Internal
    abstract val reposDir: DirectoryProperty

    @get:Input
    abstract val annotationImport: Property<String>

    override fun init() {
        super.init()
        reposDir.convention(layout.projectDirectory.dir("carpet"))
        annotationImport.convention("fun.bm.morninggloryclip.annotation.ExtendModule")
    }

    @TaskAction
    fun run() {
        Git.checkForGit()
        val file = importConfig.pathOrNull ?: run {
            logger.lifecycle("No comfreyweight.conf; skipping import repos")
            return
        }
        val cfg = ImportConfig.parse(file)
        val repos = cfg.resolvedRepos()
        if (repos.isEmpty()) {
            logger.lifecycle("No [imports]/[repos] configured; nothing to import")
            return
        }
        val projectRoot = layout.projectDirectory.asFile.toPath()
        val importBase = projectRoot.resolve(cfg.importDir.trimStart('/'))
        reposDir.set(importBase.toFile())
        importBase.createDirectories()

        for (repo in repos) {
            val ref = repo.ref
            if (ref == null) {
                logger.warn("Skipping ${repo.name}: no ref configured")
                continue
            }
            val dir = importBase.resolve(repo.path).createDirectories()
            val hadRepo = dir.resolve(".git").exists()
            if (!hadRepo) {
                Git(dir)("init", "--quiet").executeSilently(silenceErr = true)
            }
            Git(dir)("remote", "remove", "origin").runSilently(silenceErr = true)
            Git(dir)("remote", "add", "origin", repo.url).executeSilently(silenceErr = true)
            Git(dir)("fetch", "--depth", "1", "origin", ref).executeSilently(silenceErr = true)
            if (hadRepo) {
                // Restore pristine tracked files so redirect/blacklist/stamp are deterministic and idempotent.
                Git(dir)("reset", "--hard", "FETCH_HEAD").executeSilently(silenceErr = true)
                Git(dir)("clean", "-fdx").executeSilently(silenceErr = true)
            } else {
                Git(dir)("checkout", "-f", "FETCH_HEAD").executeSilently(silenceErr = true)
            }

            val rules = buildRedirectRules(repo.redirect)
            val blacklistMatchers = repo.blacklist.mapNotNull { glob ->
                try {
                    FileSystems.getDefault().getPathMatcher("glob:" + glob)
                } catch (e: Throwable) {
                    logger.warn("Invalid [blacklist] glob '" + glob + "' for " + repo.name + ": " + e.message)
                    null
                }
            }
            var rewritten = 0
            var stamped = 0
            var blacklisted = 0
            dir.walk().filter { it.isRegularFile() && it.name.endsWith(".java") }.toList().forEach { source ->
                if (blacklistMatchers.isNotEmpty() && isBlacklisted(source, dir, blacklistMatchers)) {
                    source.deleteIfExists()
                    blacklisted++
                } else {
                    if (!rules.isEmpty) {
                        val original = source.readText()
                        val redirected = applyRedirect(original, rules)
                        if (redirected != original) { source.writeText(redirected); rewritten++ }
                    }
                    if (stampExtendModuleAnnotation(source, repo.module, repo.part, annotationImport.get())) stamped++
                }
            }
            logger.lifecycle("Imported [imports] " + repo.name + "@" + ref + " (module=" + repo.module + ", part=" + repo.part + "): " + rewritten + " redirected, " + stamped + " stamped, " + blacklisted + " blacklisted")
        }
    }
}

private val IMPORT_SOURCE_ROOTS = listOf("/src/main/java/", "/src/client/java/", "/src/common/java/")

/** True when [file] matches a blacklist glob, tested against its source-root-relative and repo-relative paths. */
private fun isBlacklisted(file: Path, repoRoot: Path, matchers: List<PathMatcher>): Boolean {
    for (candidate in blacklistCandidatePaths(file, repoRoot)) {
        if (matchers.any { it.matches(candidate) }) return true
    }
    return false
}

private fun blacklistCandidatePaths(file: Path, repoRoot: Path): List<Path> {
    val normalized = file.toAbsolutePath().toString().replace(java.io.File.separatorChar, '/')
    val result = ArrayList<Path>(IMPORT_SOURCE_ROOTS.size + 1)
    for (marker in IMPORT_SOURCE_ROOTS) {
        val idx = normalized.indexOf(marker)
        if (idx >= 0) {
            val tail = normalized.substring(idx + marker.length).trimStart('/')
            if (tail.isNotEmpty()) result.add(java.nio.file.Paths.get(tail))
        }
    }
    result.add(repoRoot.toAbsolutePath().normalize().relativize(file.toAbsolutePath().normalize()))
    return result
}
