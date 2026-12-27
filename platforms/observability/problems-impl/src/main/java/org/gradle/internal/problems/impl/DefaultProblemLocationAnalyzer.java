/*
 * Copyright 2022 the original author or authors.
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

package org.gradle.internal.problems.impl;

import org.gradle.internal.problems.ProblemLocationAnalyzer;
import org.gradle.internal.problems.RegisteredScript;
import org.gradle.internal.problems.RegisteredScripts;
import org.gradle.internal.problems.failure.Failure;
import org.gradle.internal.problems.failure.InternalStackTraceClassifier;
import org.gradle.internal.problems.failure.StackFramePredicate;
import org.gradle.problems.Location;
import org.jspecify.annotations.Nullable;

import java.util.List;

class DefaultProblemLocationAnalyzer implements ProblemLocationAnalyzer {

    private static final StackFramePredicate GRADLE_CODE = (frame, relevance) -> InternalStackTraceClassifier.isGradleCall(frame.getClassName());

    private final RegisteredScripts registeredScripts;

    @SuppressWarnings("this-escape")
    public DefaultProblemLocationAnalyzer(RegisteredScripts registeredScripts) {
        this.registeredScripts = registeredScripts;
    }

    @Override
    @Nullable
    public Location locationForUsage(Failure failure, boolean fromException) {
        List<StackTraceElement> stack = failure.getStackTrace();
        int startPos;
        int endPos;
        if (fromException) {
            // When analysing an exception stack trace, consider all the user code in the stack.
            // This is because we cannot tell the difference between:
            // - a validation exception thrown in user code that is called from other user code, where the caller should be blamed
            // - an unexpected exception thrown in user code that is called from other user code, where the called code should be blamed
            // So, for now, just blame the first user code that can be identified. This gives the user some clues for where to start
            startPos = 0;
            endPos = stack.size();
        } else {
            // When analysing a problem stack trace, consider only the deepest user code with a location in the stack.
            startPos = getStartPosWithLocation(failure);
            if (startPos == -1) {
                // No user code in the stack
                return null;
            }
            // Treat Gradle code as the boundary to allow stepping over JDK and Groovy calls
            endPos = failure.indexOfStackFrame(startPos + 1, GRADLE_CODE);
            if (endPos == -1) {
                endPos = stack.size();
            }
        }

        return locationFromStackRange(startPos, endPos, stack);
    }

    private static int getStartPosWithLocation(Failure failure) {
        int startPos = -1;
        List<StackTraceElement> stackTrace = failure.getStackTrace();
        do {
            startPos = failure.indexOfStackFrame(startPos + 1, StackFramePredicate.USER_CODE);
        } while (startPos >= 0 && stackTrace.get(startPos).getLineNumber() < 0);
        return startPos;
    }

    @Nullable
    private Location locationFromStackRange(int startPos, int endPos, List<StackTraceElement> stack) {
        for (int i = startPos; i < endPos; i++) {
            Location location = tryGetLocation(stack.get(i));
            if (location != null) {
                return location;
            }
        }
        return null;
    }

    @Nullable
    private Location tryGetLocation(StackTraceElement frame) {
        int lineNumber = frame.getLineNumber();
        if (lineNumber < 0) {
            return null;
        }

        String fileName = frame.getFileName();
        if (fileName == null) {
            return null;
        }
        RegisteredScript source = registeredScripts.scriptFor(fileName);
        if (source == null) {
            return null;
        }

        return new Location(source.getLongDisplayName(), source.getShortDisplayName(), source.getFileName(), lineNumber);
    }
}
