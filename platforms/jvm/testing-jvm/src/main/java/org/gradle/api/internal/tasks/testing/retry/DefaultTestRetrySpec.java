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

package org.gradle.api.internal.tasks.testing.retry;

import org.gradle.api.Action;
import org.gradle.api.model.ObjectFactory;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.testing.TestRetrySpec;
import org.gradle.testretry.TestRetryTaskExtension;

import javax.inject.Inject;

/**
 * The object behind {@code Test.getRetry()}. SPIKE: it also implements the shadowed type of the external test-retry plugin,
 * so the very same object can be registered as the {@code retry} extension by the shadowed plugin class.
 */
public abstract class DefaultTestRetrySpec implements TestRetryTaskExtension {

    private final Filter filter;
    private final ClassRetryCriteria classRetry;
    // Plain field rather than a lookup on the task's extension container at execution time, so that it survives the configuration cache.
    private boolean registeredAsExtension;

    @Inject
    @SuppressWarnings("this-escape")
    public DefaultTestRetrySpec(ObjectFactory objects) {
        this.filter = objects.newInstance(Filter.class);
        this.classRetry = objects.newInstance(ClassRetryCriteria.class);
        getMaxRetries().convention(0);
        getMaxFailures().convention(0);
        getFailOnPassedAfterRetry().convention(false);
        getFailOnSkippedAfterRetry().convention(true);
    }

    @Override
    public Filter getFilter() {
        return filter;
    }

    @Override
    public void filter(Action<? super TestRetrySpec.Filter> action) {
        action.execute(filter);
    }

    @Override
    public ClassRetryCriteria getClassRetry() {
        return classRetry;
    }

    @Override
    public void classRetry(Action<? super TestRetrySpec.ClassRetryCriteria> action) {
        action.execute(classRetry);
    }

    @Internal
    public boolean isRegisteredAsExtension() {
        return registeredAsExtension;
    }

    public void markRegisteredAsExtension() {
        this.registeredAsExtension = true;
    }
}
