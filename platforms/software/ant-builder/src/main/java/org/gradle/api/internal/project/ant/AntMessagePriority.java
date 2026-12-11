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

package org.gradle.api.internal.project.ant;

import org.gradle.api.logging.LogLevel;
import org.jspecify.annotations.NullMarked;

/**
 * Represents the normal Ant message priorities.
 */
@NullMarked
public enum AntMessagePriority {
    DEBUG(LogLevel.DEBUG),
    VERBOSE(LogLevel.DEBUG),
    INFO(LogLevel.INFO),
    WARN(LogLevel.WARN),
    ERROR(LogLevel.ERROR);

    private final LogLevel defaultLogLevel;

    AntMessagePriority(LogLevel defaultLogLevel) {
        this.defaultLogLevel = defaultLogLevel;
    }

    /**
     * Returns the Gradle log level that messages of this priority are logged at by default.
     */
    public LogLevel getDefaultLogLevel() {
        return defaultLogLevel;
    }

    public static AntMessagePriority from(int messagePriority) {
        switch (messagePriority) {
            case org.apache.tools.ant.Project.MSG_ERR:
                return ERROR;
            case org.apache.tools.ant.Project.MSG_WARN:
                return WARN;
            case org.apache.tools.ant.Project.MSG_INFO:
                return INFO;
            case org.apache.tools.ant.Project.MSG_VERBOSE:
                return VERBOSE;
            case org.apache.tools.ant.Project.MSG_DEBUG:
                return DEBUG;
            default:
                throw new IllegalArgumentException();
        }
    }
}
