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

package org.gradle.api.tasks.util.internal;

import com.google.common.collect.ImmutableList;
import org.apache.tools.ant.DirectoryScanner;
import org.gradle.api.tasks.util.PatternSet;
import org.jspecify.annotations.Nullable;

import java.util.Arrays;
import java.util.Objects;
import java.util.function.Function;

public class PatternSets {
    private static final PatternSetFactory PATTERN_SET_FACTORY = new DefaultPatternSetFactory(PatternSpecFactory.INSTANCE);

    @Nullable
    private static volatile Function<PatternSet, PatternSpecFactory> patternSpecFactoryAccessor;

    /**
     * {@link PatternSet} is public API. It calls this method to give internal code access to its factory without a new public method.
     */
    public static void setPatternSpecFactoryAccessor(Function<PatternSet, PatternSpecFactory> accessor) {
        patternSpecFactoryAccessor = accessor;
    }

    /**
     * The default excludes of the build that created the pattern set, or null when the pattern set uses the shared ones.
     */
    public static @Nullable ImmutableList<String> getOwnDefaultExcludes(PatternSet patternSet) {
        return getPatternSpecFactory(patternSet).getOwnDefaultExcludes();
    }

    /**
     * Creates a pattern set that applies the given default excludes, whatever build the factory belongs to.
     *
     * @param ownDefaultExcludes the result of {@link #getOwnDefaultExcludes(PatternSet)}, null for the shared ones
     */
    public static PatternSet createPatternSet(PatternSetFactory factory, @Nullable ImmutableList<String> ownDefaultExcludes) {
        PatternSpecFactory patternSpecFactory = getPatternSpecFactory(factory.createPatternSet()).withOwnDefaultExcludes(ownDefaultExcludes);
        return new DefaultPatternSetFactory(patternSpecFactory).createPatternSet();
    }

    /**
     * A copy of the pattern set that keeps the default excludes that apply to it now. A pattern set
     * that uses the shared ones follows their later changes otherwise.
     */
    public static PatternSet withCurrentDefaultExcludes(PatternSet patternSet) {
        if (getOwnDefaultExcludes(patternSet) != null) {
            return patternSet;
        }
        if (patternSet instanceof IntersectionPatternSet) {
            // Both parts create their specs with the factory of the other pattern set
            PatternSet other = withCurrentDefaultExcludes(((IntersectionPatternSet) patternSet).getOther());
            PatternSet copy = new IntersectionPatternSet(other);
            copy.setCaseSensitive(patternSet.isCaseSensitive());
            copy.setIncludes(patternSet.getIncludesView());
            copy.setExcludes(patternSet.getExcludesView());
            copy.includeSpecs(patternSet.getIncludeSpecsView());
            copy.excludeSpecs(patternSet.getExcludeSpecsView());
            return copy;
        }
        ImmutableList<String> current = ImmutableList.sortedCopyOf(Arrays.asList(DirectoryScanner.getDefaultExcludes()));
        PatternSpecFactory patternSpecFactory = getPatternSpecFactory(patternSet).withOwnDefaultExcludes(current);
        return new DefaultPatternSetFactory(patternSpecFactory).createPatternSet().copyFrom(patternSet);
    }

    private static PatternSpecFactory getPatternSpecFactory(PatternSet patternSet) {
        // An instance exists, so the class has set the accessor
        return Objects.requireNonNull(patternSpecFactoryAccessor).apply(patternSet);
    }

    /**
     * Should use as an injected service instead.
     *
     * @deprecated Should use as an injected service instead.
     */
    @Deprecated
    public static PatternSetFactory getNonCachingPatternSetFactory() {
        return PATTERN_SET_FACTORY;
    }
}
