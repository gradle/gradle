/*
 * Copyright 2013 the original author or authors.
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

package org.gradle.initialization.buildsrc

import org.gradle.internal.buildtree.BuildTreeLifecycleController
import org.gradle.internal.classpath.DefaultClassPath
import org.gradle.test.fixtures.file.TestNameTestDirectoryProvider
import org.gradle.test.fixtures.lifecycle.Fixture
import spock.lang.Specification

class BuildSrcUpdateFactoryTest extends Specification {

    @Fixture
    TestNameTestDirectoryProvider temp = new TestNameTestDirectoryProvider(getClass())

    def controller = Stub(BuildTreeLifecycleController)
    def listener = Stub(BuildSrcBuildListenerFactory.Listener)
    def listenerFactory = Mock(BuildSrcBuildListenerFactory)
    def factory = new BuildSrcUpdateFactory(listenerFactory)

    def "creates classpath"() {
        def classpath = DefaultClassPath.of(new File("dummy"))
        listener.getRuntimeClasspath() >> classpath

        when:
        def result = factory.create(controller)

        then:
        1 * listenerFactory.create() >> listener
        result == classpath
    }
}
