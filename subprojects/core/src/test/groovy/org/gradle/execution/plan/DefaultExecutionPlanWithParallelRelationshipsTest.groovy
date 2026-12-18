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

package org.gradle.execution.plan

import org.gradle.util.Path

/**
 * Runs the scenarios of {@link DefaultExecutionPlanTest} with relationships that {@link ParallelRelationshipResolver} computes ahead of the walk.
 * Jobs run on the test thread, in reverse order of the projects, to show that the result does not depend on the order of completion.
 */
class DefaultExecutionPlanWithParallelRelationshipsTest extends DefaultExecutionPlanTest {
    int jobsRun

    @Override
    protected DefaultExecutionPlan createExecutionPlan() {
        def resolver = new ParallelRelationshipResolver(
            dependencyResolver,
            Path.ROOT,
            { Path path -> projectStates.get(path) },
            { projectStates.values() },
            { List<ParallelRelationshipResolver.Job> jobs ->
                jobs.reverse().each {
                    jobsRun++
                    it.run()
                }
            },
            true
        )
        new DefaultExecutionPlan(Path.ROOT.toString(), taskNodeFactory, new OrdinalGroupFactory(), dependencyResolver, accessHierarchies.outputHierarchy, accessHierarchies.destroyableHierarchy, coordinator, resolver, null, false, false)
    }

    def "resolves the relationships of tasks in jobs"() {
        given:
        def a = task("a")
        def b = task("b", dependsOn: [a])

        when:
        addToGraphAndPopulate([b])

        then:
        executes(a, b)
        jobsRun == 1
    }
}
