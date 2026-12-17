
package com.starpos.enterprise;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * STAR POS Enterprise
 *
 * Central database operation coordinator.
 *
 * SHARED LOCK:
 * Normal database write operations.
 *
 * EXCLUSIVE LOCK:
 * Backup snapshots, database restoration,
 * and maintenance operations.
 *
 * IMPORTANT:
 * This lock coordinates threads inside this
 * Android application process only.
 */
public final class DatabaseOperationLock {

    private static final String TAG =
            "STAR_POS_DATABASE_LOCK";

    private static final long DEFAULT_TIMEOUT =
            30;

    private static final TimeUnit DEFAULT_TIME_UNIT =
            TimeUnit.SECONDS;

    /**
     * Fair lock prevents indefinite preference
     * for newly arriving threads over queued threads.
     */
    private static final ReentrantReadWriteLock LOCK =
            new ReentrantReadWriteLock(true);

    private DatabaseOperationLock() {
        throw new AssertionError(
                "DatabaseOperationLock cannot be instantiated"
        );
    }

    // =====================================================
    // OPERATION TYPES
    // =====================================================

    public enum Operation {

        DATABASE_WRITE,

        BACKUP_SNAPSHOT,

        RESTORE,

        MAINTENANCE

    }

    // =====================================================
    // LOCK GUARD
    // =====================================================

    /**
     * Represents an acquired lock.
     *
     * Always use try-with-resources.
     *
     * Example:
     *
     * try (Guard guard = acquireDatabaseWrite()) {
     *     // Database operation
     * }
     */
    public static final class Guard
            implements AutoCloseable {

        private final Lock heldLock;

        private final Operation operation;

        private final Thread ownerThread;

        private final AtomicBoolean closed =
                new AtomicBoolean(false);

        private Guard(
                Lock heldLock,
                Operation operation
        ) {

            this.heldLock = heldLock;

            this.operation = operation;

            this.ownerThread =
                    Thread.currentThread();
        }

        /**
         * Returns operation type.
         */
        public Operation getOperation() {

            return operation;
        }

        /**
         * Returns true if guard is released.
         */
        public boolean isClosed() {

            return closed.get();
        }

        /**
         * Returns true if current thread
         * owns this guard.
         */
        public boolean isOwnedByCurrentThread() {

            return Thread.currentThread() ==
                    ownerThread;
        }

        /**
         * Release acquired lock.
         */
        @Override
        public void close() {

            if (!isOwnedByCurrentThread()) {

                throw new IllegalStateException(
                        "Lock must be released by " +
                        "the thread that acquired it."
                );
            }

            if (closed.get()) {
                return;
            }

            heldLock.unlock();

            closed.set(true);
        }
    }

    // =====================================================
    // DATABASE WRITE LOCK
    // =====================================================

    /**
     * Acquires shared lock for normal
     * database write operations.
     *
     * Multiple database operations can
     * hold shared locks simultaneously.
     */
    public static Guard acquireDatabaseWrite()
            throws InterruptedException {

        return acquireDatabaseWrite(
                DEFAULT_TIMEOUT,
                DEFAULT_TIME_UNIT
        );
    }

    /**
     * Acquires shared database write lock
     * with custom timeout.
     */
    public static Guard acquireDatabaseWrite(
            long timeout,
            TimeUnit unit
    ) throws InterruptedException {

        return acquireInternal(
                LOCK.readLock(),
                Operation.DATABASE_WRITE,
                timeout,
                unit,
                false
        );
    }

    // =====================================================
    // BACKUP LOCK
    // =====================================================

    /**
     * Acquires exclusive lock for backup.
     *
     * Waits for all active database writers
     * to release their shared locks.
     *
     * Prevents new writers until backup
     * snapshot operation completes.
     */
    public static Guard acquireBackupSnapshot()
            throws InterruptedException,
            TimeoutException {

        return acquireBackupSnapshot(
                DEFAULT_TIMEOUT,
                DEFAULT_TIME_UNIT
        );
    }

    /**
     * Backup lock with custom timeout.
     */
    public static Guard acquireBackupSnapshot(
            long timeout,
            TimeUnit unit
    ) throws InterruptedException,
            TimeoutException {

        return acquireExclusive(
                Operation.BACKUP_SNAPSHOT,
                timeout,
                unit
        );
    }

    // =====================================================
    // RESTORE LOCK
    // =====================================================

    /**
     * Acquires exclusive lock for restore.
     *
     * No normal database writer or backup
     * snapshot can run while this is held.
     */
    public static Guard acquireRestore()
            throws InterruptedException,
            TimeoutException {

        return acquireRestore(
                DEFAULT_TIMEOUT,
                DEFAULT_TIME_UNIT
        );
    }

    /**
     * Restore lock with custom timeout.
     */
    public static Guard acquireRestore(
            long timeout,
            TimeUnit unit
    ) throws InterruptedException,
            TimeoutException {

        return acquireExclusive(
                Operation.RESTORE,
                timeout,
                unit
        );
    }

    // =====================================================
    // MAINTENANCE LOCK
    // =====================================================

