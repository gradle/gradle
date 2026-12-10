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

package org.gradle.integtests.fixtures

import groovy.transform.CompileStatic
import org.gradle.test.fixtures.file.TestFile
import org.intellij.lang.annotations.Language

/**
 * A {@code gradle.properties} file.
 * <p>
 * IntelliJ IDEA highlights the code in {@code propertiesFile << """..."""} as a properties file.
 */
@CompileStatic
class GradlePropertiesTestFile extends TestFile {

    GradlePropertiesTestFile(File file, Object... path) {
        super(file, path)
    }

    /**
     * <b>Appends</b> the given code to this file.
     */
    GradlePropertiesTestFile leftShift(@Language("properties") String properties) {
        super.leftShift((Object) properties)
        this
    }
}
