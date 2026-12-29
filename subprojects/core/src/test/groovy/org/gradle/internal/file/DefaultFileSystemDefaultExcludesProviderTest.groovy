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
import org.gradle.api.internal.GradleInternal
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
import org.gradle.util.Path
import org.gradle.util.TestUtil
import org.junit.Rule
import spock.lang.Specification

/**
 * Covers how {@link DefaultFileSystemDefaultExcludesProvider} resolves the default excludes of each build
 * from the built-in excludes, the changes to the {@link DirectoryScanner} and the patterns of the build.
 */
class DefaultFileSystemDefaultExcludesProviderTest extends Specification {

    private static final Path ROOT = Path.ROOT
    private static final Path OTHER = Path.path(":other")

    private static final List<String> BASELINE = GradleDefaultExcludes.DEFAULT_EXCLUDES

    private final CollectingTestOutputEventListener outputEventListener = new CollectingTestOutputEventListener()

    @Rule
    public final ConfigureLogging logging = new ConfigureLogging(outputEventListener)

    private final List<Object> registeredListeners = []
    private final List<List<String>> sharedBroadcasts = []
    private final List<List<String>> snapshotBroadcasts = []

    private final BuildInvocationDefaultExcludes invocation = new BuildInvocationDefaultExcludes()
    private DefaultFileSystemDefaultExcludesProvider provider

    def setup() {
        DeprecationLogger.reset()
        DeprecationLogger.init(WarningMode.All, Mock(BuildOperationProgressEventEmitter), TestUtil.problemsService(), new NoOpProblemDiagnosticsFactory().newUnlimitedStream())

        def broadcastSource = { List<String> shared, List<String> snapshots ->
            sharedBroadcasts << shared
            snapshotBroadcasts << snapshots
        } as FileSystemDefaultExcludesListener
        def broadcaster = Mock(AnonymousListenerBroadcast)
        broadcaster.getSource() >> broadcastSource
        def listenerManager = Mock(ListenerManager)
        listenerManager.createAnonymousBroadcaster(FileSystemDefaultExcludesListener) >> broadcaster
        listenerManager.addListener(_) >> { args -> registeredListeners << args[0] }

        provider = new DefaultFileSystemDefaultExcludesProvider(listenerManager, invocation)
        provider.registerBuild(ROOT)
        afterStart()
    }

    def cleanup() {
        // The provider mutates the process-global Ant DirectoryScanner; reset it so tests don't leak.
        DirectoryScanner.resetDefaultExcludes()
        DeprecationLogger.reset()
    }

    def "starts from the built-in excludes"() {
        expect:
        shared() == BASELINE
        inSnapshots() == BASELINE
        provider.getOwnDefaultExcludes(ROOT) == null
        provider.getExcludesMissingFromSnapshots(ROOT).empty
    }

    def "a build without patterns uses the shared excludes"() {
        when:
        settingsEvaluated(ROOT)

        then:
        provider.getOwnDefaultExcludes(ROOT) == null
        inSnapshots() == BASELINE
        noDeprecationWarnings()
    }

    def "a single build resolves #patterns"() {
        when:
        settingsEvaluated(patterns, ROOT)

        then: "snapshots contain the files that only the patterns exclude"
        provider.getOwnDefaultExcludes(ROOT) as Set == expected
        inSnapshots() as Set == expected - missing
        provider.getExcludesMissingFromSnapshots(ROOT) == missing
        provider.commonExcludesMissingFromSnapshots == missing

        and:
        shared() == BASELINE
        noDeprecationWarnings()

        where:
        patterns                                         | expected                 | missing
        [excluded: ["**/x"]]                             | baselinePlus("**/x")     | ["**/x"]
        [included: ["**/.git"]]                          | baselineMinus("**/.git") | []
        [excluded: ["**/x", "**/y"], included: ["**/x"]] | baselinePlus("**/y")     | ["**/y"]
    }

    def "snapshots leave out only the shared excludes that no build switches off"() {
        when:
        settingsEvaluated(ROOT, excluded: ["**/x", "**/both"])
        settingsEvaluated(OTHER, excluded: ["**/both"], included: ["**/.gitignore"])

        then:
        provider.getOwnDefaultExcludes(ROOT) as Set == baselinePlus("**/x", "**/both")
        provider.getOwnDefaultExcludes(OTHER) as Set == baselinePlus("**/both") - "**/.gitignore"
        inSnapshots() as Set == baselineMinus("**/.gitignore")

        and:
        provider.getExcludesMissingFromSnapshots(ROOT) as Set == ["**/x", "**/both", "**/.gitignore"] as Set
        provider.getExcludesMissingFromSnapshots(OTHER) == ["**/both"]
        provider.commonExcludesMissingFromSnapshots == ["**/both"]
    }

