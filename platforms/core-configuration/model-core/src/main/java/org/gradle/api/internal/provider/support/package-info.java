/*
 * Copyright 2025 the original author or authors.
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

/**
 * Classes and interfaces that help provide syntactic sugar for Providers and Properties.
 *
 * <h2>Compound assignment support</h2>
 * <p>
 * Groovy implements {@code a += b} as {@code a = a + b}, so overloading {@code plus} would also enable a self-referencing {@code a = a + b}.
 * To support only {@code +=}, {@link org.gradle.api.internal.provider.support.CompoundAssignmentTransformer} rewrites
 * {@code a += b} into {@code (a = a.forCompoundAssignment() + b).toAssignmentResult()}.
 * <p>
 * A type takes part in this protocol by providing:
 * <ol>
 *     <li>a public Groovy extension method {@code forCompoundAssignment} that returns a public stand-in with {@code plus} overloads;</li>
 *     <li>a sum, returned by {@code plus}, that implements {@link org.gradle.api.internal.provider.support.CompoundAssignmentResult}
 *     and is a usable value on its own, as it becomes the value of a variable on the left-hand side;</li>
 *     <li>handling of its own sum in {@link org.gradle.api.internal.provider.support.LazyGroovySupport#setFromAnyValue(Object)},
 *     which turns {@code bean.prop += b} into an in-place update of {@code prop}.</li>
 * </ol>
 * Compiled Groovy code may reference the extension methods and stand-ins, so they must stay binary compatible.
 */
@org.jspecify.annotations.NullMarked
package org.gradle.api.internal.provider.support;
