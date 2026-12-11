package com.chezley.onepiecetcg.data.remote

import com.chezley.onepiecetcg.domain.Account
import com.chezley.onepiecetcg.domain.Practice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.net.HttpURLConnection
import java.net.URL

/**
 * Sends a finished Practice round to the anonymous practice statistics (web/worker/practice.ts)
 * and returns the updated totals for its kind of hand. Ports: web/src/lib/practiceStats.ts and
 * OnePieceTCG/OnePieceTCG/Practice/PracticeStatsClient.swift.
 */
object PracticeStatsClient {
    /** Null when offline, rate limited or unavailable: the results screen then says so. */
    suspend fun send(bucket: String, kept: Boolean, total: Int): Practice.Stats? = withContext(Dispatchers.IO) {
        runCatching {
            val connection = URL(Account.API_ORIGIN + "/api/practice/result").openConnection() as HttpURLConnection
            try {
                connection.requestMethod = "POST"
                connection.connectTimeout = 15_000
                connection.readTimeout = 15_000
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.setRequestProperty("Accept", "application/json")
                val body = buildJsonObject {
                    put("bucket", bucket)
                    put("choice", if (kept) "keep" else "mulligan")
                    put("total", total)
                }
                connection.outputStream.use { it.write(body.toString().toByteArray()) }
                if (connection.responseCode !in 200..299) null
                else Practice.parseStats(connection.inputStream.use { it.reader().readText() })
            } finally {
                connection.disconnect()
            }
        }.getOrNull()
    }
}
