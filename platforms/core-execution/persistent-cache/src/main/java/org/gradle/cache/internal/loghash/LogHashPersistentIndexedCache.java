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

import org.gradle.cache.internal.loghash.io.FastKeyHasher;
import org.gradle.cache.internal.loghash.io.LogHashFileSystem;
import org.gradle.cache.internal.indexed.PersistentIndexedCache;
import org.gradle.internal.UncheckedException;
import org.gradle.internal.serialize.Serializer;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.util.concurrent.TimeUnit;
import java.util.function.IntSupplier;

/**
 * A persistent indexed cache in a single file: a {@link FileHeader}, a {@link HashIndex} and an append-only
 * {@link EntryLog}. {@link FileCompactor} rewrites the file to grow the index or to drop dead space.
 *
 * <p>Crash safety comes from checksums and write order. Nothing is forced to disk outside a rewrite.</p>
 * <ul>
 *   <li>An entry is written before a bucket points at it.</li>
 *   <li>Entries and the header carry a CRC32. A torn or damaged entry reads as missing.</li>
 *   <li>The first write of an entry or a bucket sets a dirty flag in the header. Close clears it, unless a write
 *   failed. An open that finds the flag set recounts the index. A bucket's 2-byte stamp is written without it.</li>
 *   <li>A rewrite goes to {@code <file>.new}, which is forced to disk and then moved over the file.</li>
 * </ul>
 *
 * <p>With expiry, an entry that was not read or written for more than the given number of days of use is removed
 * by a later close. See {@link ExpiryClock}.</p>
 *
 * <p>A damaged or unreadable file reads as empty, and a file that cannot be opened for writing is served
 * read-only. A failed put, remove or close throws. A failed compaction or expiry is only logged.</p>
 *
 * <p>Not thread-safe. An instance is used by one thread at a time, for one hold of the cache's file lock.</p>
 */
@NullMarked
public class LogHashPersistentIndexedCache<K, V> implements PersistentIndexedCache<K, V> {

    private static final Logger LOGGER = LoggerFactory.getLogger(LogHashPersistentIndexedCache.class);

    /** The channel is set in every mode but {@link #CLOSED}. */
    private enum Mode {
        CLOSED,
        WRITABLE,
        /** Cannot be opened for writing: reads are served, nothing is written. */
        READ_ONLY,
        /** Read-only and not a usable cache: every key misses. */
        UNUSABLE
    }

    private enum CounterState {
        /** Not flagged dirty on disk, and the counters match it. */
        CLEAN(false, false),
        /** Flagged dirty or invalid on disk. Close writes the counters and clears the flag. */
        DIRTY(true, false),
        /** A write failed, so the counters may be wrong. The flag stays and the next open recounts. */
        UNRELIABLE(true, true),
        /** As UNRELIABLE, but the flag is not on disk: writing it failed, or the file was rewritten. */
        UNRELIABLE_NOT_FLAGGED(false, true);

        final boolean dirtyOnDisk;
        final boolean unreliable;

        CounterState(boolean dirtyOnDisk, boolean unreliable) {
            this.dirtyOnDisk = dirtyOnDisk;
            this.unreliable = unreliable;
        }

        CounterState flagged() {
            return unreliable ? UNRELIABLE : DIRTY;
        }

        CounterState failed() {
            return dirtyOnDisk ? UNRELIABLE : UNRELIABLE_NOT_FLAGGED;
        }

        CounterState fileReplaced() {
            return unreliable ? UNRELIABLE_NOT_FLAGGED : CLEAN;
        }
    }

    private final File cacheFile;
    private final LogHashFileSystem fileSystem;
    private final FastKeyHasher<K> keyHasher;
    private final ValueCodec<V> codec;
    private final FileHeader header = new FileHeader();
    private final HashIndex index = new HashIndex();
    private final EntryLog<V> log;
    private final ExpiryClock clock;
    private final FileCompactor compactor;

    private Mode mode = Mode.CLOSED;
    private LogHashFileSystem.@Nullable Channel channel;
    private CounterState counterState = CounterState.CLEAN;
    /** Set when a write for expiry failed: no touch and no sweep until the next open. */
    private boolean expirySuspended;

