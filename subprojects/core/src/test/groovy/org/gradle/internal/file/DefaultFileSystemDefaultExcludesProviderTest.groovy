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
import org.gradle.api.InvalidUserDataException
import org.gradle.api.initialization.Settings
import org.gradle.api.initialization.files.FileSystemSettings
import org.gradle.api.tasks.util.internal.PatternSpecFactory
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

    private static final List<String> BASELINE = GradleDefaultExcludes.DEFAULT_EXCLUDES.asList()

    private final List<Object> registeredListeners = []
    private final List<List<String>> broadcasts = []

    private final FileSystemExcludesState state = new FileSystemExcludesState()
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
        // The provider changes process-global state. Reset the state so tests don't leak.
        PatternSpecFactory.INSTANCE.onDefaultExcludesChanged(GradleDefaultExcludes.DEFAULT_EXCLUDES.asList())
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
        settingsEvaluated(disabled: ["**/.git"])

        then:
        currentExcludes() == baselineMinus("**/.git")
    }

    def "a pattern that is both disabled and excluded is excluded"() {
        when:
        settingsEvaluated(disabled: ["**/.git"], excluded: ["**/.git"])

        then:
        currentExcludes() == BASELINE as Set
    }

    def "only built-in patterns can be disabled"() {
        when:
        settingsEvaluated(disabled: ["**/.git", "**/.gti"])

        then:
        def e = thrown(InvalidUserDataException)
        e.message == "Cannot disable default exclude patterns [**/.gti], because they are not built-in patterns. The built-in patterns are [" +
            "**/*~, **/#*#, **/.#*, **/%*%, **/._*, **/CVS, " +
            "**/CVS/**, **/.cvsignore, **/SCCS, **/SCCS/**, **/vssver.scc, **/.svn, " +
            "**/.svn/**, **/.git, **/.git/**, **/.gitattributes, **/.gitignore, **/.gitmodules, " +
            "**/.hg, **/.hg/**, **/.hgignore, **/.hgsub, **/.hgsubstate, **/.hgtags, " +
            "**/.bzr, **/.bzr/**, **/.bzrignore, **/.DS_Store]."
        currentExcludes() == BASELINE as Set
    }

    private Set<String> currentExcludes() {
        provider.currentDefaultExcludes as Set
    }

    def "the last settings script wins (#description)"() {
        when:
        settingsEvaluated(first)
        settingsEvaluated(second)

        then:
        currentExcludes() == expected as Set

        where:
        description     | first                   | second                  | expected
        "excluded last" | [disabled: ["**/.git"]] | [excluded: ["**/.git"]] | BASELINE
        "disabled last" | [excluded: ["**/.git"]] | [disabled: ["**/.git"]] | BASELINE - "**/.git"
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
        fileSystem.disabledDefaultExcludePatterns.add("**/.git")

        then:
        thrown(IllegalStateException)
    }

    def "patterns from multiple settings scripts add up"() {
        when:
        settingsEvaluated(disabled: ["**/.git"], excluded: ["**/a"])
        settingsEvaluated(disabled: ["**/.gitignore"], excluded: ["**/b"])

        then:
        currentExcludes() == baselineMinus("**/.git", "**/.gitignore") + ["**/a", "**/b"]
    }

    def "a build run by a GradleBuild task adds to the patterns of the outer build"() {
        given:
        settingsEvaluated(disabled: ["**/.git"], excluded: ["**/outer"])

        when:
        def nested = newSession()
        nested.settingsEvaluated(excluded: ["**/nested"])

        then:
        nested.provider.currentDefaultExcludes as Set == (baselineMinus("**/.git") + ["**/outer", "**/nested"]) as Set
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
     * {@code excluded} and {@code disabled} patterns to its file-system settings.
     */
    private void settingsEvaluated(Map<String, List<String>> patterns = [:]) {
        evaluateSettings(fileSystemWith(patterns), registeredListeners)
    }

    private static FileSystemSettings fileSystemWith(Map<String, List<String>> patterns) {
        def fileSystem = TestUtil.objectFactory().newInstance(FileSystemSettings)
        fileSystem.disabledDefaultExcludePatterns.addAll(patterns.disabled ?: [])
        fileSystem.excludedPatterns.addAll(patterns.excluded ?: [])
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
