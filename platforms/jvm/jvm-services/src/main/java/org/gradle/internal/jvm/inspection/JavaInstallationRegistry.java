/*
 * Copyright 2024 the original author or authors.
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

package org.gradle.internal.jvm.inspection;

import org.gradle.internal.service.scopes.Scope;
import org.gradle.internal.service.scopes.ServiceScope;
import org.gradle.jvm.toolchain.internal.InstallationLocation;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.io.File;
import java.util.List;


@NullMarked
@ServiceScope({ Scope.Build.class, Scope.Global.class })
public interface JavaInstallationRegistry {

    /**
     * Returns the probed metadata for all known Java installations.
     */
    List<JvmToolchainMetadata> toolchains();

    /**
     * Returns the probed metadata for the given Java home, if available.
     */
    @Nullable JvmToolchainMetadata findToolchain(File javaHome);

    void addInstallation(InstallationLocation downloadedInstallation);

}