    def "outputs ignore the excluded patterns and contain what the build includes"() {
        when:
        settingsEvaluated(ROOT, excluded: ["**/x"])
        settingsEvaluated(OTHER, excluded: ["**/x"], included: ["**/.gitignore"])

        then:
        provider.getOutputExcludesMissingFromSnapshots(ROOT) == ["**/.gitignore"]
        provider.getOutputExcludesMissingFromSnapshots(OTHER).empty

        and:
        provider.getCustomOutputExcludes(ROOT) == null
        provider.getCustomOutputExcludes(OTHER) as Set == baselineMinus("**/.gitignore")
    }

    def "tells which of the common excludes at some time the snapshots do not apply now"() {
        when:
        settingsEvaluated(OTHER, excluded: ["**/x"])
        def whileRootHasNoPatterns = provider.commonDefaultExcludes
        settingsEvaluated(ROOT, excluded: ["**/x"], included: ["**/.gitignore"])

        then:
        whileRootHasNoPatterns == BASELINE
        provider.commonDefaultExcludes as Set == baselineMinus("**/.gitignore") + ["**/x"]
        provider.getExcludesMissingFromSnapshots(whileRootHasNoPatterns) == ["**/.gitignore"]
    }

    def "snapshots contain the files of a registered build before its settings are evaluated"() {
        given:
        settingsEvaluated(ROOT, excluded: ["**/x"])

        when:
        provider.registerBuild(OTHER)

        then:
        inSnapshots() == BASELINE
        provider.getExcludesMissingFromSnapshots(ROOT) == ["**/x"]
        provider.getExcludesMissingFromSnapshots(OTHER).empty
    }

    def "the root build counts before its settings are evaluated"() {
        when: "a plugin build evaluates its settings while the root settings script still runs"
        settingsEvaluated(OTHER, excluded: ["**/x"])

        then:
        inSnapshots() == BASELINE
        provider.getExcludesMissingFromSnapshots(OTHER) == ["**/x"]
        provider.getExcludesMissingFromSnapshots(ROOT).empty
    }

    def "the first registered build undoes the DirectoryScanner changes of an earlier build"() {
        given:
        DirectoryScanner.addDefaultExclude("**/earlier")
        def listenerManager = Stub(ListenerManager) {
            createAnonymousBroadcaster(FileSystemDefaultExcludesListener) >> Stub(AnonymousListenerBroadcast) {
                getSource() >> Stub(FileSystemDefaultExcludesListener)
            }
        }

        when:
        new DefaultFileSystemDefaultExcludesProvider(listenerManager, new BuildInvocationDefaultExcludes()).registerBuild(ROOT)

        then:
        DirectoryScanner.defaultExcludes as Set == BASELINE as Set
    }

    def "the session of a build that a GradleBuild task runs shares the excludes of the invocation"() {
        given:
        DirectoryScanner.addDefaultExclude("**/fromAnt")
        settingsEvaluated(ROOT, excluded: ["**/x"])
        def nestedShared = []
        def nestedSnapshots = []
        def nestedListeners = []
        def listenerManager = Stub(ListenerManager) {
            createAnonymousBroadcaster(FileSystemDefaultExcludesListener) >> Stub(AnonymousListenerBroadcast) {
                getSource() >> ({ List<String> shared, List<String> snapshots ->
                    nestedShared << shared
                    nestedSnapshots << snapshots
                } as FileSystemDefaultExcludesListener)
            }
            addListener(_) >> { args -> nestedListeners << args[0] }
        }

        when: "the session starts"
        def nested = new DefaultFileSystemDefaultExcludesProvider(listenerManager, invocation)
        nested.registerBuild(OTHER)

        then: "it keeps the DirectoryScanner changes and gets the current excludes"
        DirectoryScanner.defaultExcludes as Set == baselinePlus("**/fromAnt")
        nestedShared.last() as Set == baselinePlus("**/fromAnt")
        nested.snapshotExcludes as Set == baselinePlus("**/fromAnt")

        when: "its build switches off a default exclude"
        def fileSystem = TestUtil.objectFactory().newInstance(FileSystemSettings)
        fileSystem.includedPatterns.add("**/.gitignore")
        def settings = Stub(Settings) {
            getFileSystem() >> fileSystem
            getGradle() >> Stub(GradleInternal) { getIdentityPath() >> OTHER }
        }
        (nestedListeners.find { it instanceof BuildListener } as BuildListener).settingsEvaluated(settings)

        then: "the snapshots of both sessions keep the file"
        !inSnapshots().contains("**/.gitignore")
        !nestedSnapshots.last().contains("**/.gitignore")
        provider.getExcludesMissingFromSnapshots(ROOT) == ["**/.gitignore", "**/x"]
        nested.getExcludesMissingFromSnapshots(OTHER).empty

        when:
        def broadcasts = snapshotBroadcasts.size()
        nested.close()
        settingsEvaluated(ROOT, included: ["**/.hgignore"])

        then: "a closed session gets no more changes"
        snapshotBroadcasts.size() == broadcasts + 1
        nestedSnapshots.last().contains("**/.hgignore")
    }

