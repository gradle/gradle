/*
 * Copyright 2015 the original author or authors.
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
package org.gradle.api.artifacts.component;

/**
 * An identifier for a library instance that is built as part of the current build.
 *
 * @deprecated The Gradle software model is deprecated and will be removed in Gradle 10. Use the new component model (e.g. {@code cpp-application}, {@code cpp-library}, {@code swift-application}, {@code swift-library}, {@code xctest}) instead.
 * @since 2.6
 */
@Deprecated
public interface LibraryBinaryIdentifier extends ComponentIdentifier {

    /**
     * The project path of the library.
     * @return The project path of the library.
     * @since 2.6
     */
    String getProjectPath();

    /**
     * The name of the library
     * @return the name of the library
     * @since 2.6
     */
    String getLibraryName();

    /**
     * The variant of the library.
     * @return the variant identifier of the library.
     * @since 2.6
     */
    String getVariant();
}
