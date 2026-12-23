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

package org.gradle.internal.file

import org.gradle.BuildListener
import org.gradle.api.initialization.Settings
import org.gradle.api.initialization.files.FileSystemSettings
import org.gradle.initialization.RootBuildLifecycleListener
import org.gradle.internal.event.AnonymousListenerBroadcast
import org.gradle.internal.event.ListenerManager
import org.gradle.internal.file.excludes.FileSystemDefaultExcludesListener
import org.gradle.internal.file.excludes.GradleDefaultExcludes
import org.gradle.util.TestUtil
import spock.lang.Specification

/**
 * Unit coverage for how {@link DefaultFileSystemDefaultExcludesProvider} combines the patterns
 * of several settings scripts.
 */
class DefaultFileSystemDefaultExcludesProviderTest extends Specification {

    private static final List<String> BASELINE = GradleDefaultExcludes.DEFAULT_EXCLUDES

    private final FileSystemDefaultExcludesState state = new FileSystemDefaultExcludesState()
    private final List<Object> registeredListeners = []
    private final List<List<String>> broadcasts = []

    private DefaultFileSystemDefaultExcludesProvider provider

    def setup() {
        provider = createProvider(registeredListeners)
        afterStart()
    }

    private DefaultFileSystemDefaultExcludesProvider createProvider(List<Object> listeners) {
        def broadcastSource = { List<String> excludes -> broadcasts << excludes } as FileSystemDefaultExcludesListener
        def broadcaster = Mock(AnonymousListenerBroadcast)
        broadcaster.getSource() >> broadcastSource
        def listenerManager = Mock(ListenerManager)
        listenerManager.createAnonymousBroadcaster(FileSystemDefaultExcludesListener) >> broadcaster
        listenerManager.addListener(_) >> { args -> listeners << args[0] }
        return new DefaultFileSystemDefaultExcludesProvider(listenerManager, state)
    }

    def "starts from the Gradle-owned baseline and broadcasts it"() {
        expect:
        currentExcludes() == BASELINE as Set
        broadcasts.last() as Set == BASELINE as Set
    }

    def "settings can add a custom exclude"() {
        when:
        settingsEvaluated(excluded: ["**/node_modules"])

        then:
        currentExcludes() == baselinePlus("**/node_modules")
        broadcasts.last() as Set == baselinePlus("**/node_modules")
    }

    def "settings can remove a built-in exclude"() {
        when:
        settingsEvaluated(included: ["**/.git"])

        then:
        currentExcludes() == baselineMinus("**/.git")
    }

    def "an included pattern wins over the same excluded pattern"() {
        when:
        settingsEvaluated(excluded: ["**/x", "**/y"], included: ["**/x"])

        then:
        currentExcludes() == baselinePlus("**/y")
    }

    private Set<String> currentExcludes() {
        state.defaultExcludes as Set
    }

    def "an included pattern of one settings script wins over the excluded pattern of another (#description)"() {
        when:
        settingsEvaluated(first)
        settingsEvaluated(second)

        then:
        currentExcludes() == BASELINE as Set

        where:
        description      | first                | second
        "included first" | [included: ["**/x"]] | [excluded: ["**/x"]]
        "excluded first" | [excluded: ["**/x"]] | [included: ["**/x"]]
    }

    def "the patterns cannot be changed after the settings have been evaluated"() {
        given:
        def fileSystem = TestUtil.objectFactory().newInstance(FileSystemSettings)
        evaluateSettings(fileSystem, registeredListeners)

        when:
        fileSystem.excludedPatterns.add("**/late")

        then:
        thrown(IllegalStateException)

        when:
        fileSystem.includedPatterns.add("**/.git")

        then:
        thrown(IllegalStateException)
    }

    def "patterns from multiple settings scripts add up"() {
        when:
        settingsEvaluated(excluded: ["**/a"], included: ["**/.git"])
        settingsEvaluated(excluded: ["**/b"], included: ["**/.gitignore"])

        then:
        currentExcludes() == baselineMinus("**/.git", "**/.gitignore") + ["**/a", "**/b"]
    }

