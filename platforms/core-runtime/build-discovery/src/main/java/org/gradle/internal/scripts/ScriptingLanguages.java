/*
 * Copyright 2017 the original author or authors.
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
package org.gradle.internal.scripts;

import org.gradle.scripts.ScriptingLanguage;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Registry of scripting languages.
 */
public final class ScriptingLanguages {

    private static final ScriptingLanguage GROOVY = scriptingLanguage(".gradle", "org.gradle.configuration.GroovyScriptPluginFactory");

    /**
     * All scripting languages, in the order in which Gradle looks for a script with a given name.
     * When a directory contains more than one script with the same name, Gradle runs the first one in this order.
     */
    private static final List<ScriptingLanguage> ALL =
        Collections.unmodifiableList(
            Arrays.asList(
                scriptingLanguage(".gradle.xdl", "org.gradle.xdl.provider.XdlScriptPluginFactory"),
                scriptingLanguage(".gradle.kts", "org.gradle.kotlin.dsl.provider.KotlinScriptPluginFactory"),
                GROOVY,
                scriptingLanguage(".gradle.dcl", "org.gradle.internal.declarativedsl.provider.DeclarativeDslScriptPluginFactory")
            )
        );

    public static List<ScriptingLanguage> all() {
        return ALL;
    }

    /**
     * The language used for scripts whose file name matches no known extension.
     */
    public static ScriptingLanguage defaultLanguage() {
        return GROOVY;
    }

    private static ScriptingLanguage scriptingLanguage(final String extension, final String scriptPluginFactory) {
        return new ScriptingLanguage() {
            @Override
            public String getExtension() {
                return extension;
            }

            @Override
            public String getProvider() {
                return scriptPluginFactory;
            }
        };
    }
}
