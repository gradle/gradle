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

package org.gradle.internal.file.impl;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import org.gradle.internal.file.FileAccessTracker;
import org.gradle.internal.time.Clock;

import java.io.File;

/**
 * Skips marks for files already marked within the given interval.
 *
 * The journal timestamps only feed LRU cleanup against a retention window of days, so re-marking
 * the same files on every build in the daemon is pure journal-write overhead. A racy or evicted
 * skip record merely costs one redundant mark.
 */
public class ThrottlingFileAccessTracker implements FileAccessTracker {

    private static final long MAX_TRACKED_FILES = 10_000L;

    private final FileAccessTracker delegate;
    private final long intervalMillis;
    private final Clock clock;
    private final Cache<File, Long> lastMarked = CacheBuilder.newBuilder().maximumSize(MAX_TRACKED_FILES).build();

    public ThrottlingFileAccessTracker(FileAccessTracker delegate, long intervalMillis, Clock clock) {
        this.delegate = delegate;
        this.intervalMillis = intervalMillis;
        this.clock = clock;
    }

    @Override
    public void markAccessed(File file) {
        long now = clock.getCurrentTime();
        Long last = lastMarked.getIfPresent(file);
        if (last == null || now - last >= intervalMillis) {
            lastMarked.put(file, now);
            delegate.markAccessed(file);
        }
    }
}
