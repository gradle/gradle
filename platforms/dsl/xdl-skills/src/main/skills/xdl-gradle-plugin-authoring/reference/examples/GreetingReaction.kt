// The Kotlin form of the demo reaction — src/main/kotlin/com/example/greeting/GreetingReaction.kt.
// Identical binding + dispatch to the Java version; the difference is the build setup (a Kotlin
// plugin needs the `embedded-kotlin` toolchain alias and a build-wide repository, both declared in
// settings-kotlin.gradle.xdl — see reference/plugin-project.md). See reference/reactions.md.
package com.example.greeting

import java.util.Locale
import org.gradle.api.Project
import org.gradle.api.xdl.Reaction
import org.gradle.api.xdl.ReactionScope

// Reaction<T, C>: facade first (GreetingApp), context second (Project).
class GreetingReaction : Reaction<GreetingApp, Project> {

    // Stateless: declare no properties/fields. Everything arrives via on(...).
    override fun on(data: GreetingApp, context: Project, scope: ReactionScope) {
        val greeting = data.greeting().get()
        val recipient = data.recipient().get()
        // The escaped names read the same from Kotlin: `for` is a Java keyword, so the accessor is
        // for_(), and the record `case` is the interface case_ behind the optional letterCase()
        // (an optional record-typed property => Provider<R>, like every optional leaf).
        // Kotlin's OWN keywords are never escaped — you spell those with backticks instead.
        val occasion = data.for_().get()
        val shout = data.letterCase().map { it.upper().get() }.getOrElse(false)
        val word = if (shout) greeting.uppercase(Locale.ROOT) else greeting
        // A list property arrives as Provider<List<E>>; this one is optional, so supply a fallback. The
        // value is the COMPOSED list (settings seed + build-script append) — see reference/defaults.md.
        val hashtags = data.tags().getOrElse(emptyList()).joinToString("") { " #$it" }
        context.tasks.register("greet") { task ->
            task.doLast { println("$word, $recipient! (for $occasion)$hashtags") }
        }
    }
}
