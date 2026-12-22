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

package org.gradle.test.fixtures.server.http

import org.gradle.test.fixtures.file.TestNameTestDirectoryProvider
import org.gradle.test.fixtures.ivy.IvyFileRepository
import org.junit.Rule
import spock.lang.Specification

class IvyHttpRepositoryTest extends Specification {

    @Rule
    TestNameTestDirectoryProvider tmpDir = new TestNameTestDirectoryProvider(getClass())

    def "creates module with default and explicit revision"() {
        given:
        def server = Stub(HttpServer) {
            getUri() >> URI.create("http://localhost:1234")
        }
        def backingRepo = new IvyFileRepository(tmpDir.createDir("ivy-repo"))
        def repo = new IvyHttpRepository(server, "/repo", backingRepo)

        when:
        def defaultRevModule = repo.module("org.test", "demo")
        def explicitRevModule = repo.module("org.test", "demo", "2.0")

        then:
        defaultRevModule.organisation == "org.test"
        defaultRevModule.module == "demo"
        defaultRevModule.revision == "1.0"

        explicitRevModule.organisation == "org.test"
        explicitRevModule.module == "demo"
        explicitRevModule.revision == "2.0"
    }
}
