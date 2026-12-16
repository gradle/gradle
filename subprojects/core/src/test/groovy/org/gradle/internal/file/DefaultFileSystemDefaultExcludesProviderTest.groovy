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

import org.apache.tools.ant.DirectoryScanner
import org.gradle.BuildListener
import org.gradle.api.initialization.Settings
import org.gradle.api.initialization.files.FileSystemSettings
import org.gradle.api.logging.LogLevel
import org.gradle.api.logging.configuration.WarningMode
import org.gradle.initialization.RootBuildLifecycleListener
import org.gradle.internal.deprecation.DeprecationLogger
import org.gradle.internal.event.AnonymousListenerBroadcast
import org.gradle.internal.event.ListenerManager
import org.gradle.internal.file.excludes.FileSystemDefaultExcludesListener
import org.gradle.internal.file.excludes.GradleDefaultExcludes
import org.gradle.internal.logging.CollectingTestOutputEventListener
import org.gradle.internal.logging.ConfigureLogging
import org.gradle.internal.operations.BuildOperationProgressEventEmitter
import org.gradle.internal.problems.NoOpProblemDiagnosticsFactory
import org.gradle.util.TestUtil
import org.junit.Rule
import spock.lang.Specification

/**
 * Unit coverage for how {@link DefaultFileSystemDefaultExcludesProvider} combines the patterns
 * of several settings scripts, and for the precedence between the settings and the Ant path.
 */
class DefaultFileSystemDefaultExcludesProviderTest extends Specification {

    private static final List<String> BASELINE = GradleDefaultExcludes.DEFAULT_EXCLUDES

    private final CollectingTestOutputEventListener outputEventListener = new CollectingTestOutputEventListener()

    @Rule
    public final ConfigureLogging logging = new ConfigureLogging(outputEventListener)

    private final List<Object> registeredListeners = []
    private final List<List<String>> broadcasts = []

    private DefaultFileSystemDefaultExcludesProvider provider

    def setup() {
        initDeprecationLogger()
        provider = createProvider(registeredListeners)
        afterStart()
    }

    private void initDeprecationLogger() {
        DeprecationLogger.reset()
        DeprecationLogger.init(WarningMode.All, Mock(BuildOperationProgressEventEmitter), TestUtil.problemsService(), new NoOpProblemDiagnosticsFactory().newUnlimitedStream())
    }

    private DefaultFileSystemDefaultExcludesProvider createProvider(List<Object> listeners) {
        def broadcastSource = { List<String> excludes -> broadcasts << excludes } as FileSystemDefaultExcludesListener
        def broadcaster = Mock(AnonymousListenerBroadcast)
        broadcaster.getSource() >> broadcastSource
        def listenerManager = Mock(ListenerManager)
        listenerManager.createAnonymousBroadcaster(FileSystemDefaultExcludesListener) >> broadcaster
        listenerManager.addListener(_) >> { args -> listeners << args[0] }
        return new DefaultFileSystemDefaultExcludesProvider(listenerManager)
    }

    /**
     * The session of a build that a GradleBuild task runs. It gets no {@code afterStart}.
     */
    private NestedSession newSession() {
        def listeners = []
        return new NestedSession(provider: createProvider(listeners), listeners: listeners)
    }

    private class NestedSession {
        DefaultFileSystemDefaultExcludesProvider provider
        List<Object> listeners

        void settingsEvaluated(Map<String, List<String>> patterns = [:]) {
            evaluateSettings(fileSystemWith(patterns), listeners)
        }
    }

    def cleanup() {
        // The provider mutates the process-global Ant DirectoryScanner; reset it so tests don't leak.
        DirectoryScanner.resetDefaultExcludes()
        DeprecationLogger.reset()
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
        noDeprecationWarnings()
    }

    def "settings can remove a built-in exclude"() {
        when:
        settingsEvaluated(included: ["**/.git"])

        then:
        currentExcludes() == baselineMinus("**/.git")
        noDeprecationWarnings()
    }

    def "an included pattern wins over the same excluded pattern"() {
        when:
        settingsEvaluated(excluded: ["**/x", "**/y"], included: ["**/x"])

        then:
        currentExcludes() == baselinePlus("**/y")
        noDeprecationWarnings()
    }

