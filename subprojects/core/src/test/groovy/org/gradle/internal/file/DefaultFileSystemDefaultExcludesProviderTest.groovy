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
        DeprecationLogger.reset()
        DeprecationLogger.init(WarningMode.All, Mock(BuildOperationProgressEventEmitter), TestUtil.problemsService(), new NoOpProblemDiagnosticsFactory().newUnlimitedStream())

        def broadcastSource = { List<String> excludes -> broadcasts << excludes } as FileSystemDefaultExcludesListener
        def broadcaster = Mock(AnonymousListenerBroadcast)
        broadcaster.getSource() >> broadcastSource
        def listenerManager = Mock(ListenerManager)
        listenerManager.createAnonymousBroadcaster(FileSystemDefaultExcludesListener) >> broadcaster
        listenerManager.addListener(_) >> { args -> registeredListeners << args[0] }

        provider = new DefaultFileSystemDefaultExcludesProvider(listenerManager)
        afterStart()
    }

    def cleanup() {
        // The provider mutates the process-global Ant DirectoryScanner; reset it so tests don't leak.
        DirectoryScanner.resetDefaultExcludes()
        DeprecationLogger.reset()
    }

    def "starts from the Gradle-owned baseline and broadcasts it"() {
        expect:
        provider.currentDefaultExcludes as Set == BASELINE as Set
        broadcasts.last() as Set == BASELINE as Set
    }

    def "settings can add a custom exclude"() {
        when:
        settingsEvaluated(excluded: ["**/node_modules"])

        then:
        provider.currentDefaultExcludes as Set == baselinePlus("**/node_modules")
        broadcasts.last() as Set == baselinePlus("**/node_modules")
        noDeprecationWarnings()
    }

    def "settings can remove a built-in exclude"() {
        when:
        settingsEvaluated(included: ["**/.git"])

        then:
        !provider.currentDefaultExcludes.contains("**/.git")
        provider.currentDefaultExcludes as Set == baselineMinus("**/.git")
        noDeprecationWarnings()
    }

    def "leaving the settings excludes at their default is not treated as a customization"() {
        when:
        settingsEvaluated()

        then:
        provider.currentDefaultExcludes as Set == BASELINE as Set
        noDeprecationWarnings()
    }

    def "an included pattern wins over the same excluded pattern"() {
        when:
        settingsEvaluated(excluded: ["**/x", "**/y"], included: ["**/x"])

        then:
        provider.currentDefaultExcludes as Set == baselinePlus("**/y")
        noDeprecationWarnings()
    }

    def "an included pattern of one settings script wins over the excluded pattern of another (#description)"() {
        when:
        settingsEvaluated(first)
        settingsEvaluated(second)

        then:
        provider.currentDefaultExcludes as Set == BASELINE as Set

        where:
        description      | first                | second
        "included first" | [included: ["**/x"]] | [excluded: ["**/x"]]
        "excluded first" | [excluded: ["**/x"]] | [included: ["**/x"]]
    }

    def "the patterns cannot be changed after the settings have been evaluated"() {
        given:
        def fileSystem = TestUtil.objectFactory().newInstance(FileSystemSettings)
        settingsEvaluated(fileSystem)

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

    def "additions from multiple settings scripts stack"() {
        when:
        settingsEvaluated(excluded: ["**/a"])
        settingsEvaluated(excluded: ["**/b"])

        then:
        provider.currentDefaultExcludes.containsAll(["**/a", "**/b"])
        provider.currentDefaultExcludes as Set == baselinePlus("**/a", "**/b")
    }

    def "removals from multiple settings scripts stack"() {
        when: "an earlier script removes a built-in default"
        settingsEvaluated(included: ["**/.git"])

        then:
        !provider.currentDefaultExcludes.contains("**/.git")

        when: "a later script customizes something else"
        settingsEvaluated(included: ["**/.gitignore"])

        then: "both removals are in effect"
        !provider.currentDefaultExcludes.contains("**/.git")
        !provider.currentDefaultExcludes.contains("**/.gitignore")

        when: "a later script only adds an exclude"
        settingsEvaluated(excluded: ["**/keep"])

        then: "the earlier removals stay in effect"
        !provider.currentDefaultExcludes.contains("**/.git")
        !provider.currentDefaultExcludes.contains("**/.gitignore")
        provider.currentDefaultExcludes.contains("**/keep")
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
        provider.currentDefaultExcludes.contains("**/.git")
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
        !provider.currentDefaultExcludes.contains("**/x")
        provider.currentDefaultExcludes as Set == BASELINE as Set
    }

    def "mutating the DirectoryScanner alone is honored but deprecated"() {
        when:
        DirectoryScanner.addDefaultExclude("**/antOnly")
        settingsEvaluated()

        then:
        provider.currentDefaultExcludes.contains("**/antOnly")

        and:
        def warnings = deprecationWarnings()
        warnings.size() == 1
        warnings[0].contains("Mutating org.apache.tools.ant.DirectoryScanner default excludes has been deprecated")
    }

    def "when both APIs are used both apply and the DirectoryScanner mutation is deprecated"() {
        when:
        DirectoryScanner.addDefaultExclude("**/fromAnt")
        settingsEvaluated(excluded: ["**/fromSettings"])

        then:
        provider.currentDefaultExcludes as Set == baselinePlus("**/fromAnt", "**/fromSettings")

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
        provider.currentDefaultExcludes as Set == BASELINE as Set
    }

    def "restoring from the configuration cache reapplies the stored set"() {
        when:
        provider.updateCurrentDefaultExcludes(baselinePlus("**/restored"))

        then:
        provider.currentDefaultExcludes as Set == baselinePlus("**/restored")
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

    def "a later script can add a pattern again after the Ant path added and removed it"() {
        when:
        DirectoryScanner.addDefaultExclude("**/x")
        settingsEvaluated()
        DirectoryScanner.removeDefaultExclude("**/x")
        settingsEvaluated()

        then:
        !provider.currentDefaultExcludes.contains("**/x")

        when: "a later script excludes the pattern through the settings"
        settingsEvaluated(excluded: ["**/x"])

        then:
        provider.currentDefaultExcludes.contains("**/x")
    }

    private void afterStart() {
        (registeredListeners.find { it instanceof RootBuildLifecycleListener } as RootBuildLifecycleListener).afterStart()
    }

    /**
     * Drives a {@code settingsEvaluated} callback for a settings script that adds the given
     * {@code excluded} and {@code included} patterns to its file-system settings.
     */
    private void settingsEvaluated(Map<String, List<String>> patterns = [:]) {
        def fileSystem = TestUtil.objectFactory().newInstance(FileSystemSettings)
        fileSystem.excludedPatterns.addAll(patterns.excluded ?: [])
        fileSystem.includedPatterns.addAll(patterns.included ?: [])
        settingsEvaluated(fileSystem)
    }

    private void settingsEvaluated(FileSystemSettings fileSystem) {
        def settings = Mock(Settings) {
            getFileSystem() >> fileSystem
        }
        (registeredListeners.find { it instanceof BuildListener } as BuildListener).settingsEvaluated(settings)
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
