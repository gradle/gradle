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

import java.io.File;
import java.util.List;
import org.gradle.api.xdl.PluginDefaults;
import org.jspecify.annotations.Nullable;

/**
 * The inputs of one build's schema universe, as the settings evaluation composed them. They are the
 * bootstrap schemas, the schema roots of the settings plugin classpath, the applied builds and the
 * defaults contributions of the applied plugins. The provider composes it, and the registry assembly
 * reads it. The settings apply freezes it into {@link UniverseCompositionHolder} for the sync model
 * builders, so that the universe they build is the one the build evaluated. See
 * {@code platforms/dsl/docs/xdl/builtin-ecosystem-schemas.md},
 * "The universe composition and the sync/LSP hand-off".
 *
 * <p>Deliberate: every method of this type and of its nested types returns a type of the Java
 * Development Kit or of this package. It never returns a class of an {@code xdl.*} package; see
 * {@link UniverseCompositionHolder} for the classloader boundary. An {@code xdl.*} type in a signature
 * here would compile and load on both sides, and fail at the consumer's call with a
 * {@code LinkageError}.
 *
 * <p>Evolution is additive only. A build may compile the consumer against another copy of this
 * interface than the copy the distribution registered. A member that a maintainer removes or changes
 * then fails with a {@code NoSuchMethodError}.
 *
 * <p>A consumer reads {@link ClasspathRootEntry#getDirectory()} before the build ends, and carries text,
 * not paths, across builds. The reachable graph is value data, with no {@code Class}, {@code ClassLoader} or
 * resolution result, so a frozen composition does not reference the settings plugin classloader.
 */
public interface UniverseComposition {

    /**
     * The bootstrap schemas the evaluation folded, as text.
     *
     * <p>Deliberate: the composition carries them, and the consumer does not read them again, so that
     * the consumer reads the distribution's bootstrap. Under version skew a copy bundled with the
     * consumer may differ.
     */
    List<BootstrapSchema> getBootstrapSchemas();

    /**
     * Every schema root that an artifact transform extracts from the settings plugin classpath,
     * project-owned and external alike, in the order of the resolved artifacts. An applied built-in
     * ecosystem's library is one of them, with its module coordinate as its owner. Core plugin
     * resolution adds it to the settings classpath.
     */
    List<ClasspathRootEntry> getClasspathRoots();

    /**
     * The project components of the settings plugin classpath, transitively, that is the builds whose
     * plugins this build applies.
     *
     * <p>Deliberate: the settings evaluation reads them from the resolution result, the component graph,
     * and does not derive them from {@link #getClasspathRoots()}. A plugin jar with no schema produces no
     * schema root, and this build still applies a plugin of its build. See the hand-off section that the
     * doc comment of this type cites.
     */
    List<AppliedBuildEntry> getAppliedBuilds();

    /**
     * The defaults contributions of the applied plugins, which the settings evaluation reads from the
     * {@link PluginDefaults} of their carriers.
     */
    List<PluginDefaultEntry> getPluginDefaults();

    interface BootstrapSchema {
        /** The document name the schema's diagnostics carry. */
        String getDocumentName();

        String getSource();
    }

    /**
     * One schema root of the settings plugin classpath: an artifact transform's output directory for one
     * jar, and the identity of the jar's owner.
     */
    interface ClasspathRootEntry {
        /**
         * The extracted directory of the jar, an artifact-transform output in the user home's
         * transforms cache. Cache cleanup removes it when the entry is older than the retention for
         * created resources. A consumer therefore reads it in the composing invocation, and does not
         * keep it.
         */
        File getDirectory();

        /**
         * The display name of the owning component ({@code "com.example:plugin:1.0"}), for
         * diagnostics; null when unknown.
         */
        @Nullable
        String getOwner();

        /** The path of the owning build when the owner is a project component; null for an external module. */
        @Nullable
        String getOwningBuildPath();

        /**
         * The path of the owning project in that build when the owner is a project component; null
         * for an external module.
         */
        @Nullable
        String getOwningProjectPath();
    }

    /** A project component of the settings plugin classpath, a build whose plugin this build applies. */
    interface AppliedBuildEntry {
        String getBuildPath();

        /** The path of the project in that build. */
        String getProjectPath();
    }

    /** The {@link PluginDefaults} of one applied plugin: its rule text and its authority edges. */
    interface PluginDefaultEntry {
        /** The id of the plugin; see {@link PluginDefaults#pluginId()}. */
        String getPluginId();

        /** The rule list, as text of the configuration language; see {@link PluginDefaults#defaults()}. */
        String getDefaults();

        /**
         * The named-rule table, as text of the configuration language; see {@link PluginDefaults#presets()}.
         * The composition carries it so that a consumer can read it with no change to this interface.
         */
        String getPresets();

        /** The ids of the plugins the plugin depends on; see {@link PluginDefaults#dependsOn()}. */
        List<String> getDependsOn();
    }
}
