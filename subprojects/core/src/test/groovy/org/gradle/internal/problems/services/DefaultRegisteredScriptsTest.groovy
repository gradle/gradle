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

package org.gradle.internal.problems.services

import org.gradle.initialization.ClassLoaderScopeId
import org.gradle.initialization.ClassLoaderScopeOrigin
import org.gradle.initialization.ClassLoaderScopeRegistryListenerManager
import org.gradle.internal.Describables
import spock.lang.Specification

class DefaultRegisteredScriptsTest extends Specification {
    def listenerManager = Mock(ClassLoaderScopeRegistryListenerManager)

    def "registers itself as a listener and records script scopes by file name"() {
        when:
        def scripts = new DefaultRegisteredScripts(listenerManager)

        then:
        1 * listenerManager.add(_)

        when:
        scripts.childScopeCreated(Stub(ClassLoaderScopeId), Stub(ClassLoaderScopeId),
            new ClassLoaderScopeOrigin.Script("build.gradle", Describables.of("<long>"), Describables.of("<short>")))
        def script = scripts.scriptFor("build.gradle")

        then:
        script.fileName == "build.gradle"
        script.longDisplayName.displayName == "<long>"
        script.shortDisplayName.displayName == "<short>"
        scripts.scriptFor("other.gradle") == null
    }

    def "ignores scopes that do not come from a script"() {
        given:
        def scripts = new DefaultRegisteredScripts(listenerManager)

        when:
        scripts.childScopeCreated(Stub(ClassLoaderScopeId), Stub(ClassLoaderScopeId), null)

        then:
        scripts.scriptFor("build.gradle") == null
    }

    def "close removes the listener and forgets the scripts"() {
        given:
        def scripts = new DefaultRegisteredScripts(listenerManager)
        scripts.childScopeCreated(Stub(ClassLoaderScopeId), Stub(ClassLoaderScopeId),
            new ClassLoaderScopeOrigin.Script("build.gradle", Describables.of("<long>"), Describables.of("<short>")))

        when:
        scripts.close()

        then:
        1 * listenerManager.remove(scripts)
        scripts.scriptFor("build.gradle") == null
    }
}
