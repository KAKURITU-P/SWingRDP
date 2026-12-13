// SPDX-License-Identifier: Apache-2.0
package com.nextvm.core.virtualization.engine

import android.util.AtomicFile
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import org.json.JSONObject

/** The main Runtime process is the sole writer. APK and data directories never move. */
internal class GuestUpdateJournal(private val root: File) {
    data class Pending(val previous: String, val candidate: String, val previousSlot: Int, val candidateSlot: Int) {
        init {
            val instance = Regex("[A-Za-z][A-Za-z0-9_.]*_[0-9a-f-]{1,80}")
            require(instance.matches(previous) && instance.matches(candidate))
            require(previous.substringBeforeLast('_') == candidate.substringBeforeLast('_') && previous != candidate)
            require(previousSlot in 0..7 && candidateSlot in 0..7 && previousSlot != candidateSlot)
        }
    }

    private val state = File(root, "guest-versions")
    private val pending = AtomicFile(File(state, "pending.json"))

    fun pending(): Pending? {
        val record = try { JSONObject(pending.readFully().toString(Charsets.UTF_8)) }
        catch (_: java.io.FileNotFoundException) { return null }
        return Pending(record.getString("previous"), record.getString("candidate"),
            record.getInt("previousSlot"), record.getInt("candidateSlot"))
    }

    fun begin(update: Pending) {
        check(pending() == null)
        check(active(update.previous).isFile && !active(update.candidate).exists())
        check(!retired(update.previous).exists() && !retired(update.candidate).exists())
        check(state.isDirectory || state.mkdirs())
        val data = JSONObject().put("previous", update.previous).put("candidate", update.candidate)
            .put("previousSlot", update.previousSlot).put("candidateSlot", update.candidateSlot)
        val output = pending.startWrite()
        try {
            output.write(data.toString().toByteArray(Charsets.UTF_8))
            pending.finishWrite(output)
        } catch (error: Exception) {
            pending.failWrite(output)
            throw error
        }
        check(pending() == update)
        move(active(update.previous), retired(update.previous))
    }

    fun commit(update: Pending) {
        check(pending() == update)
        check(retired(update.previous).isFile && active(update.candidate).isFile)
        move(pending.baseFile, File(state, "committed/${update.candidate}.json"))
    }

    fun recover(update: Pending) {
        check(pending() == update)
        val previous = active(update.previous)
        val backup = retired(update.previous)
        check(previous.isFile != backup.isFile)
        val candidate = active(update.candidate)
        if (candidate.isFile) move(candidate, retired(update.candidate))
        if (!previous.isFile) move(backup, previous)
        pending.delete()
        check(pending() == null)
    }

    private fun active(instance: String) = File(root, "apps/$instance.json")
    private fun retired(instance: String) = File(state, "retired/$instance.json")

    private fun move(from: File, to: File) {
        check(Files.isRegularFile(from.toPath(), NOFOLLOW_LINKS))
        check(!Files.exists(to.toPath(), NOFOLLOW_LINKS))
        check(to.parentFile?.let { it.isDirectory || it.mkdirs() } == true)
        Files.move(from.toPath(), to.toPath(), ATOMIC_MOVE)
    }
}
