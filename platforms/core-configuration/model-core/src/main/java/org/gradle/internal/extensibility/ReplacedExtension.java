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

package org.gradle.internal.extensibility;

import org.gradle.api.model.ReplacedByType;
import org.gradle.internal.code.UserCodeApplicationContext;
import org.gradle.internal.code.UserCodeSource;
import org.gradle.internal.deprecation.DeprecationLogger;
import org.gradle.internal.deprecation.DeprecationMessageBuilder;
import org.gradle.internal.service.ServiceLookup;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

/**
 * Reports the usage of an extension whose public type is annotated with {@link ReplacedByType}.
 */
@NullMarked
class ReplacedExtension {
    private final String name;
    private final ReplacedByType replacedBy;
    @Nullable
    private final UserCodeApplicationContext userCodeContext;
    /**
     * The plugin or script that registered the extension, if known.
     */
    @Nullable
    private final UserCodeSource owner;

    private ReplacedExtension(String name, ReplacedByType replacedBy, @Nullable UserCodeApplicationContext userCodeContext) {
        this.name = name;
        this.replacedBy = replacedBy;
        this.userCodeContext = userCodeContext;
        this.owner = currentSource(userCodeContext);
    }

    /**
     * Returns {@code null} when the type has not been replaced.
     */
    @Nullable
    static ReplacedExtension of(String name, Class<?> publicType, @Nullable ServiceLookup services) {
        ReplacedByType replacedBy = publicType.getAnnotation(ReplacedByType.class);
        if (replacedBy == null) {
            return null;
        }
        UserCodeApplicationContext userCodeContext = services == null ? null : (UserCodeApplicationContext) services.find(UserCodeApplicationContext.class);
        return new ReplacedExtension(name, replacedBy, userCodeContext);
    }

    Class<?> getReplacementType() {
        return replacedBy.value();
    }

    /**
     * Emits a deprecation warning, unless the extension is used by the plugin that registered it.
     *
     * @param replacementName The name of the extension to use instead, if there is exactly one of the replacement type.
     */
    void nagUser(@Nullable String replacementName) {
        UserCodeSource caller = currentSource(userCodeContext);
        if (caller != null && owner != null && isSameSource(caller, owner)) {
            return;
        }
        DeprecationMessageBuilder<?> builder = DeprecationLogger.deprecate("The '" + name + "' extension")
            .withProblemName("Replaced extension")
            .withAdvice(replacementName == null
                ? "Use an extension of type '" + getReplacementType().getName() + "' instead."
                : "Use the '" + replacementName + "' extension instead.");
        if (caller instanceof UserCodeSource.Binary) {
            // The location of the warning can be a script that only applies the plugin
            builder = builder.withContext("The extension was accessed by " + caller.getDisplayName().getDisplayName() + ".");
        }
        String ownerName = owner == null ? "the plugin that provides it" : owner.getDisplayName().getDisplayName();
        builder.willBeRemovedInPluginVersion(ownerName, replacedBy.removedIn())
            .undocumented()
            .nagUser();
    }

    @Nullable
    private static UserCodeSource currentSource(@Nullable UserCodeApplicationContext userCodeContext) {
        UserCodeApplicationContext.Application application = userCodeContext == null ? null : userCodeContext.current();
        return application == null ? null : application.getSource();
    }

    /**
     * Compares plugins by class, because a plugin can be applied to several projects.
     */
    private static boolean isSameSource(UserCodeSource first, UserCodeSource second) {
        if (first instanceof UserCodeSource.Binary && second instanceof UserCodeSource.Binary) {
            return ((UserCodeSource.Binary) first).getClassName().equals(((UserCodeSource.Binary) second).getClassName());
        }
        return first == second;
    }
}
