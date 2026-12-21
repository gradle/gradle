/*
 * Copyright 2010 the original author or authors.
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
package org.gradle.wrapper

import org.gradle.test.fixtures.file.CleanupTestDirectory
import org.gradle.test.fixtures.file.TestFile
import org.gradle.test.fixtures.file.TestNameTestDirectoryProvider
import org.gradle.test.fixtures.lifecycle.Fixture
import spock.lang.Specification

@CleanupTestDirectory
class PropertiesFileHandlerTest extends Specification {
    @Fixture
    TestNameTestDirectoryProvider temporaryFolder = new TestNameTestDirectoryProvider(getClass())

    def parsesPropertiesFile() {
        TestFile propFile = temporaryFolder.file('props')
        propFile << """
a=b
systemProp.c=d
systemProp.=e
systemProp=f
"""

        expect:
        [c: 'd'] == PropertiesFileHandler.getSystemProperties(propFile)
    }

    def ifNoPropertyFileExistShouldReturnEmptyMap() {
        expect:
        [:] == PropertiesFileHandler.getSystemProperties(temporaryFolder.file('unknown'))
    }

    def "reports the file when it contains a malformed escape sequence (#method)"() {
        TestFile propFile = temporaryFolder.file('props')
        propFile << 'org.gradle.java.home=D:\\tools\\util\\jdk\n'

        when:
        PropertiesFileHandler."$method"(propFile)

        then:
        def e = thrown(RuntimeException)
        e.message == "Error when loading properties file=$propFile"
        e.cause instanceof IllegalArgumentException
        e.cause.message == 'Malformed \\uxxxx encoding.'

        where:
        method << ['getSystemProperties', 'getJvmArgs']
    }
}
