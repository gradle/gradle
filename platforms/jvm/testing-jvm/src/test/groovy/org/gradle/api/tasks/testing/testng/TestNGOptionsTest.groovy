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
package org.gradle.api.tasks.testing.testng

import org.gradle.api.file.Directory
import org.gradle.api.file.ProjectLayout
import org.gradle.util.TestUtil
import spock.lang.Specification

class TestNGOptionsTest extends Specification {

    def layout = Stub(ProjectLayout) {
        getProjectDirectory() >> Stub(Directory) {
            getAsFile() >> new File("projectDir")
        }
    }
    TestNGOptions testngOptions  = TestUtil.newInstance(TestNGOptions, layout)

    String[] groups = ['fast', 'unit']

    def verifyDefaults() {
        expect:
        with(testngOptions) {
            includeGroups.get().empty
            excludeGroups.get().empty
            listeners.get().empty
            parallel.getOrNull() == null
            threadCount.get() == -1
            suiteThreadPoolSize.get() == 1
            suiteName.get() == 'Gradle suite'
            testName.get() == 'Gradle test'
            configFailurePolicy.get() == DEFAULT_CONFIG_FAILURE_POLICY
            !preserveOrder.get()
            !groupByInstances.get()
            !threadPoolFactoryClass.present
        }
    }

    def testIncludeGroups() {
        when:
        testngOptions.includeGroups(groups)

        then:
        testngOptions.includeGroups.get() == groups as Set
        testngOptions.excludeGroups.get().empty
    }

    def testExcludeGroups() {
        when:
        testngOptions.excludeGroups(groups)

        then:
        testngOptions.excludeGroups.get() == groups as Set
        testngOptions.includeGroups.get().empty
    }

    def copyFromOverridesOldOptions() {
        given:
        def source = testNGOptionsWithPrefix("source", false, 0)

        when:
        def target = testNGOptionsWithPrefix("target", true, 5)
        target.copyFrom(source)

        then:
        with(target) {
            outputDirectory.get() == source.outputDirectory.get()
            includeGroups.get() == source.includeGroups.get()
            excludeGroups.get() == source.excludeGroups.get()
            configFailurePolicy.get() == source.configFailurePolicy.get()
            listeners.get() == source.listeners.get()
            parallel.get() == source.parallel.get()
            threadCount.get() == source.threadCount.get()
            suiteThreadPoolSize.get() == source.suiteThreadPoolSize.get()
            useDefaultListeners.get() == source.useDefaultListeners.get()
            threadPoolFactoryClass.get() == source.threadPoolFactoryClass.get()
            suiteName.get() == source.suiteName.get()
            testName.get() == source.testName.get()
            suiteXmlFiles.from.flatten() == source.suiteXmlFiles.from.flatten()
            preserveOrder.get() == source.preserveOrder.get()
            groupByInstances.get() == source.groupByInstances.get()
        }
    }

    private TestNGOptions testNGOptionsWithPrefix(String prefix, boolean booleanValue, int intValue) {
        return TestUtil.newInstance(TestNGOptions, layout)
        .tap {
            setOutputDirectory(new File(prefix + "OutputDirectory"))
            setIncludeGroups([prefix + "IncludedGroup"] as Set)
            setExcludeGroups([prefix + "ExcludedGroup"] as Set)
            setConfigFailurePolicy(prefix + "ConfigFailurePolicy")
            setListeners([prefix + "Listener"] as Set)
            setParallel(prefix + "Parallel")
            setThreadCount(intValue)
            getSuiteThreadPoolSize().set(intValue)
            setUseDefaultListeners(booleanValue)
            setThreadPoolFactoryClass(prefix + "ThreadPoolFactoryClass")
            setSuiteName(prefix + "SuiteName")
            setTestName(prefix + "TestName")
            setSuiteXmlFiles([new File(prefix + "SuiteXmlFile")])
            setPreserveOrder(booleanValue)
            setGroupByInstances(booleanValue)
        }
    }
}
