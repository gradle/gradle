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

package org.gradle.api.internal.tasks.testing;

import org.gradle.api.internal.tasks.testing.report.generic.DefaultCustomHtmlReportEntries;
import org.gradle.api.tasks.testing.CustomHtmlReportEntries;
import org.gradle.internal.instantiation.InstantiatorFactory;
import org.gradle.internal.instantiation.managed.ManagedObjectCreator;
import org.gradle.internal.instantiation.managed.ManagedObjectProvider;
import org.gradle.internal.reflect.Instantiator;
import org.gradle.internal.service.ServiceRegistry;
import org.gradle.internal.service.scopes.Scope;
import org.gradle.internal.service.scopes.ServiceScope;
import org.jspecify.annotations.NullMarked;

/**
 * A factory for testing types that can be instantiated by Gradle managed objects.
 */
@NullMarked
@ManagedObjectProvider
@ServiceScope(Scope.Project.class)
public class TestingManagedTypesFactory {
    private final Instantiator instantiator;

    public TestingManagedTypesFactory(
        InstantiatorFactory instantiatorFactory,
        ServiceRegistry serviceRegistry
    ) {
        this.instantiator = instantiatorFactory.decorate(serviceRegistry);
    }

    @ManagedObjectCreator
    public CustomHtmlReportEntries customHtmlReportEntries() {
        return instantiator.newInstance(DefaultCustomHtmlReportEntries.class);
    }
}
