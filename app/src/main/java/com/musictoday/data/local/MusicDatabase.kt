package com.musictoday.data.local

import android.content.Context
import android.database.sqlite.SQLiteDatabaseCorruptException
import android.database.sqlite.SQLiteException
import android.util.Log
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

/**
 * Database Room aplikasi. Nama database "music_today_database" mengikuti
 * APK asli (ANALYSIS.md §3.1); skema tidak di-export (exportSchema=false).
 *
 * A4 (2026-12-22) — gagal buka DB tidak boleh crash aplikasi:
 * - [getInstance] kini membuka paksa (verify-open) file DB sekali saat
 *   instance dibangun: `openHelper.writableDatabase` menjalankan migrasi
 *   + validasi Room. Sebelumnya `Room.databaseBuilder().build()` bersifat
 *   lazy — file baru dibuka di query pertama, jadi DB korup baru meledak
 *   di [LibraryViewModel.refresh] (memang ditangkap jadi state Error +
 *   tombol "Coba lagi", tapi retry gagal selamanya: library mati permanen
 *   sampai data aplikasi dihapus).
 * - Bila open TERBUKTI korup ([isCorruption]): file dihapus
 *   ([Context.deleteDatabase], ikut -wal/-shm/-journal) lalu DB dibangun
 *   ulang dari nol — sekali saja. Data library lokal (favorit/riwayat/
 *   playlist/unduhan) hilang, tapi aplikasi tetap jalan; kejadian dicatat
 *   Log.e. File HANYA dihapus bila korup terbukti — bukan untuk kegagalan
 *   lain (disk penuh, I/O, izin).
 * - Bila open gagal bukan karena korup, atau rebuild gagal: fallback ke
 *   database in-memory sesi ini (file pengguna tetap utuh, proses berikut
 *   mencoba file lagi). Hanya bila SQLite sendiri rusak (in-memory pun
 *   gagal) exception dibiarkan naik — tidak ada lagi fallback yang mungkin.
 * - Korupsi yang muncul di TENGAH sesi (setelah open sukses) tidak
 *   ditangkap di sini — ia tetap jadi state Error ramah di
 *   LibraryViewModel (bukan crash); restart aplikasi memulihkannya lewat
 *   verify-open di atas.
 *
 * Trade-off: verify-open memindahkan satu kali buka file ke thread
 * pemanggil [getInstance] — di NavGraph itu main thread saat pengguna
 * membuka tab Library (BUKAN cold start: start destination Beranda tidak
 * menyentuh Room; DB library kecil, open = baca header + cek versi).
 */
@Database(
    entities = [
        SongEntity::class,
        FavoriteEntity::class,
        HistoryEntity::class,
        PlaylistEntity::class,
        PlaylistSongEntity::class,
        QueueEntity::class,
        DownloadEntity::class,
    ],
    // v2 (putaran revisi 2, M14): kolom streamUrl/streamUrlExpiry dihapus
    // dari SongEntity. Belum ada rilis ke pengguna, jadi migrasi destruktif
    // di getInstance() cukup — tidak ada DB produksi yang perlu diselamatkan.
    version = 2,
    exportSchema = false,
)
abstract class MusicDatabase : RoomDatabase() {
    abstract fun songDao(): SongDao
    abstract fun favoriteDao(): FavoriteDao
    abstract fun historyDao(): HistoryDao
    abstract fun playlistDao(): PlaylistDao
    abstract fun playlistSongDao(): PlaylistSongDao
    abstract fun queueDao(): QueueDao
    abstract fun downloadDao(): DownloadDao

