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
package org.gradle.cache.internal.btree;

import java.util.function.IntSupplier;

/**
 * Counts cache days: calendar days on which the cache was opened for writing. Each entry is stamped with the
 * cache day of its last use, and expires when it was not used for more than {@code expiryDays} cache days.
 */
final class BTreeExpiryClock {
    static final int FIRST_CACHE_DAY = 1;
    // Stamps sit in the top bits of a data block position, which must stay positive
    static final int MAX_CACHE_DAY = 0x7FFF;
    static final int STORED_SIZE = 20;
    private static final int MAGIC = 0x45585059;

    private final int expiryDays;
    private final int touchInterval;
    private final IntSupplier currentEpochDay;
    private int calendarDay;
    private int cacheDay;
    private int lastSweepDay;
    // Stamp 0 is an entry written without expiry, which counts as used on this day
    private int unstampedDay;

    /**
     * {@code expiryDays} 0 disables expiry.
     */
    BTreeExpiryClock(int expiryDays, IntSupplier currentEpochDay) {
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

    int unstampedDay() {
        return unstampedDay;
    }

    /**
     * Writes the clock as it is stored in its data block: int magic, int calendar day, int cache day, int last sweep day, int unstamped day.
     */
    void writeTo(byte[] bytes, int offset) {
        BTreeBlockImage.putInt(bytes, offset, MAGIC);
        BTreeBlockImage.putInt(bytes, offset + 4, calendarDay);
        BTreeBlockImage.putInt(bytes, offset + 8, cacheDay);
        BTreeBlockImage.putInt(bytes, offset + 12, lastSweepDay);
        BTreeBlockImage.putInt(bytes, offset + 16, unstampedDay);
    }

    /**
     * Restores the clock written by {@link #writeTo}. Returns false and changes nothing if the bytes do not hold a plausible clock.
     */
    boolean readFrom(byte[] bytes, int offset) {
        if (BTreeBlockImage.getInt(bytes, offset) != MAGIC) {
            return false;
        }
        int calendarDay = BTreeBlockImage.getInt(bytes, offset + 4);
        int cacheDay = BTreeBlockImage.getInt(bytes, offset + 8);
        int lastSweepDay = BTreeBlockImage.getInt(bytes, offset + 12);
        int unstampedDay = BTreeBlockImage.getInt(bytes, offset + 16);
        if (!isPlausible(calendarDay, cacheDay, lastSweepDay, unstampedDay)) {
            return false;
        }
        restore(calendarDay, cacheDay, lastSweepDay, unstampedDay);
        return true;
    }

    private static boolean isPlausible(int calendarDay, int cacheDay, int lastSweepDay, int unstampedDay) {
        return calendarDay >= 0 && FIRST_CACHE_DAY <= lastSweepDay && lastSweepDay <= cacheDay && cacheDay <= MAX_CACHE_DAY
            && FIRST_CACHE_DAY <= unstampedDay && unstampedDay <= cacheDay;
    }

    private void restore(int calendarDay, int cacheDay, int lastSweepDay, int unstampedDay) {
        this.calendarDay = calendarDay;
        this.cacheDay = cacheDay;
        this.lastSweepDay = lastSweepDay;
        this.unstampedDay = unstampedDay;
    }

    void startFresh() {
        restore(currentEpochDay.getAsInt(), FIRST_CACHE_DAY, FIRST_CACHE_DAY, FIRST_CACHE_DAY);
    }

    /**
     * For a file whose stored clock was lost, or that was written without expiry. The clock may go back, which only keeps entries longer.
     */
    void recover(int newestStamp) {
        int day = Math.max(FIRST_CACHE_DAY, newestStamp);
        restore(currentEpochDay.getAsInt(), day, day, day);
    }

    /**
     * Starts the next cache day if the calendar day is later than the stored one. A calendar day that goes back
     * changes nothing. Returns whether the clock needs to be stored.
     */
    boolean advance() {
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
        return cacheDay - effective(stamp) >= touchInterval;
    }

    // A use leaves a stamp less than touchInterval days old, so an entry used within the last
    // expiryDays - touchInterval cache days is never expired.
    boolean isExpired(int stamp) {
        return cacheDay - effective(stamp) > expiryDays;
    }

    boolean isSweepDue() {
        return cacheDay - lastSweepDay >= touchInterval;
    }

    void markSwept() {
        lastSweepDay = cacheDay;
    }

    private int effective(int stamp) {
        return stamp == 0 ? unstampedDay : stamp;
    }
}