    def "a build run by a GradleBuild task shares its patterns with the outer build"() {
        given:
        settingsEvaluated(excluded: ["**/outer"], included: ["**/.git"])

        when: "the nested build has its own build session, which gets no afterStart"
        def nestedListeners = []
        createProvider(nestedListeners)
        evaluateSettings(fileSystemWith(excluded: ["**/nested"]), nestedListeners)

        then:
        currentExcludes() == (baselineMinus("**/.git") + ["**/outer", "**/nested"]) as Set

        when:
        settingsEvaluated()

        then:
        currentExcludes() == (baselineMinus("**/.git") + ["**/outer", "**/nested"]) as Set
    }

    def "build sessions that change the patterns at the same time publish in the order of their changes"() {
        given:
        def published = Collections.synchronizedList([])
        def otherSession = new Thread({
            state.add(["**/b"] as Set, [] as Set) { published << it }
        })

        when: "another session changes the patterns while this one still publishes"
        state.add(["**/a"] as Set, [] as Set) { excludes ->
            otherSession.start()
            otherSession.join(500)
            published << excludes
        }
        otherSession.join()

        then:
        published == [BASELINE + ["**/a"], BASELINE + ["**/a", "**/b"]]
    }

    def "restoring from the configuration cache reapplies the stored patterns"() {
        given:
        settingsEvaluated(excluded: ["**/stored"], included: ["**/.git"])
        def stored = provider.patterns
        afterStart()

        when:
        provider.restorePatterns(stored)

        then:
        currentExcludes() == baselineMinus("**/.git") + ["**/stored"]
        broadcasts.last() as Set == baselineMinus("**/.git") + ["**/stored"]
    }

    def "an included pattern restored from the configuration cache wins over a pattern excluded later"() {
        given:
        provider.restorePatterns(new FileSystemDefaultExcludesState.Patterns([] as Set, ["**/x"] as Set))

        when:
        settingsEvaluated(excluded: ["**/x"])

        then:
        currentExcludes() == BASELINE as Set
    }

    def "a settings script evaluated after a configuration-cache restore stacks on the restored set"() {
        given:
        provider.restorePatterns(new FileSystemDefaultExcludesState.Patterns(["**/restored"] as Set, ["**/.git"] as Set))

        when:
        settingsEvaluated(excluded: ["**/later"])

        then:
        currentExcludes() == (baselineMinus("**/.git") + ["**/restored", "**/later"]) as Set
    }

    private void afterStart() {
        (registeredListeners.find { it instanceof RootBuildLifecycleListener } as RootBuildLifecycleListener).afterStart()
    }

    /**
     * Drives a {@code settingsEvaluated} callback for a settings script that adds the given
     * {@code excluded} and {@code included} patterns to its file-system settings.
     */
    private void settingsEvaluated(Map<String, List<String>> patterns = [:]) {
        evaluateSettings(fileSystemWith(patterns), registeredListeners)
    }

    private static FileSystemSettings fileSystemWith(Map<String, List<String>> patterns) {
        def fileSystem = TestUtil.objectFactory().newInstance(FileSystemSettings)
        fileSystem.excludedPatterns.addAll(patterns.excluded ?: [])
        fileSystem.includedPatterns.addAll(patterns.included ?: [])
        return fileSystem
    }

    private void evaluateSettings(FileSystemSettings fileSystem, List<Object> listeners) {
        def settings = Mock(Settings) {
            getFileSystem() >> fileSystem
        }
        (listeners.find { it instanceof BuildListener } as BuildListener).settingsEvaluated(settings)
    }

    private static Set<String> baselinePlus(String... extra) {
        def result = new LinkedHashSet<String>(BASELINE)
        result.addAll(extra as List)
        result
    }

    private static Set<String> baselineMinus(String... removed) {
        def result = new LinkedHashSet<String>(BASELINE)
        result.removeAll(removed as List)
        result
    }
}
