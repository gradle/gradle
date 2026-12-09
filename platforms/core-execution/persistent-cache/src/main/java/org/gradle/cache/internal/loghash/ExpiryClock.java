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
package org.gradle.cache.internal.loghash;

import java.util.function.IntSupplier;

/**
 * Counts cache days: calendar days on which the cache was opened for writing. Each entry is stamped with the
 * cache day of its last use, and expires when it was not used for more than {@code expiryDays} cache days.
 */
final class ExpiryClock {
    /** Stamps have 16 bits. */
    static final int MAX_CACHE_DAY = 0xFFFF;

    private final int expiryDays;
    private final int touchInterval;
    private final IntSupplier currentEpochDay;
    private int calendarDay;
    private int cacheDay;
    private int lastSweepDay;

    /** {@code expiryDays} 0 disables expiry. */
    ExpiryClock(int expiryDays, IntSupplier currentEpochDay) {
        this.expiryDays = expiryDays;
        this.touchInterval = Math.max(1, expiryDays / 4);
        this.currentEpochDay = currentEpochDay;
    }

    boolean isEnabled() {
        return expiryDays > 0;
    }

    int calendarDay() {
        return calendarDay;
    }

    int cacheDay() {
        return cacheDay;
    }

    int lastSweepDay() {
        return lastSweepDay;
    }

    static boolean isPlausible(int calendarDay, int cacheDay, int lastSweepDay) {
        return calendarDay >= 0 && 0 <= lastSweepDay && lastSweepDay <= cacheDay && cacheDay <= MAX_CACHE_DAY;
    }

    void restore(int calendarDay, int cacheDay, int lastSweepDay) {
        this.calendarDay = calendarDay;
        this.cacheDay = cacheDay;
        this.lastSweepDay = lastSweepDay;
    }

    void startFresh() {
        restore(isEnabled() ? currentEpochDay.getAsInt() : 0, 0, 0);
    }

    /**
     * For a file whose stored clock was lost. The clock may go back, which only keeps entries longer.
     * Returns whether the clock needs to be stored.
     */
    boolean recover(int newestStamp) {
        restore(isEnabled() ? currentEpochDay.getAsInt() : 0, newestStamp, newestStamp);
        return isEnabled();
    }

    /**
     * Starts the next cache day if the calendar day is later than the stored one. A calendar day that goes back
     * changes nothing. Returns whether the clock needs to be stored.
     */
    boolean advance() {
        if (!isEnabled()) {
            return false;
        }
        int today = currentEpochDay.getAsInt();
        if (today <= calendarDay) {
            return false;
        }
        calendarDay = today;
        cacheDay = Math.min(MAX_CACHE_DAY, cacheDay + 1);
        return true;
    }

    int stamp() {
        return cacheDay;
    }

    boolean isTouchDue(int stamp) {
        return isEnabled() && cacheDay - stamp >= touchInterval;
    }

    // A use leaves a stamp less than touchInterval days old, so an entry used within the last
    // expiryDays - touchInterval cache days is never expired.
    boolean isExpired(int stamp) {
        return cacheDay - stamp > expiryDays;
    }

    boolean isSweepDue() {
        return isEnabled() && cacheDay - lastSweepDay >= touchInterval;
    }

    void markSwept() {
        lastSweepDay = cacheDay;
    }
}
