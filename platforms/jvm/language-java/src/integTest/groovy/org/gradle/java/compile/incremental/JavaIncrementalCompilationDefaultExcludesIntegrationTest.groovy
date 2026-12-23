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

package org.gradle.java.compile.incremental

import org.gradle.integtests.fixtures.AbstractIntegrationSpec

class JavaIncrementalCompilationDefaultExcludesIntegrationTest extends AbstractIntegrationSpec {

    def "recompiles the users of a changed class after a build that ran with '#firstSettings'"() {
        given:
        executer.requireOwnGradleUserHomeDir("the class analysis cache is in the user home")
        def common = "include('lib', 'app')\n"
        settingsFile.text = common + firstSettings
        buildFile "lib/build.gradle", "plugins { id('java-library') }"
        buildFile "app/build.gradle", """
            plugins { id('java') }
            dependencies { implementation project(':lib') }
        """
        javaFile "lib/src/main/java/generated/Foo.java", "package generated; public class Foo { public static String name() { return null; } }"
        javaFile "lib/src/main/java/Other.java", "public class Other {}"
        javaFile "app/src/main/java/App.java", "public class App { String s = generated.Foo.name(); }"
        javaFile "app/src/main/java/Unrelated.java", "public class Unrelated {}"
        run ":app:compileJava"

        when:
        settingsFile.text = common
        // Compiles again without a change to lib, so that app remembers the analysis of lib
        file("app/src/main/java/Unrelated.java").text = "public class Unrelated { int i; }"
        run ":app:compileJava"
        // App does not compile against this signature
        file("lib/src/main/java/generated/Foo.java").text = "package generated; public class Foo { public static int name() { return 0; } }"

        then:
        fails ":app:compileJava"
        failure.assertHasErrorOutput("incompatible types")

        where:
        firstSettings << ["", "fileSystem.excludedPatterns.add('**/Foo.class')", "fileSystem.excludedPatterns.add('**/generated/*.class')"]
    }
}
