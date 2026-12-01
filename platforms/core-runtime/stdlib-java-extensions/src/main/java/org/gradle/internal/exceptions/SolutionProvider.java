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

package org.gradle.internal.exceptions;

import org.jspecify.annotations.NullMarked;

import java.util.List;

/**
 * Solutions for a problem reported by the code that catches the exception, for exceptions that can be thrown many
 * times but should be reported once. Unlike {@link ResolutionProvider}, these are not printed with the failure.
 */
@NullMarked
public interface SolutionProvider {
    List<String> getSolutions();
}
