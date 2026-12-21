# Proposal Room — Foreign Key + Cascade + Index (M9 lanjutan)

- **Tanggal:** 2026-12-20
- **Penulis:** agen ROOM/LIBRARY #5
- **Status:** PROPOSAL — belum diterapkan. Alasan: perubahan ini menyentuh
  skema (entity + `MusicDatabase` versi/migrasi), sementara
  `MusicDatabase.kt` sedang dimodifikasi agen revisi putaran 2 (M14:
  v1→v2) — aturan tim melarang edit file yang sudah dimodifikasi agen
  lain. Terapkan proposal ini SETELAH putaran 2 selesai / file bersih.
- **Terkait:** BUG-LIST M9 (delete playlist tanpa cascade), M10 (N+1 —
  sudah tertutup di DAO/repository putaran 2, bukan di entity).

## 1. Temuan audit (kode saat ini, branch `plan/rebuild-2026-12-20`)

Tidak satu pun dari 7 entity mendeklarasikan `ForeignKey` atau `Index`:

| Tabel | Kolom referensi | FK? | Index? |
|---|---|---|---|
| `favorites` | `songId` → `songs.id` | tidak | tidak |
| `history` | `songId` → `songs.id` | tidak | tidak |
| `playlist_songs` | `playlistId` → `playlists.id`, `songId` → `songs.id` | tidak | tidak |
| `queue` | `songId` → `songs.id` | tidak | tidak |
| `downloads` | `songId` → `songs.id` | tidak | tidak |
| `songs`, `playlists` | — (induk) | — | PK saja |

Dampak nyata:

1. **M9 tertutup setengah.** Putaran 2 menutup M9 di lapisan
   repository/DAO (`LibraryRepository.deletePlaylist` =
   `deleteSongsForPlaylist` + `delete` dalam satu `withTransaction`).
   Tapi `PlaylistDao.delete()` sendiri tetap DELETE telanjang: pemanggil
   langsung DAO itu (atau DAO lain di masa depan) masih bisa
   meninggalkan baris `playlist_songs` yatim. Tes pinning di
   `EntityTest.playlistSongEntity_hapusPlaylistLangsung_meninggalkanYatim_dokumentasiM9`
   membuktikan perilaku ini di runtime (BELUM TERVERIFIKASI — Gradle).
2. **Tidak ada jaminan integritas referensial.** Baris `favorites` /
   `history` / `queue` / `downloads` yang menunjuk `songId` yang tidak
   ada di `songs` bisa tersimpan diam-diam (saat ini tidak terjadi
   karena repository selalu `insertIfAbsent` dulu — tapi itu konvensi,
   bukan jaminan skema).
3. **Join tanpa index.** Semua `get*Songs()` DAO memakai
   `INNER JOIN ... ON s.id = <tabel>.songId` tanpa index di kolom
   `songId` anak. Untuk library kecil dampaknya tidak terasa, tapi
   Room sendiri merekomendasikan index pada kolom foreign key.

Yang TIDAK perlu diubah: `SongEntity` (induk, PK `id` cukup),
`PlaylistEntity` (induk, PK `id` cukup). Tidak ada kolom lain yang
perlu index (query `ORDER BY playedAt/addedAt/createdAt` tidak
difilter — index tidak membantu).

## 2. Perubahan yang diusulkan

### 2.1 `PlaylistSongEntity.kt` — FK cascade ganda + index

```kotlin
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

@Entity(
    tableName = "playlist_songs",
    primaryKeys = ["playlistId", "songId"],
    foreignKeys = [
        ForeignKey(
            entity = PlaylistEntity::class,
            parentColumns = ["id"],
            childColumns = ["playlistId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = SongEntity::class,
            parentColumns = ["id"],
            childColumns = ["songId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("playlistId"), Index("songId")],
)
data class PlaylistSongEntity(
    val playlistId: Long,
    val songId: String,
    val position: Int,
    val addedAt: Long = System.currentTimeMillis(),
)
```

Catatan: `onDelete = CASCADE` pada `songId` berarti menghapus lagu dari
`songs` ikut menghapus keanggotaannya di semua playlist. Itu perilaku
yang diinginkan (lagu yang tidak ada tidak boleh tetap terdaftar di
playlist). Bila koordinator tidak menginginkan itu, pakai
`onDelete = ForeignKey.CASCADE` hanya untuk `playlistId` dan
`onDelete = ForeignKey.NO_ACTION` untuk `songId` — tapi jangan biarkan
keduanya `NO_ACTION`, karena itu sama dengan keadaan sekarang.

### 2.2 `FavoriteEntity.kt`, `HistoryEntity.kt`, `QueueEntity.kt`, `DownloadEntity.kt`

