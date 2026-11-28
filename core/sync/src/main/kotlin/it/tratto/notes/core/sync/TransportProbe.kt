package it.tratto.notes.core.sync

import android.util.Log
import java.security.MessageDigest
import kotlin.random.Random

/** One check of the provider trial: what was tried, whether it worked, how long it took, and what happened. */
data class ProbeStep(val step: Step, val ok: Boolean, val millis: Long, val detail: String = "") {
    enum class Step { CREATE_FOLDER, WRITE_SMALL, LIST, READ_BACK, OVERWRITE, WRITE_LARGE, READ_LARGE, MANY_FILES, CLEAN_UP }
}

/**
 * The provider trial of phase 6 (docs/SYNC.md, "spike"): runs in a scratch folder what sync will need from a
 * transport (folders, small and large files, overwriting, listing, many small log files, deleting) and reports
 * each step. Leaves nothing behind when it can.
 */
object TransportProbe {
    private const val DIR = "Tratto-probe"
    private const val LARGE_BYTES = 5 * 1024 * 1024
    private const val MANY = 20
    private const val TAG = "TrattoSync"

    fun run(transport: SyncTransport): List<ProbeStep> {
        val steps = mutableListOf<ProbeStep>()
        fun step(step: ProbeStep.Step, block: () -> String): Boolean {
            val start = System.nanoTime()
            val result = runCatching(block)
            val millis = (System.nanoTime() - start) / 1_000_000
            val probe = ProbeStep(step, result.isSuccess, millis, result.getOrElse { it.message.orEmpty() })
            Log.i(TAG, "probe $probe")
            steps += probe
            return result.isSuccess
        }
        val small = "Tratto ${System.currentTimeMillis()}".toByteArray()
        val ok = step(ProbeStep.Step.CREATE_FOLDER) { transport.write("$DIR/hello.bin", small); "" } &&
            step(ProbeStep.Step.WRITE_SMALL) { check(transport.read("$DIR/hello.bin")?.contentEquals(small) == true) { "content differs" }; "" } &&
            step(ProbeStep.Step.LIST) {
                val names = transport.list(DIR).map { it.name }
                check("hello.bin" in names) { "listed: $names" }
                names.joinToString()
            } &&
            step(ProbeStep.Step.READ_BACK) { "${transport.read("$DIR/hello.bin")?.size} bytes" } &&
            step(ProbeStep.Step.OVERWRITE) {
                val shorter = "x".toByteArray()
                transport.write("$DIR/hello.bin", shorter)
                val back = transport.read("$DIR/hello.bin")
                check(back?.contentEquals(shorter) == true) { "after overwrite: ${back?.size} bytes (old content kept?)" }
                val copies = transport.list(DIR).count { it.name.startsWith("hello") }
                check(copies == 1) { "$copies copies of the file" }
                ""
            }
        if (ok) {
            val large = Random.nextBytes(LARGE_BYTES)
            if (step(ProbeStep.Step.WRITE_LARGE) { transport.write("$DIR/large.bin", large); "${LARGE_BYTES / 1024 / 1024} MB" }) {
                step(ProbeStep.Step.READ_LARGE) {
                    check(sha(transport.read("$DIR/large.bin") ?: ByteArray(0)) == sha(large)) { "content differs" }
                    ""
                }
            }
            step(ProbeStep.Step.MANY_FILES) {
                repeat(MANY) { transport.write("$DIR/log/$it.trlog", Random.nextBytes(2048)) }
                val listed = transport.list("$DIR/log").size
                check(listed == MANY) { "$listed of $MANY listed" }
                "$MANY files"
            }
        }
        step(ProbeStep.Step.CLEAN_UP) {
            transport.delete(DIR)
            check(transport.list("").none { it.name == DIR }) { "folder still there" }
            ""
        }
        return steps
    }

    private fun sha(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).contentHashCode()
}
