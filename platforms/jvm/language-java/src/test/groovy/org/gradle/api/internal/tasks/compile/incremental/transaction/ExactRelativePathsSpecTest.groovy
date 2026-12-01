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

package org.gradle.api.internal.tasks.compile.incremental.transaction

import org.gradle.api.file.FileTreeElement
import org.gradle.api.file.RelativePath
import org.gradle.api.internal.file.TestFiles
import org.gradle.api.specs.Spec
import org.gradle.api.tasks.util.PatternSet
import spock.lang.Specification
import spock.lang.TempDir

class ExactRelativePathsSpecTest extends Specification {

    @TempDir
    File temporaryFolder

    def spec = new ExactRelativePathsSpec()

    def "matches only the added files"() {
        when:
        spec.add("Root.class")
        spec.add("com/example/Foo.class")
        spec.add("com/example/Foo\$Inner.class")

        then:
        spec.isSatisfiedBy(file("Root.class"))
        spec.isSatisfiedBy(file("com/example/Foo.class"))
        spec.isSatisfiedBy(file("com/example/Foo\$Inner.class"))

        and:
        !spec.isSatisfiedBy(file("Other.class"))
        !spec.isSatisfiedBy(file("com/example/Bar.class"))
        !spec.isSatisfiedBy(file("com/example/Foo.java"))
        !spec.isSatisfiedBy(file("com/other/Foo.class"))
        !spec.isSatisfiedBy(file("example/Foo.class"))
        !spec.isSatisfiedBy(file("Foo.class"))
        !spec.isSatisfiedBy(file("com/example/sub/Foo.class"))
        !spec.isSatisfiedBy(file("com/example"))
        !spec.isSatisfiedBy(file("com"))
    }

    def "matches only the directories leading to the added files"() {
        when:
        spec.add("com/example/deep/Foo.class")
        spec.add("com/example/Bar.class")
        spec.add("org/Baz.class")

        then:
        spec.isSatisfiedBy(dir("com"))
        spec.isSatisfiedBy(dir("com/example"))
        spec.isSatisfiedBy(dir("com/example/deep"))
        spec.isSatisfiedBy(dir("org"))

        and:
        !spec.isSatisfiedBy(dir("com/example/deep/Foo.class"))
        !spec.isSatisfiedBy(dir("com/example/other"))
        !spec.isSatisfiedBy(dir("com/other"))
        !spec.isSatisfiedBy(dir("example"))
        !spec.isSatisfiedBy(dir("net"))
    }

    def "matching is case sensitive"() {
        when:
        spec.add("com/example/Foo.class")

        then:
        !spec.isSatisfiedBy(file("com/example/foo.class"))
        !spec.isSatisfiedBy(file("com/Example/Foo.class"))
        !spec.isSatisfiedBy(dir("Com"))
        !spec.isSatisfiedBy(dir("com/Example"))
    }

    def "wildcard characters are matched literally"() {
        when:
        spec.add("com/*/Fo?.class")

        then:
        !spec.isSatisfiedBy(file("com/example/Foo.class"))
        !spec.isSatisfiedBy(dir("com/example"))
        spec.isSatisfiedBy(file("com/*/Fo?.class"))
    }

    def "accepts '#path' in the same way as an include pattern"() {
        when:
        spec.add(path)

        then:
        spec.isSatisfiedBy(file("com/example/Foo.class"))
        spec.isSatisfiedBy(dir("com"))
        spec.isSatisfiedBy(dir("com/example"))
        !spec.isSatisfiedBy(dir("com/example/Foo.class"))

        and:
        def patternSpec = new PatternSet().include(path).asSpec
        patternSpec.isSatisfiedBy(file("com/example/Foo.class"))
        patternSpec.isSatisfiedBy(dir("com/example"))

        where:
        path << ["com/example/Foo.class", "com\\example\\Foo.class", "/com/example/Foo.class", "com//example/Foo.class", "com\\example/Foo.class"]
    }

    def "is empty until a path is added"() {
        expect:
        spec.empty
        !spec.isSatisfiedBy(file("Foo.class"))
        !spec.isSatisfiedBy(dir("com"))

        when:
        spec.add("")

        then:
        spec.empty

        when:
        spec.add("Foo.class")

        then:
        !spec.empty
    }

    def "empty spec is not added to a pattern set"() {
        def patternSet = new PatternSet()

        when:
        spec.includeIn(patternSet)

        then:
        patternSet.empty

        when:
        spec.add("Foo.class")
        spec.includeIn(patternSet)

        then:
        !patternSet.empty
        patternSet.includeSpecs == [spec] as Set
        patternSet.includes.empty
    }

    def "selects the same files as one include pattern per path"() {
        def root = new File(temporaryFolder, "root")
        def existing = [
            "Root.class",
            "Other.class",
            "com/example/Foo.class",
            "com/example/Foo\$Inner.class",
            "com/example/Bar.class",
            "com/example/deep/Foo.class",
            "com/other/Foo.class",
            "org/Foo.class",
            "com_example_Foo.h",
            ".gitignore",
            "com/example/.gitignore"
        ]
        existing.each { createFile(root, it) }
        def paths = [
            "Root.class",
            "com/example/Foo.class",
            "com/example/Foo\$Inner.class",
            "com/other/Foo.class",
            "com/missing/Foo.class",
            "com_example_Foo.h",
            ".gitignore",
            "com/example/.gitignore"
        ]
        def patterns = new PatternSet()
        paths.each {
            patterns.include(it)
            spec.add(it)
        }
        def exactPaths = new PatternSet()
        spec.includeIn(exactPaths)

        when:
        def expected = relativePathsOf(root, patterns)
        def actual = relativePathsOf(root, exactPaths)

        then:
        actual == expected
        // Default excludes still apply
        actual == ["Root.class", "com/example/Foo\$Inner.class", "com/example/Foo.class", "com/other/Foo.class", "com_example_Foo.h"]
    }

    def "does not descend into directories that do not lead to one of the files"() {
        def root = new File(temporaryFolder, "root")
        createFile(root, "com/example/Foo.class")
        createFile(root, "com/example/Bar.class")
        createFile(root, "com/example/deep/Foo.class")
        createFile(root, "com/other/Foo.class")
        createFile(root, "com/other/deep/Baz.class")
        createFile(root, "org/Foo.class")
        spec.add("com/example/Foo.class")
        def visited = [] as Set
        def recordingSpec = { FileTreeElement element ->
            visited << element.relativePath.pathString
            spec.isSatisfiedBy(element)
        } as Spec<FileTreeElement>

        when:
        def files = relativePathsOf(root, new PatternSet().include(recordingSpec))

        then:
        files == ["com/example/Foo.class"]
        visited == ["com", "org", "com/example", "com/other", "com/example/Foo.class", "com/example/Bar.class", "com/example/deep"] as Set
    }

    private List<String> relativePathsOf(File root, PatternSet patternSet) {
        def rootPath = root.toPath()
        return TestFiles.fileOperations(temporaryFolder).fileTree(root).matching(patternSet).files
            .collect { rootPath.relativize(it.toPath()).toString().replace(File.separatorChar, '/' as char) }
            .sort()
    }

    private static void createFile(File root, String path) {
        def file = new File(root, path)
        file.parentFile.mkdirs()
        file.createNewFile()
    }

    private FileTreeElement file(String path) {
        return element(path, true)
    }

    private FileTreeElement dir(String path) {
        return element(path, false)
    }

    private FileTreeElement element(String path, boolean isFile) {
        return Stub(FileTreeElement) {
            getRelativePath() >> RelativePath.parse(isFile, path)
            isDirectory() >> !isFile
        }
    }
}
