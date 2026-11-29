package it.tratto.notes.core.sync

import android.util.Log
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
            step(ProbeStep.Step.WRITE_SMALL) { readUntil(transport, "$DIR/hello.bin", small) } &&
            step(ProbeStep.Step.LIST) {
                val names = transport.list(DIR).map { it.name }
                check("hello.bin" in names) { "listed: $names" }
                names.joinToString()
            } &&
            step(ProbeStep.Step.READ_BACK) { "${transport.read("$DIR/hello.bin")?.size} bytes" } &&
            step(ProbeStep.Step.OVERWRITE) {
                val shorter = "x".toByteArray()
                transport.write("$DIR/hello.bin", shorter)
                val settled = readUntil(transport, "$DIR/hello.bin", shorter)
                // Some providers list a replaced file again only after a moment.
                val start = System.currentTimeMillis()
                var copies = 0
                while (System.currentTimeMillis() - start < SETTLE_MILLIS) {
                    copies = transport.list(DIR).count { it.name.startsWith("hello") }
                    if (copies == 1) break
                    Thread.sleep(RETRY_MILLIS)
                }
                check(copies == 1) { "$copies copies of the file after ${SETTLE_MILLIS / 1000} s" }
                "$settled, listed after ${System.currentTimeMillis() - start} ms"
            }
        if (ok) {
            val large = Random.nextBytes(LARGE_BYTES)
            if (step(ProbeStep.Step.WRITE_LARGE) { transport.write("$DIR/large.bin", large); "${LARGE_BYTES / 1024 / 1024} MB" }) {
                step(ProbeStep.Step.READ_LARGE) { readUntil(transport, "$DIR/large.bin", large) }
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

    /**
     * Reads [path] until it holds [expected]: some providers upload in the background and serve the old content
     * for a while. Reports how long it took, or what was read instead.
     */
    private fun readUntil(transport: SyncTransport, path: String, expected: ByteArray): String {
        val start = System.currentTimeMillis()
        var last: ByteArray? = null
        while (System.currentTimeMillis() - start < SETTLE_MILLIS) {
            last = transport.read(path)
            if (last?.contentEquals(expected) == true) return "after ${System.currentTimeMillis() - start} ms"
            Thread.sleep(RETRY_MILLIS)
        }
        error("read ${last?.size ?: "nothing"} bytes instead of ${expected.size}, for ${SETTLE_MILLIS / 1000} s")
    }

    private const val SETTLE_MILLIS = 10_000L
    private const val RETRY_MILLIS = 500L

}