    /**
     * Exclusive lock for maintenance operations.
     */
    public static Guard acquireMaintenance()
            throws InterruptedException,
            TimeoutException {

        return acquireMaintenance(
                DEFAULT_TIMEOUT,
                DEFAULT_TIME_UNIT
        );
    }

    /**
     * Maintenance lock with custom timeout.
     */
    public static Guard acquireMaintenance(
            long timeout,
            TimeUnit unit
    ) throws InterruptedException,
            TimeoutException {

        return acquireExclusive(
                Operation.MAINTENANCE,
                timeout,
                unit
        );
    }

    // =====================================================
    // EXCLUSIVE LOCK HANDLER
    // =====================================================

    private static Guard acquireExclusive(
            Operation operation,
            long timeout,
            TimeUnit unit
    ) throws InterruptedException,
            TimeoutException {

        return acquireInternal(
                LOCK.writeLock(),
                operation,
                timeout,
                unit,
                true
        );
    }

    // =====================================================
    // INTERNAL ACQUISITION
    // =====================================================

    private static Guard acquireInternal(
            Lock requestedLock,
            Operation operation,
            long timeout,
            TimeUnit unit,
            boolean exclusive
    ) throws InterruptedException,
            TimeoutException {

        validateArguments(
                timeout,
                unit,
                operation
        );

        /*
         * Prevent shared-to-exclusive upgrade.
         *
         * A thread holding read lock and waiting
         * for write lock can deadlock.
         */
        if (exclusive &&
                LOCK.getReadHoldCount() > 0 &&
                !LOCK.isWriteLockedByCurrentThread()) {

            throw new IllegalStateException(
                    "Cannot acquire exclusive lock " +
                    "while holding shared database lock. " +
                    "Release the shared lock first."
            );
        }

        /*
         * Reentrant exclusive acquisition is allowed
         * when current thread already owns write lock.
         *
         * The lock implementation manages hold count.
         */
        boolean acquired = requestedLock.tryLock(
                timeout,
                unit
        );

        if (!acquired) {

            throw new TimeoutException(
                    "Could not acquire " +
                    operation.name() +
                    " lock within " +
                    timeout + " " +
                    unit.name()
            );
        }

        return new Guard(
                requestedLock,
                operation
        );
    }

    // =====================================================
    // ARGUMENT VALIDATION
    // =====================================================

    private static void validateArguments(
            long timeout,
            TimeUnit unit,
            Operation operation
    ) {

        if (timeout < 0) {

            throw new IllegalArgumentException(
                    "Timeout cannot be negative."
            );
        }

        if (unit == null) {

            throw new IllegalArgumentException(
                    "TimeUnit cannot be null."
            );
        }

        if (operation == null) {

            throw new IllegalArgumentException(
                    "Operation cannot be null."
            );
        }
    }

    // =====================================================
    // OWNERSHIP INFORMATION
    // =====================================================

    /**
     * Is current thread holding exclusive lock?
     */
    public static boolean
    isExclusiveLockHeldByCurrentThread() {

        return LOCK.isWriteLockedByCurrentThread();
    }

    /**
     * Is current thread holding shared database lock?
     */
    public static boolean
    isDatabaseWriteLockHeldByCurrentThread() {

        return LOCK.getReadHoldCount() > 0;
    }

    /**
     * Is current thread holding any database lock?
     */
    public static boolean
    isAnyLockHeldByCurrentThread() {

        return LOCK.isWriteLockedByCurrentThread()
                || LOCK.getReadHoldCount() > 0;
    }

    // =====================================================
    // GLOBAL LOCK INFORMATION
    // =====================================================

    /**
     * Number of active shared lock holders.
     */
    public static int getActiveDatabaseWriteCount() {

        return LOCK.getReadLockCount();
    }

    /**
     * Is an exclusive operation running?
     */
    public static boolean
    isAnyExclusiveOperationRunning() {

        return LOCK.isWriteLocked();
    }

    /**
     * Number of threads waiting for this lock.
     *
     * Approximate diagnostic value only.
     */
    public static int getWaitingThreadCount() {

        return LOCK.getQueueLength();
    }

    /**
     * Is any thread currently holding
     * or waiting for the lock?
     */
    public static boolean isLockBusy() {

        return LOCK.isWriteLocked()
                || LOCK.getReadLockCount() > 0
                || LOCK.hasQueuedThreads();
    }

    /**
     * Is current thread queued for this lock?
     */
    public static boolean
    isCurrentThreadQueued() {

        return LOCK.hasQueuedThread(
                Thread.currentThread()
        );
    }

    // =====================================================
    // DIAGNOSTIC SUMMARY
    // =====================================================

    /**
     * Returns a diagnostic string.
     *
     * Does not expose sensitive data.
     */
    public static String getLockStatus() {

        return TAG +
                "\nFair: " + LOCK.isFair() +
                "\nWrite locked: " + LOCK.isWriteLocked() +
                "\nActive shared holders: " +
                LOCK.getReadLockCount() +
                "\nWaiting threads: " +
                LOCK.getQueueLength() +
                "\nCurrent thread shared holds: " +
                LOCK.getReadHoldCount() +
                "\nCurrent thread exclusive owner: " +
                LOCK.isWriteLockedByCurrentThread();
    }

}
