/*
 * Copyright 2010 the original author or authors.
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
package org.gradle.api.internal.tasks.testing.retry;

import java.util.Collection;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Matches class names against glob patterns where '*' matches any sequence of characters.
 */
public final class ClassNameGlobs {

    private static final Pattern STAR = Pattern.compile("\\*");

    private final List<Pattern> patterns;

    public ClassNameGlobs(Collection<String> globs) {
        this.patterns = globs.stream().map(ClassNameGlobs::toPattern).collect(Collectors.toList());
    }

    private static Pattern toPattern(String glob) {
        String regex = STAR.splitAsStream(glob).map(Pattern::quote).collect(Collectors.joining(".*?"));
        if (glob.endsWith("*")) {
            regex = regex + ".*?";
        }
        return Pattern.compile(regex);
    }

    public boolean isEmpty() {
        return patterns.isEmpty();
    }

    public boolean anyMatch(String className) {
        return patterns.stream().anyMatch(p -> p.matcher(className).matches());
    }

    public boolean anyMatch(Collection<String> classNames) {
        return classNames.stream().anyMatch(this::anyMatch);
    }
}
