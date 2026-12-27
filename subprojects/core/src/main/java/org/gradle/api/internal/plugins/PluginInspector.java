/*
 * Copyright 2014 the original author or authors.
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

package org.gradle.api.internal.plugins;

import org.gradle.api.Plugin;
import org.gradle.internal.service.scopes.Scope;
import org.gradle.internal.service.scopes.ServiceScope;

import javax.annotation.concurrent.ThreadSafe;

@ServiceScope(Scope.Global.class)
@ThreadSafe
public class PluginInspector {

    public <T> PotentialPlugin<T> inspect(Class<T> type) {
        return new ClassPotentialPlugin<>(type, Plugin.class.isAssignableFrom(type));
    }

    private static class ClassPotentialPlugin<T> implements PotentialPlugin<T> {

        private final Class<T> clazz;
        private final boolean isPlugin;

        public ClassPotentialPlugin(Class<T> clazz, boolean isPlugin) {
            this.clazz = clazz;
            this.isPlugin = isPlugin;
        }

        @Override
        public Class<T> asClass() {
            return clazz;
        }

        @Override
        public boolean isPlugin() {
            return isPlugin;
        }
    }
}