    public LogHashPersistentIndexedCache(File cacheFile, Serializer<K> keySerializer, Serializer<V> valueSerializer) {
        this(cacheFile, keySerializer, valueSerializer, 0);
    }

    /** {@code unusedEntryExpiryDays} 0 keeps entries until they are removed. */
    public LogHashPersistentIndexedCache(File cacheFile, Serializer<K> keySerializer, Serializer<V> valueSerializer, int unusedEntryExpiryDays) {
        this(cacheFile, keySerializer, valueSerializer, LogHashFileSystem.DEFAULT, unusedEntryExpiryDays, LogHashPersistentIndexedCache::currentEpochDay);
    }

    LogHashPersistentIndexedCache(File cacheFile, Serializer<K> keySerializer, Serializer<V> valueSerializer, LogHashFileSystem fileSystem, int unusedEntryExpiryDays, IntSupplier currentEpochDay) {
        if (unusedEntryExpiryDays < 0) {
            throw new IllegalArgumentException("Expiry days must not be negative: " + unusedEntryExpiryDays);
        }
        this.cacheFile = cacheFile;
        this.fileSystem = fileSystem;
        this.keyHasher = new FastKeyHasher<>(keySerializer);
        this.codec = new ValueCodec<>(valueSerializer);
        this.log = new EntryLog<>(cacheFile, codec);
        this.clock = new ExpiryClock(unusedEntryExpiryDays, currentEpochDay);
        this.compactor = new FileCompactor(fileSystem, cacheFile, header, index, log, clock);
    }

    private static int currentEpochDay() {
        return (int) Math.floorDiv(System.currentTimeMillis(), TimeUnit.DAYS.toMillis(1));
    }

    @Nullable
    @Override
    public V get(K key) {
        long hash = hashKey(key);
        try {
            LogHashFileSystem.Channel ch = open();
            HashIndex.Slot slot = index.find(ch, hash);
            if (!slot.isMatch() || !log.isEntryOffset(slot.entryOffset())) {
                return null;
            }
            long bucketPosition = slot.bucketPosition();
            int stamp = slot.stamp();
            V value = log.read(ch, hash, slot.entryOffset());
            if (value != null) {
                touchIfDue(ch, bucketPosition, stamp);
            }
            return value;
        } catch (Exception e) {
            log.reportDamage("could not read entry: " + e, e);
            return null;
        } finally {
            codec.releaseLargeBuffers();
        }
    }

    @Override
    public void put(K key, V value) {
        try {
            open();
            requireWritable();
            long hash = hashKey(key);
            int valueLen = codec.encode(value);
            try {
                putEncoded(hash, valueLen);
            } catch (IOException | RuntimeException e) {
                counterState = counterState.failed();
                throw e;
            }
        } catch (Exception e) {
            throw writeFailed("Could not add entry '%s' to %s.", key, e);
        } finally {
            codec.releaseLargeBuffers();
        }
    }

    @Override
    public void remove(K key) {
        try {
            LogHashFileSystem.Channel ch = open();
            long hash = hashKey(key);
            HashIndex.Slot slot = index.find(ch, hash);
            if (!slot.isMatch() || slot.entryOffset() < 0) {
                return;
            }
            long bucketPosition = slot.bucketPosition();
            int capacity = log.capacityIfValid(ch, slot.entryOffset(), hash);
            requireWritable();
            removeBucket(ch, bucketPosition, hash, capacity);
        } catch (Exception e) {
            throw writeFailed("Could not remove entry '%s' from %s.", key, e);
        }
    }

    /** {@code capacity} is -1 if the bucket points at no valid entry. */
    private void removeBucket(LogHashFileSystem.Channel ch, long bucketPosition, long hash, int capacity) throws IOException {
        try {
            markDirty(ch);
            index.writeTombstone(ch, bucketPosition, hash);
        } catch (IOException e) {
            counterState = counterState.failed();
            throw e;
        }
        index.countRemove();
        if (capacity >= 0) {
            log.addDeadEntry(capacity);
        }
    }