Pola yang sama — satu FK ke `songs.id` + satu index di `songId`:

```kotlin
@Entity(
    tableName = "favorites",
    foreignKeys = [
        ForeignKey(
            entity = SongEntity::class,
            parentColumns = ["id"],
            childColumns = ["songId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("songId")],
)
```

Terpenting adalah `downloads`: `DownloadWorker`/`LibraryRepository`
mengandalkan baris `downloads` sebagai sumber kebenaran status unduh,
sementara `songs.isDownloaded` adalah cerminannya (lihat I9). Dengan
FK cascade, menghapus lagu juga membersihkan status unduhnya — tidak
ada lagi baris `downloads` COMPLETED untuk lagu yang sudah tidak ada.

### 2.3 `MusicDatabase.kt` — versi + migrasi

```kotlin
// v3: FK + cascade + index di favorites/history/playlist_songs/
// queue/downloads (proposal agen ROOM #5).
version = 3,
```

Karena belum ada rilis ke pengguna (versionCode 1, versionName 1.0.0),
`fallbackToDestructiveMigration()` yang sudah ada di `getInstance()`
(M14, putaran 2) sudah cukup — tidak perlu objek `Migration(2, 3)`
formal. Bila aplikasi SUDAH terinstal di perangkat pengguna sebelum
ini diterapkan, ganti dengan migrasi eksplisit:

```kotlin
val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        // SQLite tidak bisa menambah FK ke tabel yang sudah ada:
        // buat ulang tiap tabel anak (CREATE baru -> COPY -> DROP lama
        // -> RENAME). Urutan: playlist_songs, favorites, history,
        // queue, downloads. Sertakan juga CREATE INDEX.
        // (Jangan lupa: data yatim yang sudah ada akan GAGAL dimigrasi
        // bila FK ditegakkan saat COPY — bersihkan dulu dengan
        // DELETE FROM <anak> WHERE songId NOT IN (SELECT id FROM songs)
        // dan DELETE FROM playlist_songs WHERE playlistId NOT IN
        // (SELECT id FROM playlists).)
    }
}
```

Peringatan migrasi: bila ada baris yatim di DB lama, `COPY` dengan FK
aktif akan gagal — jadi langkah pembersihan di atas wajib sebelum
`CREATE TABLE` baru, atau jalankan migrasi dengan FK sementara
dimatikan (`PRAGMA foreign_keys=OFF` selama migrasi, lalu nyalakan
lagi — Room melakukannya otomatis di `Migration`, tapi pembersihan
tetap diperlukan agar data yatim tidak hilang diam-diam tanpa jejak;
catat jumlah baris yang dibersihkan di log).

## 3. Tes yang harus berubah / ditambah saat proposal diterapkan

1. **Balik tes pinning** `EntityTest`
   `playlistSongEntity_hapusPlaylistLangsung_meninggalkanYatim_dokumentasiM9`
   menjadi assert baris ikut terhapus (cascade), mis. namanya
   `..._hapusPlaylistLangsung_ikutMenghapusLaguPlaylist`.
2. **Tambah tes FK enforcement** di `EntityTest` (Room in-memory
   menegakkan FK secara default):
   - insert `FavoriteEntity(songId = "TIDAK-ADA")` tanpa baris `songs`
     → `SQLiteConstraintException`.
   - insert `PlaylistSongEntity(playlistId = 999, ...)` tanpa playlist
     → `SQLiteConstraintException`.
   - hapus `SongEntity` → baris `favorites`/`history`/`queue`/
     `downloads`/`playlist_songs` untuk lagu itu ikut hilang.
3. **Ubah `database_version_dua_M14`** di `EntityTest` menjadi versi 3.
4. Semua tes di atas BELUM TERVERIFIKASI sampai
   `./gradlew :app:testDebugUnitTest` bisa jalan (blocker I7).

## 4. Yang sengaja TIDAK diusulkan

- **Index di `position` / `playedAt` / `addedAt`:** query tidak pernah
  memfilter kolom itu (hanya `ORDER BY`), jadi index tidak membantu.
- **FK di `DownloadEntity.quality` / enum status:** `status` adalah
  String bebas (`DownloadStatus.*` hanya konstanta) — bukan referensi
  tabel, tidak perlu FK.
- **Menghapus `PlaylistSongDao.deleteSongsForPlaylist` / transaksi di
  `deletePlaylist`:** tetap dipertahankan sebagai pertahanan ganda
  (defense in depth) — cascade adalah jaring pengaman skema, transaksi
  repository adalah jalur utama. Keduanya boleh hidup berdampingan.
