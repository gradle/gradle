/*
 * Copyright 2019 the original author or authors.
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

package org.gradle.java


import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import spock.lang.Issue

class JavaLibraryFeatureCompilationIntegrationTest extends AbstractIntegrationSpec {

    private toggleCompileClasspathPackaging(boolean activate) {
        if (activate) {
            propertiesFile << """
                systemProp.org.gradle.java.compile-classpath-packaging=true
            """.trim()
        }
    }

    def "project can declare and compile feature [configuration=#configuration][compileClasspathPackaging=#compileClasspathPackaging]"() {
        toggleCompileClasspathPackaging(compileClasspathPackaging)
        settingsFile << """
            include 'b'
        """
        given:
        buildFile << """
            apply plugin: 'java-library'

            sourceSets {
                myFeature
            }

            java {
                registerFeature("my-feature") {
                    usingSourceSet(sourceSets.myFeature)
                }
            }

            dependencies {
                $configuration project(":b")
            }
        """
        file("b/build.gradle") << """
            apply plugin: 'java-library'
        """
        file("b/src/main/java/com/foo/Foo.java") << """
            package com.foo;
            public class Foo {
                public void foo() {
                }
            }
        """
        file("src/myFeature/java/com/bar/Bar.java") << """
            package com.bar;
            import com.foo.Foo;

            public class Bar {
                public void bar() {
                    Foo foo = new Foo();
                    foo.foo();
                }
            }
        """

        when:
        succeeds ':compileMyFeatureJava'

        then:
        executedAndNotSkipped ':b:compileJava'
        packagingTasks(compileClasspathPackaging, 'b')

        where:
        compileClasspathPackaging | configuration
        false                     | "myFeatureApi"
        true                      | "myFeatureApi"
        false                     | "myFeatureImplementation"
        true                      | "myFeatureImplementation"
    }

    def "Java Library can depend on feature of component [compileClasspathPackaging=#compileClasspathPackaging]"() {
        toggleCompileClasspathPackaging(compileClasspathPackaging)
        settingsFile << """
            include 'b', 'c', 'd', 'e', 'f', 'g'
        """
        given:
        file("b/build.gradle") << """
            apply plugin: 'java-library'

            group = 'org.gradle.test'

            sourceSets {
                myFeature
            }

            java {
                registerFeature("my-feature") {
                    usingSourceSet(sourceSets.myFeature)
                }
            }

            dependencies {
                myFeatureApi project(":c")
                myFeatureImplementation project(":d")
                myFeatureCompileOnlyApi project(":e")
                myFeatureCompileOnly project(":f")
                myFeatureRuntimeOnly project(":g")
            }

        """
        buildFile << """
            apply plugin: 'java-library'

            dependencies {
                implementation(project(":b")) {
                    capabilities {
                        requireCapability("org.gradle.test:b-my-feature")
                    }
                }
            }

            task verifyClasspath {
                dependsOn(configurations.compileClasspath)
                dependsOn(configurations.runtimeClasspath)
                def incomingCompileClasspath = provider {
                    configurations.compileClasspath.incoming.resolutionResult.allDependencies.collect {
                        it.toString()
                    } as Set
                }
                def incomingRuntimeClasspath = provider {
                    configurations.runtimeClasspath.incoming.resolutionResult.allDependencies.collect {
                        it.toString()
                    } as Set
                }
                doLast {
                    assert incomingCompileClasspath.get() == ['project \\':b\\'', 'project \\':c\\'', 'project \\':e\\''] as Set // only API dependencies
                    assert incomingRuntimeClasspath.get() == ['project \\':b\\'', 'project \\':c\\'', 'project \\':d\\'', 'project \\':g\\''] as Set // all dependencies (except compile only)
                }
            }
        """
        ['c', 'd', 'e', 'f', 'g'].each {
            file("$it/build.gradle") << """
            apply plugin: 'java-library'
        """
            file("$it/src/main/java/com/baz/Baz${it}.java") << """
            package com.baz;
            public class Baz${it} {}
        """
        }

        file("b/src/myFeature/java/com/foo/Foo.java") << """
            package com.foo;
            public class Foo {
                public void foo() {
                }
            }
        """
        file("src/main/java/com/bar/Bar.java") << """
            package com.bar;
            import com.foo.Foo;

            public class Bar {
                public void bar() {
                    Foo foo = new Foo();
                    foo.foo();
                }
            }
        """

        when:
        succeeds ':compileJava'

        then:
        executedAndNotSkipped ':b:compileMyFeatureJava', ':c:compileJava', ':d:compileJava', ':e:compileJava', ':f:compileJava'
        packagingTasks(compileClasspathPackaging, 'b', 'myFeature')
        packagingTasks(compileClasspathPackaging, 'c')
        packagingTasks(compileClasspathPackaging, 'd')
        packagingTasks(compileClasspathPackaging, 'e')
        packagingTasks(compileClasspathPackaging, 'f')

        when:
        succeeds 'clean', ':verifyClasspath'

        then:
        executedAndNotSkipped ':b:myFeatureJar', ':c:jar', ':d:jar', ':g:jar' // runtime
        packagingTasks(compileClasspathPackaging, 'e') // compile time only
        packagingTasks(compileClasspathPackaging, 'f') // compile time only

        where:
        compileClasspathPackaging | _
        false                     | _
        true                      | _

    }

    def "main component doesn't expose dependencies from feature [compileClasspathPackaging=#compileClasspathPackaging]"() {
        toggleCompileClasspathPackaging(compileClasspathPackaging)
        settingsFile << """
            include 'b', 'c'
        """
        given:
        file("b/build.gradle") << """
            apply plugin: 'java-library'

            sourceSets {
                myFeature
            }

            java {
                registerFeature("my-feature") {
                    usingSourceSet(sourceSets.myFeature)
                }
            }

            dependencies {
                myFeatureImplementation project(":c")
            }

        """
        buildFile << """
            apply plugin: 'java-library'

            dependencies {
                implementation(project(":b"))
            }

            task resolveRuntime {
                def runtimeClasspath = configurations.runtimeClasspath
                dependsOn(runtimeClasspath)
                doLast {
                    assert runtimeClasspath.files.name as Set == ['b.jar'] as Set
                }
            }
        """
        file("c/build.gradle") << """
            apply plugin: 'java-library'
        """
        file("c/src/main/java/com/baz/Baz.java") << """
            package com.baz;
            public class Baz {}
        """
        file("b/src/main/java/com/foo/Foo.java") << """
            package com.foo;
            public class Foo {
                public void foo() {
                }
            }
        """
        file("src/myFeature/java/com/bar/Bar.java") << """
            package com.bar;
            import com.foo.Foo;

            public class Bar {
                public void bar() {
                    Foo foo = new Foo();
                    foo.foo();
                }
            }
        """

        when:
        succeeds ':compileJava'

        then:
        executedAndNotSkipped ':b:compileJava'
        packagingTasks(compileClasspathPackaging, 'b')

        when:
        succeeds 'clean', ':resolveRuntime'

        then:
        executedAndNotSkipped ':b:jar'

        where:
        compileClasspathPackaging | _
        false                     | _
        true                      | _
    }

    def "can build a feature that uses its own source directory [compileClasspathPackaging=#compileClasspathPackaging]"() {
        toggleCompileClasspathPackaging(compileClasspathPackaging)
        settingsFile << """
            include 'b'
        """
        given:
        buildFile << """
            apply plugin: 'java-library'

            sourceSets {
                myFeature {
                    java {
                        srcDir "src/myFeature/java"
                    }
                }
            }

            java {
                registerFeature("my-feature") {
                    usingSourceSet(sourceSets.myFeature)
                }
            }

            dependencies {
                $configuration project(":b")
            }
        """
        file("b/build.gradle") << """
            apply plugin: 'java-library'
        """
        file("b/src/main/java/com/foo/Foo.java") << """
            package com.foo;
            public class Foo {
                public void foo() {
                }
            }
        """
        file("src/myFeature/java/com/bar/Bar.java") << """
            package com.bar;
            import com.foo.Foo;

            public class Bar {
                public void bar() {
                    Foo foo = new Foo();
                    foo.foo();
                }
            }
        """

        when:
        succeeds ':compileMyFeatureJava'

        then:
        executedAndNotSkipped ':b:compileJava'
        packagingTasks(compileClasspathPackaging, 'b')
        notExecuted ':compileJava'

        where:
        compileClasspathPackaging | configuration
        false                     | "myFeatureApi"
        true                      | "myFeatureApi"
        false                     | "myFeatureImplementation"
        true                      | "myFeatureImplementation"
    }

    def "Java Library can depend on feature of component which uses its own source set [compileClasspathPackaging=#compileClasspathPackaging]"() {
        toggleCompileClasspathPackaging(compileClasspathPackaging)
        settingsFile << """
            include 'b', 'c', 'd'
            rootProject.name = 'test'
        """
        given:
        file("b/build.gradle") << """
            apply plugin: 'java-library'

            group = 'org.gradle.test'

            sourceSets {
                myFeature {
                    java {
                        srcDir "src/myFeature/java"
                    }
                }
            }

            java {
                registerFeature("my-feature") {
                    usingSourceSet(sourceSets.myFeature)
                }
            }

            dependencies {
                myFeatureApi project(":c")
                myFeatureImplementation project(":d")
            }

        """
        buildFile << """
            apply plugin: 'java-library'

            dependencies {
                implementation(project(":b")) {
                    capabilities {
                        requireCapability("org.gradle.test:b-my-feature")
                    }
                }
            }

            task verifyClasspath {
                dependsOn(configurations.compileClasspath)
                dependsOn(configurations.runtimeClasspath)
                def incomingCompileClasspath = provider {
                    configurations.compileClasspath.incoming.resolutionResult.allDependencies.collect {
                        it.toString()
                    } as Set
                }
                def runtimeClasspath = configurations.runtimeClasspath
                def incomingRuntimeClasspath = provider {
                    runtimeClasspath.incoming.resolutionResult.allDependencies.collect {
                        it.toString()
                    } as Set
                }
                doLast {
                    assert incomingCompileClasspath.get() == ['project \\':b\\'', 'project \\':c\\''] as Set // only API dependencies
                    assert incomingRuntimeClasspath.get() == ['project \\':b\\'', 'project \\':c\\'', 'project \\':d\\''] as Set // all dependencies
                    assert runtimeClasspath.files.name as Set == ['b-my-feature.jar', 'c.jar', 'd.jar'] as Set
                }
            }
        """
        ['c', 'd'].each {
            file("$it/build.gradle") << """
                apply plugin: 'java-library'
            """

            file("$it/src/main/java/com/baz/Baz${it}.java") << """
                package com.baz;
                public class Baz${it} {}
            """
        }

        file("b/src/myFeature/java/com/foo/Foo.java") << """
            package com.foo;
            public class Foo {
                public void foo() {
                }
            }
        """
        file("src/main/java/com/bar/Bar.java") << """
            package com.bar;
            import com.foo.Foo;

            public class Bar {
                public void bar() {
                    Foo foo = new Foo();
                    foo.foo();
                }
            }
        """

        when:
        succeeds ':compileJava'

        then:
        executedAndNotSkipped ':b:compileMyFeatureJava', ':c:compileJava', ':d:compileJava'
        packagingTasks(compileClasspathPackaging, 'b', 'myFeature')
        packagingTasks(compileClasspathPackaging, 'c')
        packagingTasks(compileClasspathPackaging, 'd')

        when:
        succeeds 'clean', ':verifyClasspath'

        then:
        executedAndNotSkipped ':b:myFeatureJar', ':c:jar', ':d:jar'
        notExecuted ':b:jar' // main jar should NOT be built in this case

        where:
        compileClasspathPackaging | _
        false                     | _
        true                      | _
    }

    @Issue("gradle/gradle#10778")
    def "dependencies of a feature that uses the main source set are available on test compile classpath"() {
        buildFile << """
            apply plugin: 'java-library'

            ${mavenCentralRepository()}

            java {
                registerFeature('feat') {
                   usingSourceSet(sourceSets.main)
                }
            }

            dependencies {
                testImplementation "junit:junit:4.13"
                featApi "org.apache.commons:commons-math3:3.6.1"
            }
        """
        file("src/test/java/com/acme/FeatureTest.java") << """package com.acme;
            import org.apache.commons.math3.complex.Complex;
            import org.junit.Test;
            import static org.junit.Assert.*;

            public class FeatureTest {
                @Test
                public void shouldCompileAndRun() {
                    Complex complex = new Complex(2.0, 1);
                    assertEquals(3, complex.pow(2.0).getReal(), 1e-5);
                }
            }
        """

        when:
        executer.expectDocumentedDeprecationWarning("The 'feat' feature was created using the main source set. This behavior has been deprecated. This will fail with an error in Gradle 10. The main source set is reserved for production code and should not be used for features. Use another source set instead. Consult the upgrading guide for further information: https://docs.gradle.org/current/userguide/upgrading_version_8.html#deprecate_register_feature_main_source_set")
        run 'test'

        then:
        executedAndNotSkipped ':compileTestJava', ':test'
    }

    @Issue("gradle/gradle#10999")
    def "registerFeature can be used when there is no main SourceSet"() {
        given:
        buildFile << """
            apply plugin: 'java-base'

            sourceSets {
               main211 {}
               main212 {}
            }
            java {
               registerFeature('scala211') {
                  usingSourceSet(sourceSets.main211)
               }
               registerFeature('scala212') {
                  usingSourceSet(sourceSets.main212)
               }
            }
        """
        file("src/main211/java/com/foo/Foo.java") << """
            package com.foo;
            public class Foo {
                public void foo() {
                }
            }
        """
        file("src/main212/java/com/bar/Bar.java") << """
            package com.bar;

            public class Bar {
                public void bar() {
                }
            }
        """

        when:
        2.times { executer.expectDocumentedDeprecationWarning("The `registerFeature` method was called, but the Java plugin has not yet been applied. This behavior has been deprecated. This will fail with an error in Gradle 10. `registerFeature` should only be called in projects where the Java plugin has been applied. Apply the `java`, `java-library`, `application`, `groovy`, or any other plugin that applies the Java plugin. Consult the upgrading guide for further information: https://docs.gradle.org/current/userguide/upgrading_version_8.html#deprecate_register_feature_no_java_plugin") }
        succeeds ':compileMain211Java', ':compileMain212Java'

        then:
        executedAndNotSkipped ':compileMain211Java', ':compileMain212Java'
    }

    def "creates main feature with main source set when java plugin not applied" () {
        given:
        buildFile << """
            plugins {
                id('java-base')
            }

            sourceSets {
               main
            }

            configurations {
                testCompileClasspath
                testRuntimeClasspath
            }

            java {
               registerFeature('main') {
                  usingSourceSet(sourceSets.main)
               }
            }
        """

        when:
        executer.expectDocumentedDeprecationWarning("The 'main' feature was created using the main source set. This behavior has been deprecated. This will fail with an error in Gradle 10. The main source set is reserved for production code and should not be used for features. Use another source set instead. Consult the upgrading guide for further information: https://docs.gradle.org/current/userguide/upgrading_version_8.html#deprecate_register_feature_main_source_set")
        executer.expectDocumentedDeprecationWarning("The `registerFeature` method was called, but the Java plugin has not yet been applied. This behavior has been deprecated. This will fail with an error in Gradle 10. `registerFeature` should only be called in projects where the Java plugin has been applied. Apply the `java`, `java-library`, `application`, `groovy`, or any other plugin that applies the Java plugin. Consult the upgrading guide for further information: https://docs.gradle.org/current/userguide/upgrading_version_8.html#deprecate_register_feature_no_java_plugin")
        succeeds 'dependencies'

        then:
        outputContains("mainRuntimeOnly")
        outputContains("mainCompileOnly")
        outputContains("mainImplementation")
        outputContains("mainApi")
        outputContains("mainCompileOnlyApi")
        outputContains("mainRuntimeElements")
        outputContains("mainApiElements")
    }

    def "creates configurations when using main source set, non-main feature #name, java-library is not applied" () {
        given:
        buildFile << """
            plugins {
                id('java-base')
            }

            sourceSets {
               main
            }

            configurations {
                testCompileClasspath
                testRuntimeClasspath
            }

            java {
               registerFeature('${name}') {
                  usingSourceSet(sourceSets.main)
               }
            }
        """

        when:
        executer.expectDocumentedDeprecationWarning("The '${kebabCaseName}' feature was created using the main source set. This behavior has been deprecated. This will fail with an error in Gradle 10. The main source set is reserved for production code and should not be used for features. Use another source set instead. Consult the upgrading guide for further information: https://docs.gradle.org/current/userguide/upgrading_version_8.html#deprecate_register_feature_main_source_set")
        executer.expectDocumentedDeprecationWarning("The `registerFeature` method was called, but the Java plugin has not yet been applied. This behavior has been deprecated. This will fail with an error in Gradle 10. `registerFeature` should only be called in projects where the Java plugin has been applied. Apply the `java`, `java-library`, `application`, `groovy`, or any other plugin that applies the Java plugin. Consult the upgrading guide for further information: https://docs.gradle.org/current/userguide/upgrading_version_8.html#deprecate_register_feature_no_java_plugin")
        succeeds 'dependencies'

        then:
        outputContains("${prefix}RuntimeOnly")
        outputContains("${prefix}CompileOnly")
        outputContains("${prefix}Implementation")
        outputContains("${prefix}Api")
        outputContains("${prefix}CompileOnlyApi")
        outputContains("${prefix}RuntimeElements")
        outputContains("${prefix}ApiElements")

        where:
        name         | kebabCaseName | prefix
        "feature"    | "feature"     | "feature"
        "myFeature"  | "my-feature"  | "myFeature"
        "my-feature" | "my-feature"  | "myFeature"
    }

    def "creates configurations when using main source set and main feature name"() {
        buildFile << """
            plugins {
                id('java-library')
            }

            java {
                registerFeature('main') {
                   usingSourceSet(sourceSets.main)
                }
            }
        """

        when:
        executer.expectDocumentedDeprecationWarning("The 'main' feature was created using the main source set. This behavior has been deprecated. This will fail with an error in Gradle 10. The main source set is reserved for production code and should not be used for features. Use another source set instead. Consult the upgrading guide for further information: https://docs.gradle.org/current/userguide/upgrading_version_8.html#deprecate_register_feature_main_source_set")
        run 'dependencies'

        then:
        outputContains("mainRuntimeOnly")
        outputContains("mainCompileOnly")
        outputContains("mainImplementation")
        outputContains("mainApi")
        outputContains("mainCompileOnlyApi")
        outputContains("mainRuntimeElements")
        outputContains("mainApiElements")
    }

    def "elements configurations have the correct roles"() {
        given:
        buildFile << """
            plugins {
                id 'java-library'
            }

            sourceSets {
                sources
            }

            java {
                registerFeature("example") {
                    usingSourceSet(sourceSets.sources)
                }
            }

            task verifyConfigurations {
                def apiElements = configurations.sourcesApiElements
                def runtimeElements = configurations.sourcesRuntimeElements

                [apiElements, runtimeElements].each {
                    assert it.canBeConsumed == true
                    assert it.canBeResolved == false
                    assert it.canBeDeclared == false

                    assert it.deprecatedForDeclarationAgainst == false
                    assert it.deprecatedForResolution == false
                    assert it.deprecatedForConsumption == false
                }
            }
        """

        expect:
        succeeds("verifyConfigurations")
    }

    def "can depend on a feature using requireFeature"() {
        settingsFile << """
            include("other")
        """

        file("other/build.gradle") << """
            plugins {
                id("java-library")
            }

            sourceSets {
                create("foo")
            }

            java {
                registerFeature("foo") {
                    usingSourceSet(sourceSets.foo)
                }
            }
        """

        buildFile << """
            plugins {
                id("java-library")
            }

            dependencies {
                implementation(project(":other")) {
                    capabilities {
                        requireFeature("foo")
                    }
                }
            }

            task resolve {
                def files = configurations.runtimeClasspath.incoming.files
                doLast {
                    assert files*.name == ["other-foo.jar"]
                }
            }
        """

        expect:
        succeeds(":resolve")
    }

    def "can register and depend on a feature named '#name'"() {
        settingsFile << """
            include("other")
        """

        file("other/build.gradle") << """
            plugins {
                id("java-library")
            }

            sourceSets {
                create("myFeature")
            }

            java {
                registerFeature("${name}") {
                    usingSourceSet(sourceSets.myFeature)
                    withJavadocJar()
                    withSourcesJar()
                }
            }
        """
        file("other/src/myFeature/java/Foo.java") << "public class Foo {}"

        buildFile << """
            plugins {
                id("java-library")
            }

            dependencies {
                implementation(project(":other")) {
                    capabilities {
                        requireFeature("my-feature")
                    }
                }
            }

            task resolve {
                def files = configurations.runtimeClasspath.incoming.files
                doLast {
                    println("files: \${files*.name}")
                }
            }
        """

        when:
        succeeds(":resolve", ":other:myFeatureJavadocJar", ":other:myFeatureSourcesJar")

        then:
        outputContains("files: [other-my-feature.jar]")
        file("other/build/libs/other-my-feature-javadoc.jar").exists()
        file("other/build/libs/other-my-feature-sources.jar").exists()

        where:
        name << ["my-feature", "myFeature"]
    }

    def "suggests the kebab case name when requiring a feature in camel case"() {
        settingsFile << """
            include("other")
        """

        file("other/build.gradle") << """
            plugins {
                id("java-library")
            }

            sourceSets {
                create("myFeature")
            }

            java {
                registerFeature("myFeature") {
                    usingSourceSet(sourceSets.myFeature)
                }
            }
        """

        buildFile << """
            plugins {
                id("java-library")
            }

            dependencies {
                implementation(project(":other")) {
                    capabilities {
                        requireFeature("myFeature")
                    }
                }
            }

            tasks.register("resolve") {
                def files = configurations.runtimeClasspath.incoming.files
                doLast {
                    println(files*.name)
                }
            }
        """

        when:
        fails(":resolve")

        then:
        failure.assertHasCause("Unable to find a variant of 'project ':other'' with the requested capability: feature 'myFeature'")
        failure.assertHasResolution("Did you mean to require the feature 'my-feature'?")
    }

    def "cannot register a feature named '#name'"() {
        buildFile << """
            plugins {
                id("java-library")
            }

            sourceSets {
                create("foo")
            }

            java {
                registerFeature("${name}") {
                    usingSourceSet(sourceSets.foo)
                }
            }
        """

        expect:
        fails("help")
        failure.assertHasCause("Invalid feature name '${name}'. Must match [a-zA-Z0-9]+|[a-z0-9]+(-[a-z0-9]+)*")

        where:
        name << ["my_feature", "-my-feature", "my-feature-", "my--feature", "my-Feature"]
    }

    def "feature registered as '#name' is named '#dslName' in the DSL"() {
        buildFile << """
            plugins {
                id("java-library")
            }

            sourceSets {
                create("foo")
            }

            java {
                registerFeature("${name}") {
                    usingSourceSet(sourceSets.foo)
                }
            }

            println("features: \${components.java.features.names - "main"}")
        """

        expect:
        succeeds("help")
        outputContains("features: [${dslName}]")

        where:
        name         | dslName
        "my-feature" | "myFeature"
        "myFeature"  | "myFeature"
        "MyFeature"  | "MyFeature"
        "JSONFormat" | "JSONFormat"
        "foo-2"      | "foo2"
    }

    def "cannot register feature '#second' after feature '#first', which has the same name in the DSL"() {
        buildFile << """
            plugins {
                id("java-library")
            }

            sourceSets {
                create("one")
                create("two")
            }

            java {
                registerFeature("${first}") {
                    usingSourceSet(sourceSets.one)
                }
                registerFeature("${second}") {
                    usingSourceSet(sourceSets.two)
                }
            }
        """

        expect:
        fails("help")
        failure.assertHasCause("Cannot register feature '${second}' because feature '${firstFeatureName}' has the same name in the DSL, 'foo2'.")

        where:
        first   | second  | firstFeatureName
        "foo2"  | "foo-2" | "foo2"
        "foo-2" | "foo2"  | "foo-2"
    }

    def "can register feature '#name' twice"() {
        // Tests actual behavior. Desired behavior is a failure.
        buildFile << """
            plugins {
                id("java-library")
            }

            sourceSets {
                create("one")
                create("two")
            }

            java {
                registerFeature("${name}") {
                    usingSourceSet(sourceSets.one)
                }
                registerFeature("${name}") {
                    usingSourceSet(sourceSets.two)
                }
            }
        """

        expect:
        succeeds("help")

        where:
        name << ["myFeature", "my-feature"]
    }

    private void packagingTasks(boolean expectExecuted, String subproject, String feature = '') {
        def tasks = [":$subproject:process${feature.capitalize()}Resources", ":$subproject:${feature.isEmpty() ? 'classes' : feature + 'Classes'}", ":$subproject:${feature.isEmpty() ? 'jar' : feature + 'Jar'}"]
        if (expectExecuted) {
            executed(*tasks)
        } else {
            notExecuted(*tasks)
        }
    }
}
