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

package org.gradle.api.xdl.internal;

import org.gradle.internal.service.scopes.Scope;
import org.gradle.internal.service.scopes.ServiceScope;
import org.jspecify.annotations.Nullable;

/**
 * The hand-off of a build's frozen {@link UniverseComposition} from the settings apply to the sync
 * model builders. The provider registers an implementation as a build-scoped service and freezes the
 * composition into it. A sync model builder looks the service up and builds the build-scripts universe
 * from it. Without the hand-off a model builder derives the composition again from live settings state,
 * a second construction that can diverge from the composition the build evaluated. See
 * {@code platforms/dsl/docs/xdl/builtin-ecosystem-schemas.md},
 * "The universe composition and the sync/LSP hand-off".
 *
 * <p>Deliberate: the type is in {@code org.gradle.api.xdl.internal}, in the jar of the Gradle
 * API layer, and not in an {@code xdl.*} package of another module. Gradle can load a model builder
 * from an init-script classpath that a tool injects into the build. The parent of its classloader is the Gradle API
 * classloader, which exports {@code org.gradle} and a few more packages from the distribution, and
 * nothing under {@code xdl}. So a class of an {@code xdl.*} package there is not the same {@code Class}
 * as the class Gradle loads from the distribution. A lookup of a service keyed by one would find nothing
 * across that boundary. The reaction SPI annotations are in this jar for the same reason; see the
 * hand-off section named above.
 * The {@code internal} package keeps the seam out of the Gradle public API.
 */
@ServiceScope(Scope.Build.class) // The build scope spans the write at settings time and the read at model-build time.
public interface UniverseCompositionHolder {

    /**
     * Freezes the composition of this build. The settings apply calls it at most once per build, when
     * the inputs of the universe are complete. That is after the settings apply assembles the schema
     * registry and loads the applied carriers, whose {@link org.gradle.api.xdl.PluginDefaults} the
     * composition includes. It is before {@code projectsLoaded} and before Gradle builds any tooling
     * model, so that the freeze happens-before every read. An apply that fails before that point leaves
     * the holder unfrozen, and the model request fails with it.
     *
     * <p>A later evaluation failure fails the apply with the holder frozen. An evaluation error does
     * not change what the universe is made of. A failed configuration serves no model, so nothing reads
     * the frozen value.
     */
    void freeze(UniverseComposition composition);

    /**
     * The frozen composition, or null when no routed settings apply froze one.
     *
     * <p>Deliberate: a frozen composition with nothing beyond the bootstrap is an answer, not an absence.
     * A consumer falls back to a best-effort composition only on null; see the hand-off section that
     * the doc comment of this type cites.
     */
    @Nullable
    UniverseComposition composition();
}
