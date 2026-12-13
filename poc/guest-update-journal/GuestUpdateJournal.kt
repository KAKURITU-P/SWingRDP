// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.poc.guestupdate

import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardOpenOption.WRITE

/**
 * A file-level experiment for a single Runtime update coordinator.
 * Only registration files move. Each APK and its data keep their own instance paths.
 */
internal class GuestUpdateJournal(root: Path) {
    private val apps = Files.createDirectories(root.resolve("apps"))
    private val archive = Files.createDirectories(root.resolve("guest-update/archive"))
    private val receipts = Files.createDirectories(root.resolve("guest-update/committed"))
    private val staged = Files.createDirectories(root.resolve("guest-update/staged"))
    private val pending = archive.parent.resolve("pending")

    data class Update(val previous: String, val candidate: String) {
        init {
            val instance = Regex("[A-Za-z][A-Za-z0-9_.]*_[0-9a-f-]{1,80}")
            require(instance.matches(previous) && instance.matches(candidate))
            require(previous.substringBeforeLast('_') == candidate.substringBeforeLast('_') && previous != candidate)
        }
    }

    /** The staging location is deliberately outside the directory NEXTVM scans. */
    fun stagedRegistration(update: Update): Path = metadata(staged, update.candidate)

    fun begin(update: Update) {
        check(!Files.exists(pending, NOFOLLOW_LINKS))
        val previous = metadata(apps, update.previous)
        check(Files.isRegularFile(previous, NOFOLLOW_LINKS))
        check(!Files.exists(metadata(apps, update.candidate), NOFOLLOW_LINKS))
        check(!Files.exists(metadata(archive, update.previous), NOFOLLOW_LINKS))
        check(!Files.exists(metadata(archive, update.candidate), NOFOLLOW_LINKS))
        check(Files.isRegularFile(stagedRegistration(update), NOFOLLOW_LINKS))
        val stamp = Files.createTempFile(pending.parent, ".pending-", ".tmp")
        try {
            Files.writeString(stamp, update.previous + "\n" + update.candidate + "\n")
            FileChannel.open(stamp, WRITE).use { it.force(true) }
            Files.move(stamp, pending, ATOMIC_MOVE)
        } finally {
            Files.deleteIfExists(stamp)
        }
        Files.move(previous, metadata(archive, update.previous), ATOMIC_MOVE)
        Files.move(stagedRegistration(update), metadata(apps, update.candidate), ATOMIC_MOVE)
    }

    /** The caller must have verified that the exact candidate produced a frame. */
    fun commit(update: Update) {
        check(readPending() == update)
        check(Files.isRegularFile(metadata(archive, update.previous), NOFOLLOW_LINKS))
        check(Files.isRegularFile(metadata(apps, update.candidate), NOFOLLOW_LINKS))
        Files.move(pending, receipts.resolve(update.candidate), ATOMIC_MOVE)
    }

    /** Re-running recovery after an interruption is safe until the receipt is committed. */
    fun recover(): Update? {
        val update = readPending() ?: return null
        val candidate = metadata(apps, update.candidate)
        val previous = metadata(apps, update.previous)
        val backup = metadata(archive, update.previous)
        val alreadyActive = Files.isRegularFile(previous, NOFOLLOW_LINKS)
        check(alreadyActive != Files.isRegularFile(backup, NOFOLLOW_LINKS))
        if (Files.isRegularFile(candidate, NOFOLLOW_LINKS)) {
            Files.move(candidate, metadata(archive, update.candidate), ATOMIC_MOVE)
        }
        if (!alreadyActive) Files.move(backup, previous, ATOMIC_MOVE)
        Files.delete(pending)
        return update
    }

    private fun readPending(): Update? {
        if (!Files.exists(pending, NOFOLLOW_LINKS)) return null
        check(Files.isRegularFile(pending, NOFOLLOW_LINKS))
        val (previous, candidate) = Files.readAllLines(pending).also { check(it.size == 2) }
        return Update(previous, candidate)
    }

    private fun metadata(directory: Path, instance: String): Path = directory.resolve("$instance.json")
}
