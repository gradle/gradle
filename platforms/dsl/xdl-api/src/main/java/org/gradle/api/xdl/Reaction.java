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
 * Build logic that reacts to an evaluated XDL configuration. A plugin implements this interface and
 * binds the class to its carrier plugin with {@link BindReaction}. The runtime calls {@link #on} for
 * each dispatch point whose facade is a {@code T}, in a context assignable to {@code C}. The dispatch
 * points are the root, each activated extension and each nested record value. When {@code T} is
 * a trait facade, the reaction fires for every root, extension and record declared {@code with} that
 * trait. The runtime logs a warning for an activated root or extension that no reaction handles, and
 * none for a record.
 *
 * <p>A reaction is stateless. It declares no instance field, anywhere in its class hierarchy, and
 * the registration of its carrier rejects one that does. The runtime guarantees nothing about the
 * identity, reuse, number or construction time of its instances, and may call one reaction
 * concurrently for different projects. A reaction reads all its inputs from the parameters of
 * {@link #on}.
 *
 * @param <T> the facade of the dispatch point: a generated type carrying {@link Facade}, or one of
 * {@link Facade}, {@link RootFacade} and {@link ExtensionFacade}
 * @param <C> the Gradle object the reaction configures, a {@code Settings} or a {@code Project}
 * @since 9.10.0
 */
@Incubating
public interface Reaction<T, C> {

    /**
     * Reacts to one dispatch point. {@code data} is its facade, {@code context} the Gradle object to
     * configure, and {@code scope} the navigation over the enclosing configuration.
     *
     * @since 9.10.0
     */
    void on(T data, C context, ReactionScope scope);
}
