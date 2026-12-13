// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.poc.guestupdate

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE

private val update = GuestUpdateJournal.Update("dev.swingrdp.fixture_100", "dev.swingrdp.fixture_101")
private val unrelated = "dev.swingrdp.other_250"
private val original = byteArrayOf(10, 45, 20, 26, -12)
private val changed = byteArrayOf(56, -14, 31)

fun main(args: Array<String>) {
    val base = Files.createTempDirectory(Path.of(args.single()), "guest-journal-")
    listOf("before-retire", "after-retire", "after-activate", "during-rollback").forEach { interruption ->
        val root = base.resolve(interruption)
        val updates = prepare(root)
        when (interruption) {
            "before-retire" -> simulateWrittenJournal(root)
            "after-retire" -> {
                simulateWrittenJournal(root)
                Files.move(active(root, update.previous), archived(root, update.previous), ATOMIC_MOVE)
            }
            else -> {
                updates.begin(update)
                check(!Files.exists(active(root, update.previous)))
                check(Files.isRegularFile(active(root, update.candidate)))
                if (interruption == "during-rollback")
                    Files.move(active(root, update.candidate), archived(root, update.candidate), ATOMIC_MOVE)
            }
        }
        val restarted = GuestUpdateJournal(root)
        check(restarted.recover() == update)
        check(restarted.recover() == null)
        check(Files.readString(active(root, update.previous)) == "old registration")
        check(!Files.exists(active(root, update.candidate)))
        assertOriginalFiles(root)
        println("PASS: rollback at $interruption restored the previous registration and preserved APK/data")
    }
    val root = base.resolve("commit")
    val updates = prepare(root)
    check(runCatching { updates.commit(update) }.isFailure)
    updates.begin(update)
    check(runCatching { updates.begin(update) }.isFailure)
    check(runCatching { updates.commit(update.copy(candidate = "dev.swingrdp.fixture_102")) }.isFailure)
    updates.commit(update)
    check(GuestUpdateJournal(root).recover() == null)
    check(!Files.exists(active(root, update.previous)))
    check(Files.readString(archived(root, update.previous)) == "old registration")
    check(Files.readString(active(root, update.candidate)) == "new registration")
    assertOriginalFiles(root)
    println("PASS: exact candidate commit retained the old registration, APK and data")
    check(runCatching { GuestUpdateJournal.Update("../fixture_100", update.candidate) }.isFailure)
    check(runCatching { update.copy(candidate = "dev.swingrdp.other_251") }.isFailure)
    println("PASS: mismatched package and path traversal rejected")
}

private fun prepare(root: Path): GuestUpdateJournal {
    val updates = GuestUpdateJournal(root)
    Files.writeString(active(root, update.previous), "old registration")
    Files.writeString(active(root, unrelated), "unrelated registration")
    Files.writeString(updates.stagedRegistration(update), "new registration")
    Files.createDirectories(root.resolve("apks"))
    Files.write(root.resolve("apks/${update.previous}.apk"), original)
    Files.write(root.resolve("apks/${update.candidate}.apk"), changed)
    for ((instance, payload) in listOf(update.previous to original, update.candidate to changed)) {
        val data = Files.createDirectories(root.resolve("data/$instance"))
        Files.write(data.resolve("preset"), payload)
    }
    return updates
}

private fun assertOriginalFiles(root: Path) {
    check(Files.readString(active(root, unrelated)) == "unrelated registration")
    check(Files.readAllBytes(root.resolve("apks/${update.previous}.apk")).contentEquals(original))
    check(Files.readAllBytes(root.resolve("data/${update.previous}/preset")).contentEquals(original))
    check(Files.readAllBytes(root.resolve("data/${update.candidate}/preset")).contentEquals(changed))
}

private fun simulateWrittenJournal(root: Path) {
    Files.writeString(root.resolve("guest-update/pending"), "${update.previous}\n${update.candidate}\n")
}

private fun active(root: Path, instance: String) = root.resolve("apps/$instance.json")
private fun archived(root: Path, instance: String) = root.resolve("guest-update/archive/$instance.json")
