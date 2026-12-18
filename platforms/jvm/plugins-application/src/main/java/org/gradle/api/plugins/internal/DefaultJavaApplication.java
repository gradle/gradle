/*
 * Copyright 2018 the original author or authors.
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

package org.gradle.api.plugins.internal;

import org.gradle.api.Project;
import org.gradle.api.file.CopySpec;
import org.gradle.api.model.ObjectFactory;
import org.gradle.api.plugins.JavaApplication;

import java.util.Collections;

public abstract class DefaultJavaApplication implements JavaApplication {
    private CopySpec applicationDistribution;

    @SuppressWarnings("this-escape")
    public DefaultJavaApplication(ObjectFactory objectFactory, Project project) {
        this.applicationDistribution = project.copySpec();
        getApplicationDefaultJvmArgs().convention(Collections.emptyList());
        getExecutableDir().convention("bin");
    }

    @Override
    public void setApplicationName(String applicationName) {
        getApplicationName().set(applicationName);
    }

    @Override
    public void setApplicationDefaultJvmArgs(Iterable<String> applicationDefaultJvmArgs) {
        getApplicationDefaultJvmArgs().set(applicationDefaultJvmArgs);
    }

    @Override
    public void setExecutableDir(String executableDir) {
        getExecutableDir().set(executableDir);
    }

    @Override
    public CopySpec getApplicationDistribution() {
        return applicationDistribution;
    }

    @Override
    public void setApplicationDistribution(CopySpec applicationDistribution) {
        this.applicationDistribution = applicationDistribution;
    }
}
