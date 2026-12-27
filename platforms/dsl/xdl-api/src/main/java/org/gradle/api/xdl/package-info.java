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

// The `build.gradle.kts` of this project states why the module is Java and does not depend on the XDL evaluator.
/**
 * The Gradle-facing XDL API: the reaction SPI, the plugin-defaults wire annotation, the base types
 * of the generated facades and the accessor interface the facades read through.
 */
@NullMarked
package org.gradle.api.xdl;

import org.jspecify.annotations.NullMarked;
