package com.chezley.onepiecetcg.data.db

import android.database.sqlite.SQLiteDatabase
import java.io.File
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * What happened when the saved database couldn't be opened at launch: its files
 * were moved aside (renamed, never deleted) and the app started on a fresh one.
 * Mirrors iOS `StoreRecovery` (OnePieceTCG/Persistence/Migration.swift) and the
 * website's `RecoveryNotice` (web/src/App.tsx), with the same wording.
 */
data class StoreRecovery(
    /** The database's files, moved aside so the data can still be recovered. */
    val movedFiles: List<File>,
    /** True when even a fresh database couldn't be created, so this session's changes aren't saved. */
    val isTemporary: Boolean,
    /** The error the database failed to open with, for support. */
    val reason: String,
) {
    val message: String
        get() = buildString {
            append("We couldn't read your saved collection and decks, so the app started empty. ")
            append(
                if (movedFiles.isEmpty()) "Nothing was deleted: your saved data was left where it was."
                else "Nothing was deleted: the original is kept on this device. Share it and keep it safe, or send it to us so we can help restore it."
            )
            if (isTemporary) append(" Changes won't be saved until the app is restarted.")
        }

    companion object {
        /** The database's companion files, moved together with it. */
        val SUFFIXES = listOf("", "-wal", "-shm", "-journal")

        /** ISO 8601 UTC with `:` and `.` replaced by `-` (`2026-12-03T13-45-00-000Z`), as on web and iOS. */
        fun stamp(now: Instant): String =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC).format(now)
                .replace(':', '-').replace('.', '-')

        /** `one_piece_tcg.db-wal` → `one_piece_tcg.corrupt-<stamp>.db-wal`, so the files keep matching names. */
        fun recoveryFile(database: File, suffix: String, stamp: String): File {
            val name = database.name
            val dot = name.lastIndexOf('.')
            val base = if (dot > 0) name.substring(0, dot) else name
            val ext = if (dot > 0) name.substring(dot) else ""
            return File(database.parentFile, "$base.corrupt-$stamp$ext$suffix")
        }

        /**
         * Why the database file at [database] can't be read, or null when it is fine
         * (or doesn't exist yet). Opened with an error handler that does nothing, because
         * Android's default one deletes a database it thinks is corrupt.
         */
        fun problem(database: File): String? {
            if (!database.exists() || database.length() == 0L) return null
            return try {
                SQLiteDatabase.openDatabase(database.path, null, SQLiteDatabase.OPEN_READONLY) { }.use { db ->
                    db.rawQuery("PRAGMA quick_check", null).use { c ->
                        val result = if (c.moveToFirst()) c.getString(0) else null
                        if (result.equals("ok", ignoreCase = true)) null else "quick_check: $result"
                    }
                }
            } catch (e: Exception) {
                e.toString()
            }
        }

        /** Renames the database and its companion files aside; returns the moved files, database first. */
        fun moveAside(database: File, now: Instant): List<File> {
            val stamp = stamp(now)
            return SUFFIXES.mapNotNull { suffix ->
                val from = File(database.path + suffix)
                if (!from.exists()) return@mapNotNull null
                val to = recoveryFile(database, suffix, stamp)
                if (from.renameTo(to)) to else null
            }
        }
    }
}
