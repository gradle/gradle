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

package org.gradle.api.xdl;

import org.gradle.api.Incubating;

/**
 * The marker of the generated facades a {@link Reaction} is meant to bind to: the facade of an XDL
 * root, extension, record or trait. No other generated type carries it. A refinement is a Java
 * {@code record} or, for a {@code Symbol} set, an {@code enum}, and a union is a
 * {@code sealed interface}. Three kinds of union branch are nested wrapper {@code record}s: a
 * primitive, a container, and a named type the same run does not generate in the union's package.
 * These are values, and a union is a choice between branches. Nothing refuses a reaction bound to
 * one today. A reaction bound to a union fires at each record value whose facade the union permits,
 * wherever the value stands. A reaction bound to a value never fires.
 *
 * <p>A root, extension or record facade declares
 * {@code static X from(ConfigurationNode, ProviderFactory)}, which the Gradle runtime calls to project
 * an evaluated node into a reaction's data. A trait facade is only a supertype and declares no
 * {@code from}. The Gradle runtime builds a dispatch point through the facade of the declaration that
 * carries the trait.
 * A value declares a {@code from} too, with one argument when nothing it contains is an XDL record.
 *
 * @since 9.10.0
 */
@Incubating
public interface Facade {
}
