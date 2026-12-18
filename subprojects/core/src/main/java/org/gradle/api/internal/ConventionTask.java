/*
 * Copyright 2007 the original author or authors.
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

package org.gradle.api.internal;

import groovy.lang.Closure;
import org.gradle.api.DefaultTask;
import org.gradle.api.Task;
import org.gradle.api.internal.tasks.TaskViews;
import org.gradle.api.provider.SupportsConvention;
import org.gradle.api.tasks.Internal;
import org.gradle.internal.UncheckedException;
import org.gradle.internal.extensibility.ConventionAwareHelper;
import org.gradle.internal.reflect.JavaPropertyReflectionUtil;
import org.gradle.work.DisableCachingByDefault;
import org.jspecify.annotations.Nullable;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.concurrent.Callable;

@DisableCachingByDefault(because = "Abstract super-class, not to be instantiated directly")
public abstract class ConventionTask extends DefaultTask implements IConventionAware {
    @Nullable
    private ConventionMapping conventionMapping;

    public Task conventionMapping(String property, Callable<?> mapping) {
        getConventionMapping().map(property, mapping);
        return this;
    }

    public Task conventionMapping(String property, Closure mapping) {
        getConventionMapping().map(property, mapping);
        return this;
    }

    @Override
    @Internal
    public ConventionMapping getConventionMapping() {
        if (conventionMapping == null) {
            conventionMapping = new ConventionAwareHelper(this, this::lazyProperty);
        }
        return conventionMapping;
    }

    /**
     * The property of the lazy type of this task that holds the value of an eager property, see {@link TaskViews}.
     */
    @Nullable
    private SupportsConvention lazyProperty(String propertyName) {
        Class<? extends Task> lazyType = TaskViews.viewTypeOf(getClass());
        if (lazyType == null || !TaskViews.isStateHolder(lazyType)) {
            return null;
        }
        Object lazyTask = TaskViews.viewAs(this, lazyType);
        Method getter = JavaPropertyReflectionUtil.findGetterMethod(lazyTask.getClass(), propertyName);
        if (getter == null || !SupportsConvention.class.isAssignableFrom(getter.getReturnType())) {
            return null;
        }
        try {
            return (SupportsConvention) getter.invoke(lazyTask);
        } catch (IllegalAccessException | InvocationTargetException e) {
            throw UncheckedException.throwAsUncheckedException(e);
        }
    }
}
