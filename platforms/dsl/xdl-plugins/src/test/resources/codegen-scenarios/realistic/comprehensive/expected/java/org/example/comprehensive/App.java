package org.example.comprehensive;

import java.util.List;
import java.util.Map;
import org.gradle.api.provider.Provider;
import org.gradle.api.provider.ProviderFactory;
import org.gradle.api.xdl.ConfigurationNode;
import org.gradle.api.xdl.RootFacade;

public interface App extends RootFacade, HasName {
    Provider<Integer> version();

    Provider<List<String>> flags();

    Provider<Map<String, Integer>> env();

    Provider<Map<String, String>> symEnv();

    Provider<List<Dep>> deps();

    Nested main();

    Provider<PackageName> pkg();

    Provider<Level> level();

    Provider<Level> altLevel();

    Provider<List<Level>> levels();

    Provider<Verbosity> verbosity();

    static App from(ConfigurationNode node$, ProviderFactory providers$) {
        return new App.Impl$(node$, providers$);
    }

    final class Impl$ implements App {
        private final Provider<Integer> version$;
        private final Provider<List<String>> flags$;
        private final Provider<Map<String, Integer>> env$;
        private final Provider<Map<String, String>> symEnv$;
        private final Provider<List<Dep>> deps$;
        private final Nested main$;
        private final Provider<PackageName> pkg$;
        private final Provider<Level> level$;
        private final Provider<Level> altLevel$;
        private final Provider<List<Level>> levels$;
        private final Provider<Verbosity> verbosity$;
        private final Provider<String> name$;

        private Impl$(ConfigurationNode node$, ProviderFactory providers$) {
            Integer version$Value = node$.field("version").asInt();
            this.version$ = providers$.provider(() -> version$Value);
            List<String> flags$Value = node$.field("flags").asList(ConfigurationNode::asString);
            this.flags$ = providers$.provider(() -> flags$Value);
            Map<String, Integer> env$Value = node$.field("env").asMap(ConfigurationNode::asString, ConfigurationNode::asInt);
            this.env$ = providers$.provider(() -> env$Value);
            Map<String, String> symEnv$Value = node$.field("symEnv").asMap(ConfigurationNode::asString, ConfigurationNode::asString);
            this.symEnv$ = providers$.provider(() -> symEnv$Value);
            List<Dep> deps$Value = node$.field("deps").asList(n$ -> Dep.from(n$, providers$));
            this.deps$ = providers$.provider(() -> deps$Value);
            this.main$ = Nested.from(node$.field("main"), providers$);
            PackageName pkg$Value = PackageName.from(node$.field("pkg"));
            this.pkg$ = providers$.provider(() -> pkg$Value);
            Level level$Value = Level.from(node$.field("level"));
            this.level$ = providers$.provider(() -> level$Value);
            Level altLevel$Value = node$.findField("altLevel").map(Level::from).orElse(null);
            this.altLevel$ = providers$.provider(() -> altLevel$Value);
            List<Level> levels$Value = node$.field("levels").asList(Level::from);
            this.levels$ = providers$.provider(() -> levels$Value);
            Verbosity verbosity$Value = Verbosity.from(node$.field("verbosity"));
            this.verbosity$ = providers$.provider(() -> verbosity$Value);
            String name$Value = node$.field("name").asString();
            this.name$ = providers$.provider(() -> name$Value);
        }

        @Override public Provider<Integer> version() { return version$; }
        @Override public Provider<List<String>> flags() { return flags$; }
        @Override public Provider<Map<String, Integer>> env() { return env$; }
        @Override public Provider<Map<String, String>> symEnv() { return symEnv$; }
        @Override public Provider<List<Dep>> deps() { return deps$; }
        @Override public Nested main() { return main$; }
        @Override public Provider<PackageName> pkg() { return pkg$; }
        @Override public Provider<Level> level() { return level$; }
        @Override public Provider<Level> altLevel() { return altLevel$; }
        @Override public Provider<List<Level>> levels() { return levels$; }
        @Override public Provider<Verbosity> verbosity() { return verbosity$; }
        @Override public Provider<String> name() { return name$; }
    }
}