    private Set<String> currentExcludes() {
        provider.currentDefaultExcludes as Set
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

    def "removing every default via the DirectoryScanner clears the set and is deprecated"() {
        when: "an earlier script wipes the Ant default excludes (the legacy 'include everything' idiom)"
        DirectoryScanner.getDefaultExcludes().each { DirectoryScanner.removeDefaultExclude(it) }
        settingsEvaluated()

        then:
        provider.currentDefaultExcludes.isEmpty()
        broadcasts.last().isEmpty()

        and:
        def warnings = deprecationWarnings()
        warnings.size() == 1
        warnings[0].contains("Mutating org.apache.tools.ant.DirectoryScanner default excludes has been deprecated")
    }

    def "patterns from multiple settings scripts add up"() {
        when:
        settingsEvaluated(excluded: ["**/a"], included: ["**/.git"])
        settingsEvaluated(excluded: ["**/b"], included: ["**/.gitignore"])

        then:
        currentExcludes() == baselineMinus("**/.git", "**/.gitignore") + ["**/a", "**/b"]
    }

    def "a later script can re-include a default that an earlier script removed via the Ant path"() {
        when: "an earlier script removes a built-in default by mutating the DirectoryScanner"
        DirectoryScanner.removeDefaultExclude("**/.git")
        settingsEvaluated()

        then:
        !provider.currentDefaultExcludes.contains("**/.git")

        when: "a later script adds it again via the DirectoryScanner"
        DirectoryScanner.addDefaultExclude("**/.git")
        settingsEvaluated()

        then:
        currentExcludes() == BASELINE as Set
    }

    def "a later script can cancel an addition made via the Ant path"() {
        when: "an earlier script adds an exclude by mutating the DirectoryScanner"
        DirectoryScanner.addDefaultExclude("**/x")
        settingsEvaluated()

        then:
        provider.currentDefaultExcludes.contains("**/x")

        when: "a later script removes it again via the DirectoryScanner"
        DirectoryScanner.removeDefaultExclude("**/x")
        settingsEvaluated()

        then: "the earlier addition is cancelled"
        currentExcludes() == BASELINE as Set
    }

    def "when both APIs are used both apply and the DirectoryScanner mutation is deprecated"() {
        when:
        DirectoryScanner.addDefaultExclude("**/fromAnt")
        settingsEvaluated(excluded: ["**/fromSettings"])

        then:
        currentExcludes() == baselinePlus("**/fromAnt", "**/fromSettings")

        and:
        def warnings = deprecationWarnings()
        warnings.size() == 1
        warnings[0].contains("Mutating org.apache.tools.ant.DirectoryScanner default excludes has been deprecated")
    }

    def "the settings win when the DirectoryScanner mutation says the opposite"() {
        when:
        DirectoryScanner.addDefaultExclude("**/x")
        DirectoryScanner.removeDefaultExclude("**/.git")
        settingsEvaluated(excluded: ["**/.git"], included: ["**/x"])

        then:
        currentExcludes() == BASELINE as Set
    }

    def "a build run by a GradleBuild task adds to the patterns of the outer build without a deprecation"() {
        given:
        settingsEvaluated(excluded: ["**/outer"], included: ["**/.git"])

        when:
        def nested = newSession()
        nested.settingsEvaluated(excluded: ["**/nested"])

        then:
        nested.provider.currentDefaultExcludes as Set == (baselineMinus("**/.git") + ["**/outer", "**/nested"]) as Set
        noDeprecationWarnings()
    }

    def "parallel GradleBuild builds keep the patterns of each other"() {
        given:
        def first = newSession()
        def second = newSession()

        when:
        first.settingsEvaluated(excluded: ["**/first"])
        second.settingsEvaluated()

        then:
        second.provider.currentDefaultExcludes as Set == baselinePlus("**/first")
        DirectoryScanner.defaultExcludes as Set == baselinePlus("**/first")
        noDeprecationWarnings()
    }

    def "a DirectoryScanner change that another session saw first still applies and is deprecated once"() {
        given:
        DirectoryScanner.addDefaultExclude("**/fromAnt")

        when:
        newSession().settingsEvaluated()
        then:
        deprecationWarnings().size() == 1

        when: "the logger would report the same deprecation again"
        initDeprecationLogger()
        settingsEvaluated()
        then:
        currentExcludes() == baselinePlus("**/fromAnt")
        deprecationWarnings().size() == 1
    }

    def "restoring from the configuration cache reapplies the stored set"() {
        when:
        provider.updateCurrentDefaultExcludes(baselinePlus("**/restored"))

        then:
        currentExcludes() == baselinePlus("**/restored")
        broadcasts.last() as Set == baselinePlus("**/restored")
    }

    def "a settings script evaluated after a configuration-cache restore stacks on the restored set"() {
        given:
        provider.updateCurrentDefaultExcludes(baselinePlus("**/restored"))

        when:
        settingsEvaluated(excluded: ["**/later"])

        then:
        provider.currentDefaultExcludes.containsAll(["**/restored", "**/later"])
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

    private List<String> deprecationWarnings() {
        outputEventListener.events.findAll { it.logLevel == LogLevel.WARN }*.message
    }

    private void noDeprecationWarnings() {
        assert deprecationWarnings().isEmpty()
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
