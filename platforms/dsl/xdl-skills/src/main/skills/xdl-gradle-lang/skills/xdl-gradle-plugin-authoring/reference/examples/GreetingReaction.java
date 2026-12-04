// The demo plugin's reaction — src/main/java/com/example/greeting/GreetingReaction.java.
// Reacts to the GreetingApp root in Project context. Bound via the descriptor's `reactions`
// list (com.example.greeting.xdl) because the plugin declares no custom implementationClass.
// See reference/reactions.md.
package com.example.greeting;

import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;
import org.gradle.api.Project;
import org.gradle.api.xdl.Reaction;
import org.gradle.api.xdl.ReactionScope;

// Reaction<T, C>: facade FIRST (GreetingApp — the dispatch target), context SECOND (Project).
public class GreetingReaction implements Reaction<GreetingApp, Project> {

    // Stateless: no instance fields anywhere (enforced at plugin-apply). Everything arrives via on(...).
    @Override
    public void on(GreetingApp data, Project context, ReactionScope scope) {
        // Leaves are Provider<T>; resolve with .get().
        String greeting = data.greeting().get();
        String recipient = data.recipient().get();
        // `for` is a Java keyword, so the accessor is escaped to for_() — the schema property and the
        // key a build script writes both stay `for`. Same rule for the record `case`, whose facade is
        // the interface case_; an optional record-typed property arrives as Provider<R>. See reactions.md §3.
        String occasion = data.for_().get();
        boolean shout = data.letterCase().map(c -> c.upper().get()).getOrElse(false);
        String word = shout ? greeting.toUpperCase(Locale.ROOT) : greeting;
        // A list property arrives as Provider<List<E>>; this one is optional, so supply a fallback. The
        // list a reaction sees is the COMPOSED value — the settings default's seed plus whatever the
        // build script appended — not the literal from any one file. See reference/defaults.md.
        List<String> tags = data.tags().getOrElse(List.of());
        String hashtags = tags.stream().map(tag -> " #" + tag).collect(Collectors.joining());
        context.getTasks().register("greet", task ->
            task.doLast(t -> System.out.println(word + ", " + recipient + "! (for " + occasion + ")" + hashtags)));
    }
}
