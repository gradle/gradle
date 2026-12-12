/*
 * Copyright 2026 the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package xdl.gradle.sync

import xdl.lsp.manifest.KIND_BUILD_SCRIPTS
import xdl.lsp.manifest.KIND_PLUGIN_SOURCES
import xdl.lsp.manifest.Member
import xdl.lsp.manifest.Multiverse
import xdl.lsp.manifest.ROLE_LIBRARY
import xdl.lsp.manifest.Selector
import xdl.lsp.manifest.Universe

/**
 * The renderings of the `show` command, over a [Multiverse] that [xdl.lsp.manifest.MultiverseRead] decoded: a text
 * tree, and an HTML page with a Mermaid flowchart and a section for each universe.
 *
 * Both renderings show the universes in the order of the manifest's lines, which the writer sorts
 * (`docs/specs/multiverse-manifest.md` §5). In the flowchart, a build is a subgraph, a universe a node, and a fold
 * ([isFold]) a dashed edge. The page loads Mermaid from a content delivery network, and holds the source of the
 * flowchart in a `<details>` element, which a browser shows offline.
 *
 * Deliberate: the program bundles no copy of Mermaid, which would be a third-party dependency.
 */
internal object Show {

    private const val ROOT_BUILD = ":"
    private const val ROOT_PROJECT = ":"

    fun renderTree(mv: Multiverse): String = buildString {
        append("multiverse  ").append(plural(mv.universes.size, "universe"))
            .append(" · ").append(plural(buildCount(mv), "build"))
            .append("  (").append(mv.manifest.name).append(")\n\n")
        mv.universes.forEach { u ->
            append("● ").append(header(u)).append('\n')
            val routing = u.selectors.filterNot { it.isFold }
            val folds = u.selectors.filter { it.isFold }
            val lines = routing.map { selectorLine(it, u) } + folds.map { foldLine(it) } + u.members.map(::memberLine)
            lines.forEachIndexed { i, line ->
                append("  ").append(if (i == lines.lastIndex) "└─ " else "├─ ").append(line).append('\n')
            }
        }
    }.trimEnd() + "\n"

    fun renderHtml(mv: Multiverse): String {
        val universes = mv.universes
        val diagram = mermaid(universes)
        return buildString {
            append("<!DOCTYPE html>\n<html lang=\"en\">\n<head>\n")
            append("<meta charset=\"utf-8\">\n<title>xdl multiverse</title>\n")
            append("<style>\n").append(CSS).append("\n</style>\n")
            append("<script type=\"module\">\n")
            append("import mermaid from 'https://cdn.jsdelivr.net/npm/mermaid@11/dist/mermaid.esm.min.mjs';\n")
            append("mermaid.initialize({ startOnLoad: true, theme: 'neutral' });\n")
            append("</script>\n</head>\n<body>\n")
            append("<h1>xdl multiverse</h1>\n")
            append("<p class=\"summary\">").append(esc(plural(mv.universes.size, "universe")))
                .append(" · ").append(esc(plural(buildCount(mv), "build")))
                .append(" · ").append(esc(mv.manifest.name)).append("</p>\n")
            append("<pre class=\"mermaid\">\n").append(diagram).append("\n</pre>\n")
            append("<details><summary>diagram source</summary>\n<pre>").append(esc(diagram)).append("</pre>\n</details>\n")
            universes.forEach { append(universeSection(it)) }
            append("</body>\n</html>\n")
        }
    }

    /** The number of builds with a universe in [mv], which leaves out a build that the sync skipped. */
    private fun buildCount(mv: Multiverse): Int = mv.universes.map { it.buildPath }.distinct().size

    /**
     * Whether this is a `library` selector, which the renderings show as a fold of the schemas of another project
     * (`docs/specs/multiverse-manifest.md` §4.2).
     */
    private val Selector.isFold: Boolean get() = role == ROLE_LIBRARY

    private fun foldOwner(fold: Selector): String = buildString {
        append(fold.owningBuildPath ?: "?")
        if (fold.owningProjectPath != null && fold.owningProjectPath != ROOT_PROJECT) append(fold.owningProjectPath)
    }

    private fun header(u: Universe): String = buildString {
        append(u.kind).append("  build=").append(u.buildPath)
        if (u.kind == KIND_BUILD_SCRIPTS && u.buildPath == ROOT_BUILD) append("  (root)")
        if (u.projectPath != null) append("  proj=").append(u.projectPath)
    }

    // region Tree pieces
    private fun selectorLine(s: Selector, u: Universe): String {
        val rel = s.root.relativeToOrSelf(u.buildRootDir).invariantSeparatorsPath
        val glob = s.glob.joinToString(",")
        val where = if (rel.isEmpty()) glob else "$rel/$glob"
        return "selector ${s.kind}  $where"
    }

