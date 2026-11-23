/*
 * paperweight is a Gradle plugin for the PaperMC project.
 *
 * Copyright (c) 2023 Kyle Wood (DenWav)
 *                    Contributors
 *
 * This library is free software; you can redistribute it and/or
 * modify it under the terms of the GNU Lesser General Public
 * License as published by the Free Software Foundation;
 * version 2.1 only, no later versions.
 *
 * This library is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the GNU
 * Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public
 * License along with this library; if not, write to the Free Software
 * Foundation, Inc., 51 Franklin Street, Fifth Floor, Boston, MA  02110-1301
 * USA
 */

package `fun`.bm.comfreyweight.core.config

import java.nio.file.Path
import kotlin.io.path.readLines

/**
 * Parsed view of the section-based ComfreyWeight configuration file (build-data/comfreyweight.conf).
 *
 * The file groups the data that used to live in the build script into sections:
 *
 * ```
 * # imported repositories / paths (used by the import pipeline)
 * [repos]
 * carpet = https://github.com/gnembon/fabric-carpet.git@master
 *
 * # automatic class and variable name redirection applied at init
 * [redirect]
 * class com.mojang.old.Name net.minecraft.newName
 * var net.minecraft.Foo#oldField newField
 *
 * # files that must never be imported from library sources
 * [blacklist]
 * com.example.brush.*
 * net/minecraft/server/ConfigManager.java
 * ```
 *
 * Blank lines and lines starting with `#` or `//` are ignored. Entries appearing before any
 * section header are dropped. Section names are matched case-insensitively.
 */
class ImportConfig private constructor(private val sections: Map<String, List<String>>) {

    fun section(name: String): List<String> = sections[normalize(name)] ?: emptyList()

    /** Glob patterns of files that must not be imported. */
    val blacklist: List<String> get() = section(SECTION_BLACKLIST)

    /** Raw imported repository/path entries. */
    val repos: List<String> get() = section(SECTION_REPOS)

    /** Raw class and variable redirection entries. */
    val redirect: List<String> get() = section(SECTION_REDIRECT)

    companion object {
        const val SECTION_REPOS = "repos"
        const val SECTION_REDIRECT = "redirect"
        const val SECTION_BLACKLIST = "blacklist"

        private fun normalize(name: String) = name.trim().lowercase()

        val EMPTY = ImportConfig(emptyMap())

        fun parse(lines: Iterable<String>): ImportConfig {
            val collected = LinkedHashMap<String, MutableList<String>>()
            var current: String? = null
            for (raw in lines) {
                val line = raw.trim()
                if (line.isEmpty() || line.startsWith("#") || line.startsWith("//")) {
                    continue
                }
                if (line.startsWith("[") && line.endsWith("]")) {
                    current = normalize(line.substring(1, line.length - 1))
                    collected.getOrPut(current) { mutableListOf() }
                    continue
                }
                // Ignore entries before any section header.
                current?.let { collected.getValue(it).add(line) }
            }
            return ImportConfig(collected)
        }

        fun parse(file: Path): ImportConfig = parse(file.readLines())
    }
}