    @Override
    public void close() {
        if (channel == null) {
            return;
        }
        boolean sweptWithoutRewrite = expireUnusedEntriesIfDue();
        // A failed rewrite during the sweep may have closed the channel.
        LogHashFileSystem.Channel ch = channel;
        detach();
        try {
            if (ch != null && (counterState == CounterState.DIRTY || (sweptWithoutRewrite && counterState == CounterState.CLEAN))) {
                writeState(ch, false);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(String.format("Could not close %s.", this), e);
        } finally {
            if (ch != null) {
                closeQuietly(ch);
            }
            counterState = CounterState.CLEAN;
            log.releaseReadBuffer();
            codec.releaseEncoder();
        }
    }

    /** Returns true if the sweep's state still needs to be written to the header. */
    private boolean expireUnusedEntriesIfDue() {
        LogHashFileSystem.Channel ch = channel;
        if (ch == null || mode != Mode.WRITABLE || expirySuspended || counterState.unreliable || !clock.isSweepDue()) {
            return false;
        }
        try {
            int expired = removeExpiredEntries(ch);
            clock.markSwept();
            LOGGER.debug("Expired {} unused entries of {}.", expired, this);
            if (log.isCompactionDue()) {
                rewrite(ch, 0);
                return false;
            }
            return true;
        } catch (IOException | RuntimeException e) {
            LOGGER.debug("Could not expire unused entries of {}.", this, e);
            return false;
        } finally {
            codec.releaseLargeBuffers();
        }
    }

    private int removeExpiredEntries(LogHashFileSystem.Channel ch) throws IOException {
        int[] expired = {0};
        index.forEachOccupiedBucket(ch, (bucketPosition, hash, offset, stamp) -> {
            if (!log.isEntryOffset(offset) || !clock.isExpired(stamp)) {
                return;
            }
            removeBucket(ch, bucketPosition, hash, log.capacityIfValid(ch, offset, hash));
            expired[0]++;
        });
        return expired[0];
    }

    private void touchIfDue(LogHashFileSystem.Channel ch, long bucketPosition, int stamp) {
        if (mode != Mode.WRITABLE || expirySuspended || !clock.isTouchDue(stamp)) {
            return;
        }
        try {
            index.writeStamp(ch, bucketPosition, clock.stamp());
        } catch (IOException e) {
            // Without the stamp, a sweep could expire an entry that was just used.
            expirySuspended = true;
            LOGGER.debug("Could not record the use of an entry of {}. Not expiring entries until it is reopened.", this, e);
        }
    }

    boolean isCompactionDue() {
        // Only an open file has trustworthy counters; opening it here could create an empty file.
        return mode == Mode.WRITABLE && log.isCompactionDue();
    }

    @Override
    public void compact() {
        compact(false);
    }

    void compactUnconditionally() {
        compact(true);
    }

    private void compact(boolean unconditionally) {
        try {
            if (mode == Mode.CLOSED && !fileSystem.exists(cacheFile)) {
                return;
            }
            LogHashFileSystem.Channel ch = open();
            if (mode != Mode.WRITABLE || !(unconditionally || log.isCompactionDue())) {
                return;
            }
            LOGGER.debug("Compacting {}: {} dead bytes in a log of {} bytes.", this, log.deadBytes(), log.size());
            rewrite(ch, 0);
        } catch (IOException e) {
            LOGGER.debug("Could not compact {}.", this, e);
        } finally {
            codec.releaseLargeBuffers();
        }
    }

    /** For tests. */
    int retainedBufferSize() {
        return Math.max(log.readBufferSize(), Math.max(codec.entryBufferSize(), codec.decoderInputSize()));
    }

    @Override
    public String toString() {
        return describe(cacheFile);
    }

    static String describe(File cacheFile) {
        return "cache " + cacheFile.getName() + " (" + cacheFile + ")";
    }

    private void putEncoded(long hash, int valueLen) throws IOException {
        if (tryPut(hash, valueLen)) {
            return;
        }
        LOGGER.debug("{} has no free bucket for a new key. Rebuilding the index.", this);
        rewrite(requireOpen(), 1);
        if (tryPut(hash, valueLen)) {
            return;
        }
        LOGGER.warn("{} is damaged beyond repair. Starting fresh.", this);
        writeEmptyFile(requireOpen());
        if (!tryPut(hash, valueLen)) {
            throw new IllegalStateException("No free bucket in an empty index of " + this);
        }
    }

    /** Returns false if the key's chain has neither the key nor an empty bucket. */
    private boolean tryPut(long hash, int valueLen) throws IOException {
        LogHashFileSystem.Channel ch = requireOpen();
        HashIndex.Slot slot = index.find(ch, hash);
        if (slot.isEmpty() && index.isGrowthNeeded()) {
            rewrite(ch, 1);
            ch = requireOpen();
            slot = index.find(ch, hash);
        }
        if (slot.isFull()) {
            return false;
        }
        int existingCapacity = log.capacityIfValid(ch, slot.entryOffset(), hash);

        markDirty(ch);
        if (valueLen <= existingCapacity) {
            log.overwrite(ch, slot.entryOffset(), hash, existingCapacity, valueLen);
            touchIfDue(ch, slot.bucketPosition(), slot.stamp());
            return true;
        }
        int capacity = existingCapacity >= 0 ? EntryLog.capacityWithSlack(valueLen) : valueLen;
        long offset = log.append(ch, hash, capacity, valueLen);
        index.writeBucket(ch, slot.bucketPosition(), hash, offset, clock.stamp());
        if (existingCapacity >= 0) {
            log.addDeadEntry(existingCapacity);
        }
        index.countPut(slot);
        return true;
    }

    /** On failure the old file stays in place. */
    private void rewrite(LogHashFileSystem.Channel ch, int extraEntries) throws IOException {
        markDirty(ch);
        compactor.writeCopy(ch, extraEntries);
        // Close our handle first so the move also works on Windows.
        detach();
        closeQuietly(ch);
        try {
            compactor.moveCopyIntoPlace();
        } catch (IOException e) {
            reopenAfterFailedMove(e);
            throw e;
        }
        attach(fileSystem.open(cacheFile, true), Mode.WRITABLE);
        counterState = counterState.fileReplaced();
    }

    private void reopenAfterFailedMove(IOException moveFailure) {
        try {
            attach(fileSystem.open(cacheFile, true), Mode.WRITABLE);
        } catch (IOException e) {
            // The instance stays closed; the next operation opens whatever is on disk.
            moveFailure.addSuppressed(e);
        }
    }

    private void markDirty(LogHashFileSystem.Channel ch) throws IOException {
        if (!counterState.dirtyOnDisk) {
            writeState(ch, true);
            counterState = counterState.flagged();
        }
    }

    private void writeState(LogHashFileSystem.Channel ch, boolean dirty) throws IOException {
        header.writeState(ch, dirty, index.entryCount(), index.occupiedSlots(), log.deadBytes(), clock);
    }

    private LogHashFileSystem.Channel open() throws IOException {
        LogHashFileSystem.Channel ch = channel;
        if (ch != null) {
            return ch;
        }
        Mode openMode = Mode.WRITABLE;
        try {
            ch = fileSystem.open(cacheFile, true);
        } catch (IOException writeFailure) {
            ch = openReadOnly(writeFailure);
            openMode = Mode.READ_ONLY;
        }
        try {
            openMode = initialize(ch, openMode);
        } catch (IOException | RuntimeException e) {
            closeQuietly(ch);
            throw e;
        }
        attach(ch, openMode);
        return ch;
    }

    private LogHashFileSystem.Channel openReadOnly(IOException writeFailure) throws IOException {
        if (!fileSystem.exists(cacheFile)) {
            throw writeFailure;
        }
        try {
            LogHashFileSystem.Channel ch = fileSystem.open(cacheFile, false);
            LOGGER.debug("{} cannot be opened for writing, opening it read-only.", this, writeFailure);
            return ch;
        } catch (IOException readFailure) {
            writeFailure.addSuppressed(readFailure);
            throw writeFailure;
        }
    }

    private Mode initialize(LogHashFileSystem.Channel ch, Mode openMode) throws IOException {
        counterState = CounterState.CLEAN;
        expirySuspended = false;
        long size = ch.size();
        if (size == 0) {
            return startEmpty(ch, openMode);
        }
        if (!header.read(ch, size)) {
            LOGGER.warn("{} is damaged. {}", this, openMode == Mode.READ_ONLY ? "Ignoring its content." : "Starting fresh.");
            return startEmpty(ch, openMode);
        }
        int bucketCount = header.bucketCount();
        long dataStart = HashIndex.dataStartFor(bucketCount);
        boolean clockChanged = false;
        if (header.hasCleanState()) {
            index.reset(bucketCount, header.entryCount(), header.occupiedSlots());
            log.reset(dataStart, size, header.deadBytes());
            clock.restore(header.calendarDay(), header.cacheDay(), header.lastSweepDay());
        } else {
            LOGGER.debug("{} was not closed cleanly. Recounting its index.", this);
            index.reset(bucketCount, 0, 0);
            log.reset(dataStart, size, header.deadBytesAfterUncleanClose());
            int newestStamp = index.recount(ch, log);
            if (header.isClockIntact()) {
                clock.restore(header.calendarDay(), header.cacheDay(), header.lastSweepDay());
            } else {
                clockChanged = clock.recover(newestStamp);
            }
            if (openMode == Mode.WRITABLE) {
                counterState = CounterState.DIRTY;
                compactor.deleteCopy();
            }
        }
        if (openMode == Mode.WRITABLE && (clock.advance() || clockChanged)) {
            storeClock(ch);
        }
        return openMode;
    }

    /** A failure leaves the cache usable without expiry until the next open. */
    private void storeClock(LogHashFileSystem.Channel ch) {
        try {
            writeState(ch, counterState.dirtyOnDisk);
        } catch (IOException e) {
            counterState = counterState.failed();
            expirySuspended = true;
            LOGGER.debug("Could not store the expiry clock of {}. Not expiring entries until it is reopened.", this, e);
        }
    }

    private Mode startEmpty(LogHashFileSystem.Channel ch, Mode openMode) throws IOException {
        if (openMode == Mode.READ_ONLY) {
            index.reset(0, 0, 0);
            return Mode.UNUSABLE;
        }
        clock.startFresh();
        writeEmptyFile(ch);
        return openMode;
    }

    private void writeEmptyFile(LogHashFileSystem.Channel ch) throws IOException {
        ch.truncate(0);
        compactor.deleteCopy();
        byte[] content = new byte[(int) HashIndex.dataStartFor(HashIndex.MIN_BUCKET_COUNT)];
        header.fillClean(content, HashIndex.MIN_BUCKET_COUNT, 0, clock);
        ch.writeFully(ByteBuffer.wrap(content), 0);
        index.reset(HashIndex.MIN_BUCKET_COUNT, 0, 0);
        log.reset(content.length, content.length, 0);
        counterState = counterState.fileReplaced();
    }

    private void attach(LogHashFileSystem.Channel ch, Mode openMode) {
        channel = ch;
        mode = openMode;
    }

    private void detach() {
        channel = null;
        mode = Mode.CLOSED;
    }

    private LogHashFileSystem.Channel requireOpen() throws IOException {
        LogHashFileSystem.Channel ch = channel;
        if (ch == null) {
            throw new IOException(this + " was closed after a failed rewrite.");
        }
        return ch;
    }

    private void requireWritable() throws IOException {
        if (mode != Mode.WRITABLE) {
            throw new IOException(this + " is read-only.");
        }
    }

    private void closeQuietly(LogHashFileSystem.Channel ch) {
        try {
            ch.close();
        } catch (IOException e) {
            LOGGER.debug("Could not close {}.", this, e);
        }
    }

    private RuntimeException writeFailed(String message, K key, Exception failure) {
        return UncheckedException.throwAsUncheckedException(new IOException(String.format(message, key, this), failure), true);
    }

    private long hashKey(K key) {
        try {
            long hash = keyHasher.getHashCode(key);
            return hash == 0 ? 1 : hash; // 0 marks an empty bucket
        } catch (Exception e) {
            throw UncheckedException.throwAsUncheckedException(e);
        }
    }
}
