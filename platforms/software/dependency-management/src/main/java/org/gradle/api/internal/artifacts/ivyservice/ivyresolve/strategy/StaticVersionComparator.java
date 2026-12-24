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

package org.gradle.api.internal.artifacts.ivyservice.ivyresolve.strategy;

import com.google.common.collect.ImmutableMap;

import java.util.Comparator;
import java.util.Locale;
import java.util.Map;

/**
 * Allows for comparison of Version instances.
 * Note that this comparator only considers the 'parts' of a version, and does not consider the part 'separators'.
 * This means that it considers `1.1.1 == 1-1-1 == 1.1-1`, and should not be used in cases where this is important.
 * One example where this comparator is inappropriate is if versions should be retained in a TreeMap/TreeSet.
 */
class StaticVersionComparator implements Comparator<Version> {
    static final Map<String, Integer> SPECIAL_MEANINGS = ImmutableMap.<String, Integer>builderWithExpectedSize(7)
                                                                            .put("dev", -1)
                                                                            .put("rc", 1)
                                                                            .put("snapshot", 2)
                                                                            .put("final", 3).put("ga", 4).put("release", 5)
                                                                            .put("sp", 6).build();
    /**
     * Compares 2 versions. Algorithm is inspired by PHP version_compare one.
     */
    @Override
    public int compare(Version version1, Version version2) {
        if (version1.equals(version2)) {
            return 0;
        }

        String[] parts1 = version1.getParts();
        String[] parts2 = version2.getParts();
        Long[] numericParts1 = version1.getNumericParts();
        Long[] numericParts2 = version2.getNumericParts();

        int i = 0;
        for (; i < parts1.length && i < parts2.length; i++) {
            String part1 = parts1[i];
            String part2 = parts2[i];

            Long numericPart1 = numericParts1[i];
            Long numericPart2 = numericParts2[i];

            boolean is1Number = isNumeric(part1, numericPart1);
            boolean is2Number = isNumeric(part2, numericPart2);

            if (part1.equals(part2)) {
                continue;
            }
            if (is1Number && !is2Number) {
                return 1;
            }
            if (is2Number && !is1Number) {
                return -1;
            }
            if (is1Number && is2Number) {
                int result = compareNumeric(part1, numericPart1, part2, numericPart2);
                if (result == 0) {
                    continue;
                }
                return result;
            }
            // both are strings, we compare them taking into account special meaning
            Integer sm1 = SPECIAL_MEANINGS.get(part1.toLowerCase(Locale.US));
            Integer sm2 = SPECIAL_MEANINGS.get(part2.toLowerCase(Locale.US));
            if (sm1 != null) {
                if (sm1.equals(sm2)) {
                    continue;
                }
                sm2 = sm2 == null ? 0 : sm2;
                return sm1 - sm2;
            }
            if (sm2 != null) {
                return -sm2;
            }
            return part1.compareTo(part2);
        }
        if (i < parts1.length) {
            return isNumeric(parts1[i], numericParts1[i]) ? 1 : -1;
        }
        if (i < parts2.length) {
            return isNumeric(parts2[i], numericParts2[i]) ? -1 : 1;
        }

        return 0;
    }

    /**
     * A part consisting only of digits is numeric even when its value does not
     * fit in a {@code long}, in which case {@link Version#getNumericParts()}
     * reports {@code null} for it. Such parts must still be ordered as numbers,
     * not as qualifiers below every numeric part.
     */
    private static boolean isNumeric(String part, Long numericPart) {
        if (numericPart != null) {
            return true;
        }
        if (part.isEmpty()) {
            return false;
        }
        for (int i = 0; i < part.length(); i++) {
            char ch = part.charAt(i);
            if (ch < '0' || ch > '9') {
                return false;
            }
        }
        return true;
    }

    private static int compareNumeric(String part1, Long numericPart1, String part2, Long numericPart2) {
        if (numericPart1 != null && numericPart2 != null) {
            return numericPart1.compareTo(numericPart2);
        }
        // At least one part overflowed long parsing; compare the digit strings
        // by value: ignoring leading zeros, a longer digit string is larger,
        // and equal-length digit strings order lexicographically.
        String digits1 = stripLeadingZeros(part1);
        String digits2 = stripLeadingZeros(part2);
        if (digits1.length() != digits2.length()) {
            return digits1.length() < digits2.length() ? -1 : 1;
        }
        return digits1.compareTo(digits2);
    }

    private static String stripLeadingZeros(String part) {
        int i = 0;
        while (i < part.length() - 1 && part.charAt(i) == '0') {
            i++;
        }
        return part.substring(i);
    }
}