    private fun foldLine(s: Selector): String = "R3← ${foldOwner(s)} schemas (library)"

    private fun memberLine(m: Member): String = buildString {
        append("member ").append(m.documentName)
        if (m.readOnly) append("  [ro]")
        if (m.owner != null) append(' ').append(m.owner)
    }
    // endregion

    // region HTML pieces
    private fun universeSection(u: Universe): String = buildString {
        append("<section>\n<h2>").append(esc(header(u))).append("</h2>\n")
        append("<p class=\"root\">rootDir ").append(esc(u.buildRootDir.invariantSeparatorsPath)).append("</p>\n")
        if (u.selectors.isNotEmpty()) {
            append("<ul class=\"selectors\">\n")
            u.selectors.forEach { s ->
                append("<li>")
                if (s.isFold) {
                    append("R3← <code>").append(esc(foldOwner(s))).append("</code> (library)")
                } else {
                    append("selector <code>").append(esc(s.kind)).append("</code> ")
                        .append(esc(s.root.relativeToOrSelf(u.buildRootDir).invariantSeparatorsPath.ifEmpty { "." }))
                        .append('/').append(esc(s.glob.joinToString(",")))
                }
                append("</li>\n")
            }
            append("</ul>\n")
        }
        if (u.members.isNotEmpty()) {
            append("<table class=\"members\">\n")
            append("<tr><th>document</th><th>role</th><th>readOnly</th><th>owner</th><th>path</th></tr>\n")
            u.members.forEach { m ->
                append("<tr><td>").append(esc(m.documentName)).append("</td><td>").append(esc(m.role))
                    .append("</td><td>").append(m.readOnly).append("</td><td>").append(esc(m.owner ?: "—"))
                    .append("</td><td>").append(esc(m.path.invariantSeparatorsPath)).append("</td></tr>\n")
            }
            append("</table>\n")
        }
        append("</section>\n")
    }

    /**
     * The id of the node of the universe at [index] in the universes that [mermaid] renders.
     *
     * Deliberate: the id is the position of the universe, and not a value of a map keyed by the universe. Such a key
     * is a [Universe], a data class whose equality reads every selector and member.
     */
    private fun nodeId(index: Int): String = "U$index"

    /** Whether [u] is the plugin-sources universe whose schemas [fold] folds in. */
    private fun isFoldSource(u: Universe, fold: Selector): Boolean =
        u.kind == KIND_PLUGIN_SOURCES && u.buildPath == fold.owningBuildPath && u.projectPath == fold.owningProjectPath

    private fun mermaid(universes: List<Universe>): String = buildString {
        val builds = universes.map { it.buildPath }.distinct()
        append("flowchart LR\n")
        builds.forEachIndexed { bi, build ->
            val label = if (build == ROOT_BUILD) ": (root)" else build
            append("  subgraph b").append(bi).append("[\"").append(label).append("\"]\n")
            universes.withIndex().filter { (_, u) -> u.buildPath == build }.forEach { (i, u) ->
                val text = if (u.kind == KIND_PLUGIN_SOURCES && u.projectPath != null) "${u.kind}<br/>${u.projectPath}" else u.kind
                append("    ").append(nodeId(i)).append("([\"").append(text).append("\"])\n")
            }
            append("  end\n")
        }
        // Fold edges
        universes.forEachIndexed { i, u ->
            u.selectors.filter { it.isFold }.forEach { fold ->
                val src = universes.indexOfFirst { isFoldSource(it, fold) }
                if (src >= 0) append("  ").append(nodeId(src)).append(" -.R3 library.-> ").append(nodeId(i)).append('\n')
            }
        }
    }.trimEnd()

    private fun esc(s: String): String =
        s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private val CSS = """
        body { font-family: system-ui, sans-serif; margin: 2rem; color: #1a1a1a; }
        h1 { margin-bottom: 0.2rem; }
        .summary { color: #666; margin-top: 0; }
        .mermaid { background: #fafafa; border: 1px solid #eee; padding: 1rem; border-radius: 6px; }
        section { margin-top: 1.5rem; border-top: 1px solid #eee; padding-top: 0.5rem; }
        h2 { font-size: 1.05rem; font-family: ui-monospace, monospace; }
        .root { color: #888; font-size: 0.85rem; margin: 0.2rem 0; }
        ul.selectors { font-family: ui-monospace, monospace; font-size: 0.85rem; }
        table.members { border-collapse: collapse; font-size: 0.8rem; }
        table.members th, table.members td { border: 1px solid #ddd; padding: 0.2rem 0.5rem; text-align: left; }
        code { background: #f0f0f0; padding: 0 0.2rem; border-radius: 3px; }
        details { margin-top: 0.5rem; color: #666; }
    """.trimIndent()
    // endregion
}
