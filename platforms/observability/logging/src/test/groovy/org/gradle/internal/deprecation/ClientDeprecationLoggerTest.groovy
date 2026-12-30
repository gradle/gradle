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

package org.gradle.internal.deprecation

import org.gradle.api.logging.LogLevel
import org.gradle.api.logging.configuration.WarningMode
import org.gradle.internal.logging.CollectingTestOutputEventListener
import org.gradle.internal.logging.ConfigureLogging
import org.gradle.internal.operations.BuildOperationProgressEventEmitter
import org.gradle.internal.problems.NoOpProblemDiagnosticsFactory
import org.gradle.util.TestUtil
import org.junit.Rule
import spock.lang.Specification
import spock.lang.Subject

@Subject(ClientDeprecationLogger)
class ClientDeprecationLoggerTest extends Specification {
    final CollectingTestOutputEventListener outputEventListener = new CollectingTestOutputEventListener()
    @Rule
    final ConfigureLogging logging = new ConfigureLogging(outputEventListener)
    final diagnosticsFactory = new NoOpProblemDiagnosticsFactory()

    def logger = new ClientDeprecationLogger()

    def cleanup() {
        DeprecationLogger.reset()
    }

    def "records deprecations without emitting them while deprecation logging is not initialized"() {
        when:
        logger.deprecateBuildInvocationFeature("Some feature").willBeRemovedInGradle10().undocumented().nagUser()

        then:
        logger.deprecations*.summary == ["Some feature has been deprecated."]
        outputEventListener.events.empty
    }

    def "records each deprecation once"() {
        when:
        2.times {
            logger.deprecateSystemProperty("some.property").replaceWith("other.property").willBeRemovedInGradle10().undocumented().nagUser()
        }
        logger.deprecateBehaviour("Some behaviour.").willBeRemovedInGradle10().undocumented().nagUser()

        then:
        logger.deprecations*.summary == ["The some.property system property has been deprecated.", "Some behaviour. This behavior has been deprecated."]
    }

    def "fails to report a deprecation after the build started"() {
        given:
        logger.deprecateBuildInvocationFeature("Some feature").willBeRemovedInGradle10().undocumented().nagUser()
        logger.buildStarted()

        when:
        logger.deprecateBuildInvocationFeature("Other feature").willBeRemovedInGradle10().undocumented().nagUser()

        then:
        def e = thrown(IllegalStateException)
        e.message == "A client deprecation was reported after the build started, so it cannot reach the user. " +
            "Report client deprecations before the client hands the build request to the build process. " +
            "Deprecation: Other feature has been deprecated. This is scheduled to be removed in Gradle 10."
        logger.deprecations*.summary == ["Some feature has been deprecated."]
    }

    def "build emits recorded deprecations with the same message as DeprecationLogger"() {
        given:
        def nag = { builder ->
            builder
                .withContext("Some context.")
                .withAdvice("Some advice.")
                .willBeRemovedInGradle10()
                .withUpgradeGuideSection(9, "some_section")
                .nagUser()
        }
        nag(logger.deprecateAction("Doing something"))

        when:
        initDeprecationLogging()
        new ClientDeprecations(logger.deprecations).emitDeprecations()
        DeprecationLogger.reset()
        initDeprecationLogging()
        nag(DeprecationLogger.deprecateAction("Doing something"))

        then:
        def events = outputEventListener.events.findAll { it.logLevel == LogLevel.WARN }
        events.size() == 2
        events[0].message == events[1].message
        events[0].message.startsWith("Doing something has been deprecated. This is scheduled to be removed in Gradle 10. Some context. Some advice. Consult the upgrading guide for further information: ")
        logger.deprecations[0].toString() == events[0].message
    }

    def "build does not emit recorded deprecations while deprecation logging is disabled"() {
        given:
        logger.deprecateBuildInvocationFeature("Some feature").willBeRemovedInGradle10().undocumented().nagUser()
        initDeprecationLogging()

        when:
        DeprecationLogger.whileDisabled { new ClientDeprecations(logger.deprecations).emitDeprecations() }

        then:
        outputEventListener.events.empty
    }

    private void initDeprecationLogging() {
        DeprecationLogger.init(WarningMode.All, Stub(BuildOperationProgressEventEmitter), TestUtil.problemsService(), diagnosticsFactory.newUnlimitedStream())
    }
}
