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

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.gradle.api.Incubating;

/**
 * The defaults and presets that a plugin contributes to each build that applies it, on the
 * {@code Plugin<Settings>} class that the plugin's build generates from its
 * {@code src/main/xdl/<plugin-id>.xdl}.
 * Only the defaults of the plugins a build applies take effect, since the runtime reads the
 * annotation from the carriers of the applied plugins. It reads the annotation reflectively, as it
 * reads {@link BindReaction}. The plugin declares its authority in the annotation, and the runtime does
 * not derive it from dependency resolution.
 *
 * <p>{@link #defaults} and {@link #presets} carry the two rule slots of the descriptor, as text of
 * the configuration language. Each is the property name, followed by the source text of its value.
 * The consuming build parses the text again and resolves it against its registry. The text resolves
 * there as at the plugin's build, since it names only declarations of the plugin's dependency
 * closure. A bare rule head is the exception. It is ambiguous there when another declaration of the
 * consuming build also matches it. The consuming build composes the rules and the presets of each
 * applied plugin below those of its settings file and of its projects. In the authority order of the
 * applied plugins, the defaults of a plugin take precedence over those of the plugins it depends on.
 *
 * @since 9.10.0
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
@Incubating
public @interface PluginDefaults {

    /**
     * The id of the plugin, its contributor identity in the authority order of the defaults.
     *
     * @since 9.10.0
     */
    String pluginId();

    /**
     * The {@code [default]}-typed rule list of the descriptor, as text of the configuration language
     * ({@code defaults [ ... ]}); empty when the plugin declares none.
     *
     * @since 9.10.0
     */
    String defaults() default "";

    /**
     * The {@code [String: default]}-typed named-rule table of the descriptor, as text of the
     * configuration language ({@code presets [ ... ]}); empty when the plugin declares none.
     *
     * @since 9.10.0
     */
    String presets() default "";

    /**
     * The ids of the plugins this plugin depends on, sorted. They are the {@code plugins} list of its
     * descriptor, which the plugin's build validates, and the plugin's edges in the authority order.
     *
     * @since 9.10.0
     */
    String[] dependsOn() default {};
}
