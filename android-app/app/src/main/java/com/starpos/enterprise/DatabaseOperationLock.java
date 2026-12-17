
package com.starpos.enterprise;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantReadWriteLock;

public final class DatabaseOperationLock {

    private static final String TAG = "STAR_POS_DB_LOCK";

    private static final long DEFAULT_TIMEOUT_SECONDS = 30;

    /*
     * Shared lock:
     * Used by normal database operations.
     *
     * Exclusive lock:
     * Used by backup, restore and maintenance.
     *
     * Fair mode helps prevent indefinite starvation.
     */

    private static final ReentrantReadWriteLock LOCK =
            new ReentrantReadWriteLock(true);

    private DatabaseOperationLock() {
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

    public static final class Guard implements AutoCloseable {

        private final Lock heldLock;
        private final Thread ownerThread;
        private final Operation operation;

        private volatile boolean closed = false;

        private Guard(
                Lock heldLock,
                Operation operation
        ) {

            this.heldLock = heldLock;
            this.operation = operation;
            this.ownerThread = Thread.currentThread();
        }

        public Operation getOperation() {
            return operation;
        }

        public boolean isClosed() {
            return closed;
        }

        public boolean isOwnedByCurrentThread() {
            return ownerThread == Thread.currentThread();
        }

        @Override
        public synchronized void close() {

            if (ownerThread != Thread.currentThread()) {

                throw new IllegalStateException(
                    "Database lock must be released by its owner thread"
                );
            }

            if (closed) {
                return;
            }

            heldLock.unlock();

            closed = true;
        }
    }

    // =====================================================
    // NORMAL DATABASE WRITE LOCK
    // =====================================================

    public static Guard acquireDatabaseWrite()
            throws InterruptedException, TimeoutException {

        return acquireDatabaseWrite(
            DEFAULT_TIMEOUT_SECONDS,
            TimeUnit.SECONDS
        );
    }

    public static Guard acquireDatabaseWrite(
            long timeout,
            TimeUnit unit
    ) throws InterruptedException, TimeoutException {

        return acquireInternal(
            LOCK.readLock(),
            Operation.DATABASE_WRITE,
            timeout,
            unit,
            false
        );
    }

    // =====================================================
    // BACKUP SNAPSHOT LOCK
    // =====================================================

    public static Guard acquireBackupSnapshot()
            throws InterruptedException, TimeoutException {

        return acquireBackupSnapshot(
            DEFAULT_TIMEOUT_SECONDS,
            TimeUnit.SECONDS
        );
    }

    public static Guard acquireBackupSnapshot(
            long timeout,
            TimeUnit unit
    ) throws InterruptedException, TimeoutException {

        return acquireInternal(
            LOCK.writeLock(),
            Operation.BACKUP_SNAPSHOT,
            timeout,
            unit,
            true
        );
    }

    // =====================================================
    // RESTORE LOCK
    // =====================================================

    public static Guard acquireRestore()
            throws InterruptedException, TimeoutException {

        return acquireRestore(
            DEFAULT_TIMEOUT_SECONDS,
            TimeUnit.SECONDS
        );
    }

    public static Guard acquireRestore(
            long timeout,
            TimeUnit unit
    ) throws InterruptedException, TimeoutException {

        return acquireInternal(
            LOCK.writeLock(),
            Operation.RESTORE,
            timeout,
            unit,
            true
        );
    }

    // =====================================================
    // MAINTENANCE LOCK
    // =====================================================

    public static Guard acquireMaintenance()
            throws InterruptedException, TimeoutException {

        return acquireMaintenance(
            DEFAULT_TIMEOUT_SECONDS,
            TimeUnit.SECONDS
        );
    }

    public static Guard acquireMaintenance(
            long timeout,
            TimeUnit unit
    ) throws InterruptedException, TimeoutException {

        return acquireInternal(
            LOCK.writeLock(),
            Operation.MAINTENANCE,
            timeout,
            unit,
            true
        );
    }

    // =====================================================
    // INTERNAL LOCK ACQUISITION
    // =====================================================

    private static Guard acquireInternal(
            Lock requestedLock,
            Operation operation,
            long timeout,
            TimeUnit unit,
            boolean exclusive
    ) throws InterruptedException, TimeoutException {

        if (requestedLock == null) {
            throw new IllegalArgumentException(
                "Requested lock cannot be null"
            );
        }

        if (operation == null) {
            throw new IllegalArgumentException(
                "Operation cannot be null"
            );
        }

        if (unit == null) {
            throw new IllegalArgumentException(
                "TimeUnit cannot be null"
            );
        }

        if (timeout < 0) {
            throw new IllegalArgumentException(
                "Timeout cannot be negative"
            );
        }

        /*
         * ReentrantReadWriteLock does not safely support
         * upgrading a shared read lock to exclusive write lock.
         *
         * Detect this before waiting to prevent self-deadlock.
         */

        if (exclusive &&
                LOCK.getReadHoldCount() > 0 &&
                !LOCK.isWriteLockedByCurrentThread()) {

            throw new IllegalStateException(
                "Cannot upgrade database shared lock to exclusive lock. " +
                "Release the database lock before requesting backup or restore."
            );
        }

        boolean acquired = requestedLock.tryLock(
            timeout,
            unit
        );

        if (!acquired) {

            throw new TimeoutException(
                "Timed out waiting for database operation lock: " +
                operation.name()
            );
        }

        return new Guard(
            requestedLock,
            operation
        );
    }

    // =====================================================
    // STATUS INFORMATION
    // =====================================================

    public static boolean isExclusiveLockHeld() {
        return LOCK.isWriteLocked();
    }

    public static boolean isExclusiveLockHeldByCurrentThread() {
        return LOCK.isWriteLockedByCurrentThread();
    }

    public static int getActiveDatabaseWriteCount() {
        return LOCK.getReadLockCount();
    }

    public static boolean hasQueuedThreads() {
        return LOCK.hasQueuedThreads();
    }

    public static int getQueuedThreadCount() {
        return LOCK.getQueueLength();
    }

    public static String getLockStatus() {

        return
            "STAR POS DATABASE LOCK\n" +
            "Exclusive lock held: " +
            LOCK.isWriteLocked() + "\n" +

            "Exclusive lock by current thread: " +
            LOCK.isWriteLockedByCurrentThread() + "\n" +

            "Active shared lock count: " +
            LOCK.getReadLockCount() + "\n" +

            "Queued threads: " +
            LOCK.getQueueLength() + "\n" +

            "Queued threads present: " +
            LOCK.hasQueuedThreads();
    }
}