    companion object {
        const val DATABASE_NAME = "music_today_database"

        private const val TAG = "MusicDatabase"

        @Volatile
        private var INSTANCE: MusicDatabase? = null

        /**
         * Instance tunggal (dipakai NavGraph rute Library/LocalPlaylist dan
         * [com.musictoday.MusicTodayApp.workManagerConfiguration]).
         *
         * Tidak pernah mengembalikan DB yang belum terbukti bisa dibuka:
         * instance dibangun + verify-open dulu (lihat header file). Untuk
         * kegagalan buka apa pun, kembalikan DB hasil rebuild (bila korup)
         * atau in-memory (bila bukan korup / rebuild gagal) — bukan crash.
         */
        fun getInstance(context: Context): MusicDatabase {
            INSTANCE?.let { return it }
            return synchronized(this) {
                INSTANCE ?: buildVerified(context.applicationContext).also { INSTANCE = it }
            }
        }

        /** Bangun instance file-DB. Belum dibuka — Room bersifat lazy. */
        private fun newFileInstance(context: Context): MusicDatabase =
            Room.databaseBuilder(
                context,
                MusicDatabase::class.java,
                DATABASE_NAME,
            ).fallbackToDestructiveMigration().build()

        /** Bangun + buka paksa; bila open gagal, tutup instance lalu lempar. */
        private fun buildAndVerify(context: Context): MusicDatabase {
            val db = newFileInstance(context)
            try {
                verifyOpen(db)
            } catch (e: Throwable) {
                runCatching { db.close() }
                throw e
            }
            return db
        }

        /**
         * Buka paksa DB: `openHelper.writableDatabase` membuka file,
         * menjalankan migrasi, dan validasi Room (identity hash). Untuk DB
         * sehat yang sudah versi 2 ini hanya baca header + cek versi.
         * Tidak perlu menutup hasil buka — helper dipakai ulang Room.
         */
        private fun verifyOpen(db: MusicDatabase) {
            db.openHelper.writableDatabase
        }

        /**
         * Bangun instance yang terbukti bisa dibuka:
         * 1. file apa adanya; 2. bila TERBUKTI korup, hapus file + bangun
         * ulang dari nol; 3. bila bukan korup / rebuild gagal, in-memory.
         */
        private fun buildVerified(context: Context): MusicDatabase {
            try {
                return buildAndVerify(context)
            } catch (e: Throwable) {
                if (!isCorruption(e)) {
                    // Bukan korup (mis. disk penuh / I/O / izin): file
                    // pengguna JANGAN dihapus — pakai in-memory sesi ini.
                    Log.e(
                        TAG,
                        "Gagal membuka database ($DATABASE_NAME) — bukan korup, " +
                            "pakai database in-memory sesi ini (data library tidak " +
                            "tersimpan antar proses)",
                        e,
                    )
                    return newInMemoryInstance(context)
                }
                Log.e(
                    TAG,
                    "Database korup ($DATABASE_NAME) — hapus file dan bangun ulang " +
                        "dari nol (favorit/riwayat/playlist/unduhan lokal hilang)",
                    e,
                )
            }
            // Percobaan 2: hapus file korup (+ -wal/-shm/-journal) lalu bangun ulang.
            if (!context.deleteDatabase(DATABASE_NAME)) {
                Log.w(
                    TAG,
                    "deleteDatabase($DATABASE_NAME) mengembalikan false — " +
                        "file mungkin sudah hilang, tetap coba bangun ulang",
                )
            }
            return try {
                buildAndVerify(context)
            } catch (e: Throwable) {
                Log.e(
                    TAG,
                    "Rebuild database gagal — pakai database in-memory sesi ini",
                    e,
                )
                newInMemoryInstance(context)
            }
        }

        /**
         * Fallback terakhir: database in-memory sesi ini — library tetap
         * berfungsi sampai proses mati, tanpa menyentuh file. Bila SQLite
         * sendiri rusak, ini ikut melempar dan exception dibiarkan naik.
         */
        private fun newInMemoryInstance(context: Context): MusicDatabase =
            Room.inMemoryDatabaseBuilder(context, MusicDatabase::class.java)
                .fallbackToDestructiveMigration()
                .build()
                .also { verifyOpen(it) }

        /**
         * True hanya bila kegagalan open TERBUKTI korupsi file — bukan
         * kegagalan lain. "database is locked" (transien) dan "database or
         * disk is full" sengaja TIDAK termasuk: keduanya bukan alasan
         * menghapus file pengguna.
         */
        private fun isCorruption(e: Throwable): Boolean {
            if (e is SQLiteDatabaseCorruptException) return true
            if (e is SQLiteException) {
                val message = e.message.orEmpty()
                return message.contains("not a database", ignoreCase = true) ||
                    message.contains("database disk image is malformed", ignoreCase = true) ||
                    message.contains("file is encrypted", ignoreCase = true)
            }
            // Room: "Room cannot verify the data integrity..." (identity
            // hash tidak cocok setelah migrasi) — rebuild sama amannya
            // dengan migrasi destruktif yang sudah dipakai di sini.
            if (e is IllegalStateException) {
                return e.message.orEmpty().contains(
                    "Room cannot verify the data integrity",
                    ignoreCase = true,
                )
            }
            return false
        }
    }
}
