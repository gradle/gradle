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

package org.gradle.plugin.use.resolve.internal;

import com.google.common.collect.ImmutableListMultimap;
import org.gradle.internal.service.scopes.Scope;
import org.gradle.internal.service.scopes.ServiceScope;
import org.gradle.plugin.use.PluginId;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.Properties;

import static java.lang.String.format;

/**
 * The modules that a plugin of the distribution requires on the script classpath of the build that
 * requests it, by plugin id: a distribution plugin's own classes bypass artifact resolution, so a
 * library it needs on the consuming build's classpath (e.g. a built-in XDL ecosystem's published
 * schema library, served by the distribution-embedded Maven repository) is named here, and core
 * plugin resolution adds it at the running distribution's version.
 * <p>
 * The distribution build generates the manifest
 * ({@link org.gradle.api.internal.classpath.RuntimeApiInfo#getDistributionCompanionModulesProperties()}),
 * so a daemon reads it once, and requests for other plugins cost a map lookup.
 */
@NullMarked
@ServiceScope(Scope.Global.class)
public class DistributionCompanionModules {

    private final ImmutableListMultimap<String, Module> modulesByPluginId;

    private DistributionCompanionModules(ImmutableListMultimap<String, Module> modulesByPluginId) {
        this.modulesByPluginId = modulesByPluginId;
    }

    /**
     * Reads a manifest of plugin ids mapped to comma-separated {@code group:name} coordinates.
     *
     * @throws IllegalArgumentException when an entry is not of the form {@code group:name}
     */
    public static DistributionCompanionModules from(Properties manifest) {
        ImmutableListMultimap.Builder<String, Module> modules = ImmutableListMultimap.builder();
        for (String pluginId : manifest.stringPropertyNames()) {
            for (String module : manifest.getProperty(pluginId).split(",")) {
                String coordinates = module.trim();
                if (coordinates.isEmpty()) {
                    continue;
                }
                int separator = coordinates.indexOf(':');
                if (separator <= 0 || separator != coordinates.lastIndexOf(':') || separator == coordinates.length() - 1) {
                    throw new IllegalArgumentException(format(
                        "Invalid distribution companion module '%s' of plugin '%s'; expected 'group:name'.", coordinates, pluginId
                    ));
                }
                modules.put(pluginId, new Module(coordinates.substring(0, separator), coordinates.substring(separator + 1)));
            }
        }
        return new DistributionCompanionModules(modules.build());
    }

    /**
     * The companion modules of the plugin with the given id, as the plugin registry located it;
     * empty for a plugin that declares none.
     */
    public List<Module> of(PluginId pluginId) {
        return modulesByPluginId.get(pluginId.getId());
    }

    /**
     * The {@code group:name} coordinates of a companion module.
     */
    public static final class Module {
        private final String group;
        private final String name;

        public Module(String group, String name) {
            this.group = group;
            this.name = name;
        }

        public String getGroup() {
            return group;
        }

        public String getName() {
            return name;
        }

        @Override
        public boolean equals(@Nullable Object o) {
            if (this == o) {
                return true;
            }
            if (!(o instanceof Module)) {
                return false;
            }
            Module that = (Module) o;
            return group.equals(that.group) && name.equals(that.name);
        }

        @Override
        public int hashCode() {
            return Objects.hash(group, name);
        }

        @Override
        public String toString() {
            return group + ":" + name;
        }
    }
}
