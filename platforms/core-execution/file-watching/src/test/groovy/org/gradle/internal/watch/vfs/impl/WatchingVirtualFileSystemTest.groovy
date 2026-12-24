/*
 * Copyright 2020 the original author or authors.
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

package org.gradle.internal.watch.vfs.impl

import net.rubygrapefruit.platform.NativeException
import org.gradle.internal.file.FileHierarchySet
import org.gradle.internal.file.FileMetadata
import org.gradle.internal.file.FileMetadataAccessor
import org.gradle.internal.file.impl.DefaultFileMetadata
import org.gradle.internal.hash.TestHashCodes
import org.gradle.internal.operations.TestBuildOperationRunner
import org.gradle.internal.snapshot.CaseSensitivity
import org.gradle.internal.snapshot.DirectorySnapshot
import org.gradle.internal.snapshot.FileSystemLocationSnapshot
import org.gradle.internal.snapshot.MissingFileSnapshot
import org.gradle.internal.snapshot.RegularFileSnapshot
import org.gradle.internal.snapshot.SnapshotHierarchy
import org.gradle.internal.vfs.impl.DefaultSnapshotHierarchy
import org.gradle.internal.watch.registry.FileWatcherRegistry
import org.gradle.internal.watch.registry.FileWatcherRegistryFactory
import org.gradle.internal.watch.registry.WatchMode
import org.gradle.internal.watch.registry.impl.FileSystemWatchingDocumentationIndex
import org.gradle.internal.watch.vfs.FileChangeListeners
import org.gradle.internal.watch.vfs.VfsLogging
import org.gradle.internal.watch.vfs.WatchableFileSystemDetector
import spock.lang.Specification

import static org.gradle.internal.file.FileMetadata.AccessType.DIRECT
import static org.gradle.internal.watch.registry.FileWatcherRegistry.Type.CREATED
import static org.gradle.internal.watch.registry.FileWatcherRegistry.Type.INVALIDATED
import static org.gradle.internal.watch.registry.FileWatcherRegistry.Type.MODIFIED
import static org.gradle.internal.watch.registry.FileWatcherRegistry.Type.OVERFLOW
import static org.gradle.internal.watch.registry.FileWatcherRegistry.Type.REMOVED

class WatchingVirtualFileSystemTest extends Specification {
    def watcherRegistryFactory = Mock(FileWatcherRegistryFactory)
    def watcherRegistry = Mock(FileWatcherRegistry)
    def emptySnapshotHierarchy = DefaultSnapshotHierarchy.empty(CaseSensitivity.CASE_SENSITIVE)
    def nonEmptySnapshotHierarchy = Stub(SnapshotHierarchy) {
        empty() >> emptySnapshotHierarchy
    }
    def documentationIndex = Mock(FileSystemWatchingDocumentationIndex)
    def locationsUpdatedByCurrentBuild = Mock(FileWatchingFilter)
    def buildOperationRunner = new TestBuildOperationRunner()
    def watchableFileSystemDetector = Mock(WatchableFileSystemDetector)
    def fileChangeListeners = Mock(FileChangeListeners)
    def fileMetadataAccessor = Mock(FileMetadataAccessor)
    def watchingVirtualFileSystem = new WatchingVirtualFileSystem(
        watcherRegistryFactory,
        nonEmptySnapshotHierarchy,
        documentationIndex,
        locationsUpdatedByCurrentBuild,
        watchableFileSystemDetector,
        fileChangeListeners,
        fileMetadataAccessor
    )

    def fileWatchingFilter = new FileWatchingFilter(FileHierarchySet.empty())
    def fileSystem = [:] as Map<File, FileMetadata>
    def vfsWithFileWatchingFilter = new WatchingVirtualFileSystem(
        watcherRegistryFactory,
        emptySnapshotHierarchy,
        documentationIndex,
        fileWatchingFilter,
        watchableFileSystemDetector,
        fileChangeListeners,
        { File file -> fileSystem.getOrDefault(file, DefaultFileMetadata.missing(DIRECT)) } as FileMetadataAccessor
    )
    def outputDir = new File("project/build/classes").absoluteFile
    def outputFile = new File(outputDir, "Foo.class")
    def sourceFile = new File("project/src/Foo.java").absoluteFile

    def "invalidates the virtual file system before and after the build when watching is disabled"() {
        when:
        watchingVirtualFileSystem.updateRootUnderLock { root -> nonEmptySnapshotHierarchy }
        watchingVirtualFileSystem.afterBuildStarted(WatchMode.DISABLED, VfsLogging.NORMAL, buildOperationRunner)
        then:
        0 * _

        watchingVirtualFileSystem.root == emptySnapshotHierarchy

        when:
        watchingVirtualFileSystem.updateRootUnderLock { root -> nonEmptySnapshotHierarchy }
        watchingVirtualFileSystem.beforeBuildFinished(WatchMode.DISABLED, VfsLogging.NORMAL, buildOperationRunner, Integer.MAX_VALUE)
        watchingVirtualFileSystem.afterBuildFinished()
        then:
        0 * _

        watchingVirtualFileSystem.root == emptySnapshotHierarchy
    }

    def "stops the watchers before the build when watching is disabled"() {
        when:
        watchingVirtualFileSystem.afterBuildStarted(WatchMode.ENABLED, VfsLogging.NORMAL, buildOperationRunner)
        then:
        1 * watcherRegistryFactory.createFileWatcherRegistry(_) >> watcherRegistry
        1 * watcherRegistry.updateVfsOnBuildStarted(_, _, _) >> watchingVirtualFileSystem.root
        0 * _

        when:
        watchingVirtualFileSystem.beforeBuildFinished(WatchMode.ENABLED, VfsLogging.NORMAL, buildOperationRunner, Integer.MAX_VALUE)
        then:
        1 * watcherRegistry.getAndResetStatistics() >> Stub(FileWatcherRegistry.FileWatchingStatistics)
        1 * watcherRegistry.updateVfsBeforeBuildFinished(_, Integer.MAX_VALUE, []) >> watchingVirtualFileSystem.root
        0 * _

        when:
        watchingVirtualFileSystem.afterBuildFinished()
        then:
        1 * watcherRegistry.updateVfsAfterBuildFinished(_) >> watchingVirtualFileSystem.root
        0 * _

        when:
        watchingVirtualFileSystem.updateRootUnderLock { root -> nonEmptySnapshotHierarchy }
        watchingVirtualFileSystem.afterBuildStarted(WatchMode.DISABLED, VfsLogging.NORMAL, buildOperationRunner)
        then:
        1 * watcherRegistry.close()
        0 * _

        watchingVirtualFileSystem.root == emptySnapshotHierarchy
    }

    def "retains the virtual file system when watching is enabled"() {
        when:
        watchingVirtualFileSystem.afterBuildStarted(WatchMode.ENABLED, VfsLogging.NORMAL, buildOperationRunner)
        then:
        1 * watcherRegistryFactory.createFileWatcherRegistry(_) >> watcherRegistry
        1 * watcherRegistry.updateVfsOnBuildStarted(_, _, _) >> watchingVirtualFileSystem.root
        0 * _

        when:
        watchingVirtualFileSystem.beforeBuildFinished(WatchMode.ENABLED, VfsLogging.NORMAL, buildOperationRunner, Integer.MAX_VALUE)
        then:
        1 * watcherRegistry.getAndResetStatistics() >> Stub(FileWatcherRegistry.FileWatchingStatistics)
        1 * watcherRegistry.updateVfsBeforeBuildFinished(_, Integer.MAX_VALUE, []) >> watchingVirtualFileSystem.root
        0 * _

        when:
        watchingVirtualFileSystem.afterBuildFinished()
        then:
        1 * watcherRegistry.updateVfsAfterBuildFinished(_) >> watchingVirtualFileSystem.root
        0 * _

        when:
        watchingVirtualFileSystem.updateRootUnderLock { root -> nonEmptySnapshotHierarchy }
        watchingVirtualFileSystem.afterBuildStarted(WatchMode.ENABLED, VfsLogging.NORMAL, buildOperationRunner)
        then:
        1 * watcherRegistry.updateVfsOnBuildStarted(_ as SnapshotHierarchy, WatchMode.ENABLED, []) >> { SnapshotHierarchy root, watchMode, unsupportedFileSystems -> root }
        1 * watcherRegistry.getAndResetStatistics() >> Stub(FileWatcherRegistry.FileWatchingStatistics)
        0 * _

        watchingVirtualFileSystem.root == nonEmptySnapshotHierarchy
    }

    def "collects hierarchies to watch and notifies the vfs"() {
        def watchableHierarchy = new File("watchable")
        def watcherProbe = new File(watchableHierarchy, ".gradle/watch-probe")
        def anotherWatchableHierarchy = new File("anotherWatchable")
        def anotherWatcherProbe = new File(anotherWatchableHierarchy, ".gradle/watch-probe")
        def newWatchableHierarchy = new File("newWatchable")
        def newWatcherProbe = new File(newWatchableHierarchy, ".gradle/watch-probe")

        when:
        watchingVirtualFileSystem.registerWatchableHierarchy(watchableHierarchy)
        then:
        0 * _

        when:
        watchingVirtualFileSystem.afterBuildStarted(WatchMode.ENABLED, VfsLogging.NORMAL, buildOperationRunner)
        then:
        1 * watcherRegistryFactory.createFileWatcherRegistry(_) >> watcherRegistry
        1 * watcherRegistry.updateVfsOnBuildStarted(_, _, _) >> watchingVirtualFileSystem.root
        1 * watcherRegistry.registerWatchableHierarchy(watchableHierarchy, _)
        0 * _

        when:
        watchingVirtualFileSystem.registerWatchableHierarchy(anotherWatchableHierarchy)
        then:
        1 * watcherRegistry.registerWatchableHierarchy(anotherWatchableHierarchy, _)

        when:
        watchingVirtualFileSystem.beforeBuildFinished(WatchMode.ENABLED, VfsLogging.NORMAL, buildOperationRunner, Integer.MAX_VALUE)
        then:
        1 * watcherRegistry.getAndResetStatistics() >> Stub(FileWatcherRegistry.FileWatchingStatistics)
        1 * watcherRegistry.updateVfsBeforeBuildFinished(_, Integer.MAX_VALUE, []) >> watchingVirtualFileSystem.root
        0 * _

        when:
        watchingVirtualFileSystem.afterBuildFinished()

        then:
        1 * watcherRegistry.updateVfsAfterBuildFinished(_) >> watchingVirtualFileSystem.root
        0 * _

        when:
        watchingVirtualFileSystem.registerWatchableHierarchy(newWatchableHierarchy)
        then:
        1 * watcherRegistry.registerWatchableHierarchy(newWatchableHierarchy, _)
    }

    def "detects unsupported file systems on default watch mode"() {
        def unsupportedFileSystems = [new File("unsupported")]

        when:
        watchingVirtualFileSystem.afterBuildStarted(WatchMode.DEFAULT, VfsLogging.NORMAL, buildOperationRunner)
        then:
        1 * watchableFileSystemDetector.detectUnsupportedFileSystems() >> unsupportedFileSystems.stream()
        1 * watcherRegistryFactory.createFileWatcherRegistry(_) >> watcherRegistry
        1 * watcherRegistry.updateVfsOnBuildStarted(_, _, unsupportedFileSystems) >> watchingVirtualFileSystem.root
        0 * _

        when:
        watchingVirtualFileSystem.beforeBuildFinished(WatchMode.DEFAULT, VfsLogging.NORMAL, buildOperationRunner, Integer.MAX_VALUE)
        then:
        1 * watcherRegistry.getAndResetStatistics() >> Stub(FileWatcherRegistry.FileWatchingStatistics)
        1 * watcherRegistry.updateVfsBeforeBuildFinished(_, Integer.MAX_VALUE, unsupportedFileSystems) >> watchingVirtualFileSystem.root
        0 * _

        when:
        watchingVirtualFileSystem.afterBuildFinished()
        then:
        1 * watcherRegistry.updateVfsAfterBuildFinished(_) >> watchingVirtualFileSystem.root
        0 * _

        when:
        unsupportedFileSystems = [new File("unsupported"), new File("anotherUnsupported")]
        watchingVirtualFileSystem.afterBuildStarted(WatchMode.DEFAULT, VfsLogging.NORMAL, buildOperationRunner)
        then:
        1 * watchableFileSystemDetector.detectUnsupportedFileSystems() >> unsupportedFileSystems.stream()
        1 * watcherRegistry.updateVfsOnBuildStarted(_ as SnapshotHierarchy, WatchMode.DEFAULT, unsupportedFileSystems) >> { SnapshotHierarchy root, watchMode, it -> root }
        1 * watcherRegistry.getAndResetStatistics() >> Stub(FileWatcherRegistry.FileWatchingStatistics)
        0 * _
    }

    def "does not start watching when unable to detect unsupported file systems"() {
        when:
        def result = watchingVirtualFileSystem.afterBuildStarted(WatchMode.DEFAULT, VfsLogging.NORMAL, buildOperationRunner)
        then:
        !result
        1 * watchableFileSystemDetector.detectUnsupportedFileSystems() >> { throw new NativeException("Failed") }
        0 * _
    }

    def "stops file system watching when unable to detect unsupported file systems"() {
        when:
        watchingVirtualFileSystem.afterBuildStarted(WatchMode.ENABLED, VfsLogging.NORMAL, buildOperationRunner)
        then:
        1 * watcherRegistryFactory.createFileWatcherRegistry(_) >> watcherRegistry
        1 * watcherRegistry.updateVfsOnBuildStarted(_, _, []) >> watchingVirtualFileSystem.root
        0 * _

        when:
        watchingVirtualFileSystem.beforeBuildFinished(WatchMode.ENABLED, VfsLogging.NORMAL, buildOperationRunner, Integer.MAX_VALUE)
        then:
        1 * watcherRegistry.getAndResetStatistics() >> Stub(FileWatcherRegistry.FileWatchingStatistics)
        1 * watcherRegistry.updateVfsBeforeBuildFinished(_, Integer.MAX_VALUE, []) >> watchingVirtualFileSystem.root
        0 * _

        when:
        watchingVirtualFileSystem.afterBuildFinished()
        then:
        1 * watcherRegistry.updateVfsAfterBuildFinished(_) >> watchingVirtualFileSystem.root
        0 * _

        when:
        def result = watchingVirtualFileSystem.afterBuildStarted(WatchMode.DEFAULT, VfsLogging.NORMAL, buildOperationRunner)
        then:
        !result
        1 * watchableFileSystemDetector.detectUnsupportedFileSystems() >> { throw new NativeException("Failed") }
        1 * watcherRegistry.getAndResetStatistics() >> Stub(FileWatcherRegistry.FileWatchingStatistics)
        1 * watcherRegistry.close()
        0 * _
    }

    def "ignores late #type event for a location the previous build wrote and that is unchanged since"() {
        def changeHandler = startWatchingWithFileWatchingFilter()
        def metadata = DefaultFileMetadata.file(1000, 10, DIRECT)
        def snapshot = regularFile(outputFile, metadata)

        given:
        runBuild {
            fileWatchingFilter.locationsWritten([outputDir.absolutePath])
            fileSystem[outputFile] = metadata
            vfsWithFileWatchingFilter.store(outputFile.absolutePath, { -> snapshot })
        }

        when:
        changeHandler.handleChange(type, outputFile.toPath())

        then:
        0 * fileChangeListeners._
        vfsWithFileWatchingFilter.findSnapshot(outputFile.absolutePath).get() == snapshot

        where:
        type << [CREATED, MODIFIED, REMOVED]
    }

    def "ignores late event for a location the previous build deleted and that is still missing"() {
        def changeHandler = startWatchingWithFileWatchingFilter()
        def snapshot = new MissingFileSnapshot(outputFile.absolutePath, DIRECT)

        given:
        runBuild {
            fileWatchingFilter.locationsWritten([outputDir.absolutePath])
            vfsWithFileWatchingFilter.store(outputFile.absolutePath, { -> snapshot })
        }

        when:
        changeHandler.handleChange(REMOVED, outputFile.toPath())

        then:
        0 * fileChangeListeners._
        vfsWithFileWatchingFilter.findSnapshot(outputFile.absolutePath).get() == snapshot
    }

    def "ignores late event for a directory the previous build wrote that is still a directory"() {
        def changeHandler = startWatchingWithFileWatchingFilter()
        def metadata = DefaultFileMetadata.file(1000, 10, DIRECT)
        def snapshot = new DirectorySnapshot(outputDir.absolutePath, outputDir.name, DIRECT, TestHashCodes.hashCodeFrom(2), [regularFile(outputFile, metadata)])

        given:
        runBuild {
            fileWatchingFilter.locationsWritten([outputDir.absolutePath])
            fileSystem[outputDir] = DefaultFileMetadata.directory(DIRECT)
            fileSystem[outputFile] = metadata
            vfsWithFileWatchingFilter.store(outputDir.absolutePath, { -> snapshot })
        }

        when:
        changeHandler.handleChange(CREATED, outputDir.toPath())
        changeHandler.handleChange(MODIFIED, outputFile.toPath())

        then:
        0 * fileChangeListeners._
        vfsWithFileWatchingFilter.findSnapshot(outputDir.absolutePath).get() == snapshot
    }

    def "reports a change to a location the previous build wrote when it has #change since"() {
        def changeHandler = startWatchingWithFileWatchingFilter()
        def metadata = DefaultFileMetadata.file(1000, 10, DIRECT)

        given:
        runBuild {
            fileWatchingFilter.locationsWritten([outputDir.absolutePath])
            fileSystem[outputFile] = metadata
            vfsWithFileWatchingFilter.store(outputFile.absolutePath, { -> regularFile(outputFile, metadata) })
        }

        when:
        fileSystem[outputFile] = currentMetadata
        changeHandler.handleChange(type, outputFile.toPath())

        then:
        1 * fileChangeListeners.broadcastChange(type, outputFile.toPath())
        !vfsWithFileWatchingFilter.findSnapshot(outputFile.absolutePath).present

        where:
        change               | type     | currentMetadata
        "been modified"      | MODIFIED | DefaultFileMetadata.file(2000, 10, DIRECT)
        "changed its length" | MODIFIED | DefaultFileMetadata.file(1000, 11, DIRECT)
        "been deleted"       | REMOVED  | DefaultFileMetadata.missing(DIRECT)
        "become a directory" | CREATED  | DefaultFileMetadata.directory(DIRECT)
    }

    def "reports #type event for an unchanged location the previous build wrote"() {
        def changeHandler = startWatchingWithFileWatchingFilter()
        def metadata = DefaultFileMetadata.file(1000, 10, DIRECT)

        given:
        runBuild {
            fileWatchingFilter.locationsWritten([outputDir.absolutePath])
            fileSystem[outputFile] = metadata
            vfsWithFileWatchingFilter.store(outputFile.absolutePath, { -> regularFile(outputFile, metadata) })
        }

        when:
        changeHandler.handleChange(type, outputFile.toPath())

        then:
        1 * fileChangeListeners.broadcastChange(type, outputFile.toPath())

        where:
        type << [INVALIDATED, OVERFLOW]
    }

    def "reports a change to a location the previous build wrote but the virtual file system does not know about"() {
        def changeHandler = startWatchingWithFileWatchingFilter()

        given:
        runBuild {
            fileWatchingFilter.locationsWritten([outputDir.absolutePath])
        }
        fileSystem[outputFile] = DefaultFileMetadata.file(1000, 10, DIRECT)

        when:
        changeHandler.handleChange(MODIFIED, outputFile.toPath())

        then:
        1 * fileChangeListeners.broadcastChange(MODIFIED, outputFile.toPath())
    }

    def "reports a change to a location the build did not write even if its metadata is unchanged"() {
        def changeHandler = startWatchingWithFileWatchingFilter()
        def metadata = DefaultFileMetadata.file(1000, 10, DIRECT)

        given:
        runBuild {
            fileWatchingFilter.locationsWritten([outputDir.absolutePath])
            fileSystem[sourceFile] = metadata
            vfsWithFileWatchingFilter.store(sourceFile.absolutePath, { -> regularFile(sourceFile, metadata) })
        }

        when:
        changeHandler.handleChange(MODIFIED, sourceFile.toPath())

        then:
        1 * fileChangeListeners.broadcastChange(MODIFIED, sourceFile.toPath())
        !vfsWithFileWatchingFilter.findSnapshot(sourceFile.absolutePath).present
    }

    def "ignores late event for an unchanged location the previous build wrote while the next build runs"() {
        def changeHandler = startWatchingWithFileWatchingFilter()
        def metadata = DefaultFileMetadata.file(1000, 10, DIRECT)

        given:
        runBuild {
            fileWatchingFilter.locationsWritten([outputDir.absolutePath])
            fileSystem[outputFile] = metadata
            vfsWithFileWatchingFilter.store(outputFile.absolutePath, { -> regularFile(outputFile, metadata) })
        }
        fileWatchingFilter.buildStarted()

        when:
        changeHandler.handleChange(MODIFIED, outputFile.toPath())

        then:
        0 * fileChangeListeners._
    }

    def "reports changes to a location once a later build has finished without writing it"() {
        def changeHandler = startWatchingWithFileWatchingFilter()
        def metadata = DefaultFileMetadata.file(1000, 10, DIRECT)

        given:
        runBuild {
            fileWatchingFilter.locationsWritten([outputDir.absolutePath])
            fileSystem[outputFile] = metadata
            vfsWithFileWatchingFilter.store(outputFile.absolutePath, { -> regularFile(outputFile, metadata) })
        }
        runBuild {}

        when:
        changeHandler.handleChange(MODIFIED, outputFile.toPath())

        then:
        1 * fileChangeListeners.broadcastChange(MODIFIED, outputFile.toPath())
    }

    def "ignores changes to locations written by the current build"() {
        def changeHandler = startWatchingWithFileWatchingFilter()

        given:
        fileWatchingFilter.buildStarted()
        fileWatchingFilter.locationsWritten([outputDir.absolutePath])

        when:
        changeHandler.handleChange(MODIFIED, outputFile.toPath())

        then:
        0 * fileChangeListeners._
    }

    private FileWatcherRegistry.ChangeHandler startWatchingWithFileWatchingFilter() {
        FileWatcherRegistry.ChangeHandler changeHandler = null
        watcherRegistryFactory.createFileWatcherRegistry(_) >> { FileWatcherRegistry.ChangeHandler handler ->
            changeHandler = handler
            watcherRegistry
        }
        watcherRegistry.updateVfsOnBuildStarted(_, _, _) >> { SnapshotHierarchy root, watchMode, unsupportedFileSystems -> root }
        vfsWithFileWatchingFilter.afterBuildStarted(WatchMode.ENABLED, VfsLogging.NORMAL, buildOperationRunner)
        assert changeHandler != null
        return changeHandler
    }

    private void runBuild(Closure<?> duringBuild) {
        fileWatchingFilter.buildStarted()
        duringBuild()
        fileWatchingFilter.buildFinished()
    }

    private static FileSystemLocationSnapshot regularFile(File file, FileMetadata metadata) {
        new RegularFileSnapshot(file.absolutePath, file.name, TestHashCodes.hashCodeFrom(1), metadata)
    }
}