    def "registering a build again keeps its patterns"() {
        given:
        settingsEvaluated(ROOT, excluded: ["**/x"])

        when:
        provider.registerBuild(ROOT)

        then:
        provider.getOwnDefaultExcludes(ROOT) as Set == baselinePlus("**/x")
    }

    def "the patterns are not written to the DirectoryScanner"() {
        when:
        settingsEvaluated(ROOT, excluded: ["**/x"])

        then:
        DirectoryScanner.defaultExcludes as Set == BASELINE as Set
    }

    def "the patterns cannot be changed after the settings have been evaluated"() {
        given:
        def fileSystem = TestUtil.objectFactory().newInstance(FileSystemSettings)
        settingsEvaluated(ROOT, fileSystem)

        when:
        fileSystem.excludedPatterns.add("**/late")

        then:
        thrown(IllegalStateException)

        when:
        fileSystem.includedPatterns.add("**/.git")

        then:
        thrown(IllegalStateException)
    }

    def "a DirectoryScanner change applies to all builds and is deprecated"() {
        when:
        DirectoryScanner.addDefaultExclude("**/fromAnt")
        settingsEvaluated(OTHER, excluded: ["**/x"])
        settingsEvaluated(ROOT)

        then:
        shared() as Set == baselinePlus("**/fromAnt")
        provider.getOwnDefaultExcludes(OTHER) as Set == baselinePlus("**/fromAnt", "**/x")

        and:
        singleDirectoryScannerWarning()
    }

    def "a later DirectoryScanner change can undo an earlier one"() {
        when:
        DirectoryScanner.addDefaultExclude("**/x")
        settingsEvaluated(OTHER)
        DirectoryScanner.removeDefaultExclude("**/x")
        settingsEvaluated(ROOT)

        then:
        shared() == BASELINE
    }

    def "removing every default via the DirectoryScanner clears the shared excludes"() {
        when:
        DirectoryScanner.getDefaultExcludes().each { DirectoryScanner.removeDefaultExclude(it) }
        settingsEvaluated(ROOT)

        then:
        shared().empty
        inSnapshots().empty
        singleDirectoryScannerWarning()
    }

    def "the settings win when the DirectoryScanner change says the opposite"() {
        when:
        DirectoryScanner.addDefaultExclude("**/x")
        DirectoryScanner.removeDefaultExclude("**/.git")
        settingsEvaluated(ROOT, excluded: ["**/.git"], included: ["**/x"])

        then:
        provider.getOwnDefaultExcludes(ROOT) as Set == BASELINE as Set
        singleDirectoryScannerWarning()
    }

    def "the state of all builds can be restored"() {
        given:
        DirectoryScanner.addDefaultExclude("**/fromAnt")
        settingsEvaluated(ROOT, excluded: ["**/x"])
        settingsEvaluated(OTHER, included: ["**/.gitignore"])
        def state = provider.state

        when:
        afterStart()

        then:
        shared() == BASELINE
        provider.getOwnDefaultExcludes(ROOT) == null

        when:
        provider.restoreState(state)

        then:
        shared() as Set == baselinePlus("**/fromAnt")
        DirectoryScanner.defaultExcludes as Set == baselinePlus("**/fromAnt")
        provider.getOwnDefaultExcludes(ROOT) as Set == baselinePlus("**/fromAnt", "**/x")
        provider.getOwnDefaultExcludes(OTHER) as Set == baselinePlus("**/fromAnt") - "**/.gitignore"
    }

    private List<String> shared() {
        assert sharedBroadcasts.last() == provider.state.sharedExcludes
        sharedBroadcasts.last()
    }

    private List<String> inSnapshots() {
        snapshotBroadcasts.last()
    }

    private void afterStart() {
        (registeredListeners.find { it instanceof RootBuildLifecycleListener } as RootBuildLifecycleListener).afterStart()
    }

    /**
     * Drives a {@code settingsEvaluated} callback for the given build, whose settings add the given
     * {@code excluded} and {@code included} patterns.
     */
    private void settingsEvaluated(Map<String, List<String>> patterns = [:], Path buildPath) {
        def fileSystem = TestUtil.objectFactory().newInstance(FileSystemSettings)
        fileSystem.excludedPatterns.addAll(patterns.excluded ?: [])
        fileSystem.includedPatterns.addAll(patterns.included ?: [])
        settingsEvaluated(buildPath, fileSystem)
    }

    private void settingsEvaluated(Path buildPath, FileSystemSettings fileSystem) {
        def gradle = Stub(GradleInternal) {
            getIdentityPath() >> buildPath
        }
        def settings = Stub(Settings) {
            getFileSystem() >> fileSystem
            getGradle() >> gradle
        }
        (registeredListeners.find { it instanceof BuildListener } as BuildListener).settingsEvaluated(settings)
    }

    private void singleDirectoryScannerWarning() {
        def warnings = deprecationWarnings()
        assert warnings.size() == 1
        assert warnings[0].contains("Mutating org.apache.tools.ant.DirectoryScanner default excludes has been deprecated")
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
