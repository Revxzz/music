# Analisis Rating & Kompetitor — MusicToday Rebuild

- **Tanggal:** 20 Desember 2026
- **Tujuan:** menentukan apa yang harus dilakukan rebuild agar MENYAINGI bahkan MENGALAHKAN APK MusicToday asli (`musictoday.eu.cc`, v1.0.0).
- **Metode:** pencarian web (situs resmi, GitHub, ulasan media, data Google Play yang dikutip media), dibaca bersama laporan analisis statis APK (`~/workspace/musictoday-analysis/ANALYSIS.md`), rencana rebuild (`docs/PLAN.md`), dan kontrak API (`docs/API-CONTRACT.md`). APK tidak dijalankan; tidak ada data telemetri pengguna.

---

## 1. Rating MusicToday (APK asli) — hasil: TIDAK ADA DATA YANG BISA DIVERIFIKASI

Ini temuan terpenting dan harus ditulis apa adanya:

**Tidak ada rating, ulasan, atau komentar pengguna yang terverifikasi untuk APK MusicToday di `musictoday.eu.cc`.** Yang dicek 2026-12-20:

- Situs `musictoday.eu.cc` sendiri **tidak punya kolom rating, komentar, atau testimoni** — hanya tombol unduh, daftar fitur, dan FAQ (dibaca langsung 2026-12-20 14:52 UTC).
- APK **tidak ada di Google Play Store** (distribusi sideload, sertifikat self-signed, v1.0.0) — jadi tidak ada skor Play Store.
- APK **tidak ada di F-Droid / IzzyOnDroid** (tidak ditemukan dalam pencarian).
- Tidak ditemukan ulasan di media sosial, forum, Reddit, atau GitHub tentang APK ini.

**Peringatan jebakan — jangan sampai salah kutip:** semua hasil pencarian "MusicToday review/rating" yang muncul (Trustpilot, CrowdTrust, BBB, Glassdoor, situs kupon) adalah tentang **perusahaan LAIN dengan nama sama**: `stores.musictoday.com` / Musictoday II, LLC — toko merchandise artis di Crozet, Virginia, Amerika Serikat. Angka-angka itu (mis. Trustpilot 2,1/5 dari 221 ulasan; CrowdTrust 1,2/5; BBB rating A- dengan 29 keluhan) **bukan rating APK musik ini** dan dilarang dipakai sebagai bukti tentang APK ini. Dua entitas berbeda, nama sama.

**Konsekuensi untuk proyek ini:**

- Tidak ada baseline kepuasan pengguna yang bisa dikejar atau dikalahkan dalam bentuk angka bintang.
- "Mengalahkan MusicToday" tidak bisa diukur dengan rating — harus diukur dengan **metrik teknis yang bisa dibuktikan**: cold start, RAM, ukuran APK, waktu lagu mulai diputar, rasio error, dan keluhan pengguna yang masuk lewat kanal feedback (lihat §6).
- Karena tidak ada kanal feedback di APK asli (situs hanya bilang "beri tahu kami lewat email" tanpa alamat email yang terlihat di halaman), **pengguna APK asli tidak punya tempat melapor bug** — ini kelemahan yang bisa kita jadikan keunggulan (lihat prioritas #10).

---

## 2. Kompetitor — data terverifikasi

### 2.1 Aplikasi resmi (Google Play, angka dibaca media pada November 2026)

| Aplikasi | Rating Play Store | Jumlah rating | Ukuran | Iklan | Catatan |
|---|---|---|---|---|---|
| YouTube Music (Google) | 4,4/5 | ~7,9 juta | ~70,2 MB | Ada (gratis) | Background play butuh Premium; 5M+ instal |
| Spotify | 4,3/5 | ~36,5 juta | ~82,1 MB | Ada (gratis) | Skip terbatas & offline butuh Premium |
| Apple Music | 4,5/5 | ~770 ribu | — | Tidak ada free tier | Rating tertinggi dari ketiganya |

Sumber: AppBrain "Best Music Streaming Apps for Android in 2026" (diperbarui 23 Nov 2026); trendiapps/reviewed.app (angka Play Store dibaca 11 Nov 2026). Angka bisa berubah; yang stabil adalah **urutannya**: Apple Music 4,5 > YouTube Music 4,4 > Spotify 4,3.

**Pelajaran:** aplikasi resmi menang di discovery/rekomendasi dan keandalan, tapi kalah telak di ukuran (~70–82 MB vs 4 MB), iklan, dan harga (background play berbayar). Itulah celah yang dimainkan semua klien pihak ketiga — termasuk MusicToday dan rebuild kita.

### 2.2 Klien YouTube Music tidak resmi (kompetitor langsung)

| Aplikasi | Status (Des 2026) | Skala / bukti | Kelebihan yang relevan | Kelemahan yang terbukti |
|---|---|---|---|---|
| **SimpMusic** (maxrave-dev) | Aktif, sangat aktif | ~14.900 GitHub stars, ~900 forks, +1.400 stars/30 hari; GPL-3.0; Kotlin + Compose Multiplatform; Android + iOS + Desktop | Background play gratis, SponsorBlock, ReturnYouTubeDislike, EQ 10-band + AutoEq, crossfade, lirik sinkron multi-sumber, Android Auto, library sync, radio builder, 256 kbps (Premium) | Beta — README sendiri memperingatkan "may have many bugs and make it crash"; 489 open issues; discovery/rekomendasi lebih lemah dari YTM resmi; metadata kadang salah; fitur AI setengah jadi (Android Police, 16 Nov 2026) |
| **RiMusic** (fast4x) | Aktif (fork ViMusic) | v0.6.49+; multibahasa | Auto-cache dengan ukuran custom, download satu playlist penuh, sleep timer, statistik mendengarkan, visualizer, export/import playlist | Kustomisasi berat = APK lebih besar & kompleks; basis kode fork lama |
| **ViMusic** (vfsfitvnm) | **MATI** | Issue #1492 (Feb 2024): "THIS APP IS DEAD. Use a fork of it" | — | Proyek induk mati; pengguna diarahkan ke RiMusic |
| **InnerTune** (z-huang) | Inti berhenti, fork lanjut | v0.5.10 (Sep 2024), 6,5 MB; fork Malopieds/InnerTune aktif | Login YT, lirik sinkron + terjemahan, skip silence, normalisasi audio, tempo/pitch, Android Auto, Material 3 | Rilis terakhir 2024; ketergantungan pada fork untuk perbaikan |

Sumber: github.com/maxrave-dev/SimpMusic (diakses 20 Des 2026); github.com/fast4x/RiMusic; github.com/z-huang/InnerTune; androidpolice.com (16 Nov 2026 & 26 Jun 2025); mc3.dev; ailternative.com.

**Pelajaran terpenting dari kompetitor:**

1. **Proyek yang berhenti mati** — ViMusic mati, InnerTune intinya berhenti. Keberlangsungan (maintenance) adalah fitur: pengguna pindah bukan karena fitur, tapi karena aplikasi berhenti diperbaiki.
2. **Keandalan mengalahkan fitur** — Android Police (Nov 2026) tentang SimpMusic: YTM resmi "simply works" saat memutar lagu/podcast di perangkat apa pun; klien open-source kadang gagal. SimpMusic menang di fitur (EQ, crossfade, SponsorBlock) tapi kalah di discovery dan keandalan.
3. **Ringan itu nilai jual yang terbukti** — Android Police (Jun 2025): SimpMusic "light enough to be used on older phones and doesn't hog battery life"; Spotify terlihat jelas di statistik baterai, SimpMusic tidak. Inilah segmen HP kentang.
4. **Semua klien tidak resmi rapuh terhadap YouTube** — SimpMusic sendiri mengakui "player error will happen and it's normal" karena bergantung pada YouTube Music. Tidak ada klien yang kebal; yang membedakan adalah seberapa cepat diperbaiki dan apakah ada jalur cadangan.

### 2.3 Pemutar lokal ringan (kategori berbeda, tapi relevan untuk ekspektasi "ringan")

Fossify Music Player ~10 MB, Music Player GO ~8 MB, Musicolet <10 MB, VLC ~30 MB (this-calculator.com, 2026). Ini pemutar file lokal — bukan streaming — jadi bukan kompetitor langsung, tapi mereka membentuk ekspektasi pengguna HP kentang: **aplikasi musik yang bagus seharusnya <20 MB dan RAM <50 MB**. Target rencana kita (≤10 MB, RAM <150 MB) masih longgar dibanding ekspektasi ini; lihat prioritas #3.

---

## 3. Keluhan umum pengguna aplikasi musik ringan (terverifikasi)

Dari SlashGear, blog.ipro.cc, Android Police, dan this-calculator.com:

1. **Musik mati sendiri di background** — penyebab #1: manajemen baterai Android (battery optimization / "sleeping apps" Samsung) membunuh service pemutar. Pengguna mengira aplikasinya rusak. Ini keluhan paling mematikan karena merusak fungsi inti.
2. **Freeze / stutter saat RAM kecil** — aplikasi hang saat lagu berikutnya dimuat (buffering/cache), terutama saat playlist panjang, storage hampir penuh, atau pindah jaringan. Pesan "Buffering" / "Network error" / "Playback error" muncul.
3. **Stream basi (cached URL kedaluwarsa)** — lagu berhenti di tengah karena URL stream yang di-cache sudah kedaluwarsa dan tidak di-refresh.
4. **Baterai boros** — biasanya karena kualitas tinggi terus-menerus, gapless playback, atau service background yang tidak perlu. Pengguna HP kentang langsung menghapus aplikasi boros baterai.
5. **Lirik tidak sinkron / tidak ada** — lirik telat, tidak ada lirik, atau aplikasi error saat lirik kosong.
6. **Download gagal / corrupt** — unduhan terpotong tanpa resume, file setengah jadi menumpuk, status tidak jelas.
7. **Discovery buruk** — rekomendasi tidak relevan, pencarian kalah dari aplikasi resmi (SimpMusic dikritik tepat di sini oleh Android Police).
8. **Crash saat startup / update** — cache korup, update bermasalah; tanpa kanal laporan, pengguna hanya bisa uninstall.

---

## 4. Perbandingan fitur: MusicToday asli vs rebuild (rencana)

Fitur MusicToday asli diambil dari `ANALYSIS.md` + situs resmi. Status rebuild diambil dari `docs/PLAN.md`.

| Fitur | MusicToday asli (v1.0.0) | Rebuild (rencana) | Penilaian |
|---|---|---|---|
| Cari lagu/artis/album | ✅ | ✅ Task 5 | Sama |
| Home: mix, pilihan harian, mood (Chill/Commute/Energize) | ✅ | ✅ Task 5 | Sama |
| Charts & Explore | ✅ | ✅ (endpoint ada) | Sama |
| Halaman artis / album / playlist | ✅ | ✅ Task 5 | Sama |
| Favorit, riwayat, playlist buatan, antrean | ✅ (Room 7 tabel) | ✅ Task 4 | Sama |
| Lirik sinkron (ketuk artwork) | ✅ (lrclib + lyrics.ovh di Lokal; via proxy di API) | ✅ Task 5 + fallback lrclib/lyrics.ovh | Sama, lebih kuat (fallback eksplisit) |
| Shuffle, repeat, antrean, sleep timer | ✅ | ✅ Task 3 + 5 | Sama |
| Background playback (Media3) | ✅ | ✅ Task 3 | Sama |
| Download offline | ✅ (SnapYT v3, 27 format) | ✅ Task 4 | Sama |
| Tanpa iklan / tanpa login / tanpa tracking | ✅ | ✅ (constraint) | Sama |
| Ukuran APK | **~4,0 MB** | Target ≤10 MB | **Rebuild LEBIH LONGSOR — harus diperketat (lihat #3)** |
| Dua jalur data (Lokal Innertube + proxy API) | ✅ (Lokal: langsung + fallback proxy) | ❌ API saja; fallback "Task 9" disebut di constraint tapi **tidak ada Task 9 di rencana** | **Celah terbesar — lihat #5** |
| Rust core (parsing/cache cepat, RAM kecil) | ❌ (Kotlin saja) | ✅ Task 2 (selesai) | Keunggulan rebuild |
| Anggaran performa terukur (cold start, RAM) | ❌ (tidak ada bukti pengukuran) | ✅ Task 6 | Keunggulan rebuild |
| Equalizer / crossfade / normalisasi audio | ❌ | ❌ (tidak di rencana) | Seri — tapi kompetitor (SimpMusic/InnerTune) punya |
| Android Auto | ❌ | ❌ | Seri — kompetitor punya |
| Login & rekomendasi personal | ❌ | ❌ | Seri — aplikasi resmi menang di sini, tidak bisa dikejar tanpa akun |
| Pemutaran file lokal | ❌ | ❌ | Seri — RiMusic/InnerTune punya |
| Podcast | ❌ | ❌ | Seri — YTM/Spotify punya |
| Kanal update & feedback pengguna | ❌ (tidak ada; situs tanpa alamat email terlihat) | ❌ (tidak di rencana) | Seri — kelemahan bersama, bisa jadi pembeda |
| Ketahanan saat API mati | ⚠️ Lokal tahan (Innertube langsung); API mati total | ❌ Mati total bila ytapi mati (risiko diterima user) | **Kelemahan rebuild vs varian Lokal** |

**Kesimpulan perbandingan:** rencana rebuild saat ini **menyamai** MusicToday di semua fitur, tapi **belum mengalahkannya di satu pun fitur yang terlihat pengguna** — kecuali performa internal (Rust core, anggaran terukur) yang pengguna hanya rasakan secara tidak langsung. Satu-satunya jalan mengalahkan yang asli adalah: (a) lebih cepat + lebih ringan secara terukur, (b) lebih andal saat jaringan/API bermasalah, dan (c) dirawat terus (update + kanal feedback). Tanpa ketiganya, rebuild hanya "MusicToday yang ditulis ulang".

---

## 5. Daftar prioritas — 10 hal yang paling menentukan (diurutkan berdasarkan dampak ke pengguna HP kentang)

### #1 — Musik TIDAK PERNAH mati sendiri di background
**Dampak:** tertinggi. Satu kali musik mati di tengah lagu = uninstall.
**Yang harus dilakukan:** foreground service MediaSession yang benar, panduan dalam aplikasi untuk menonaktifkan battery optimization (dengan tombol deep-link ke Settings), dan uji skenario: layar terkunci 30 menit, pindah aplikasi, mode hemat daya. Uji ini masuk Task 6.
**Pembanding:** keluhan #1 di §3; MusicToday asli tidak punya panduan ini (tidak ada bukti di string APK).

### #2 — Lagu mulai diputar <1 detik setelah tap
**Dampak:** ini yang dirasakan setiap kali pakai aplikasi. "Cepat" adalah klaim utama situs MusicToday — kalah di sini berarti kalah di janji utamanya.
**Yang harus dilakukan:** cache audio URL + prefetch lagu berikutnya di antrean; refresh URL sebelum expiry (sudah di rencana Task 3, expiry ~6 jam, refresh bila <60 detik); jangan blokir pemutaran menunggu lirik/thumbnail.
**Target ukur:** tap → suara keluar <1 detik di jaringan 4G, <2 detik di 3G lemah.

### #3 — APK ≤5 MB dan RAM <100 MB (ketatkan target rencana!)
**Dampak:** HP kentang punya storage & RAM sempit; ukuran APK adalah filter pertama sebelum instal.
**Yang harus dilakukan:** ubah target rencana dari ≤10 MB menjadi **≤5 MB** (asli 4,0 MB — target 10 MB berarti kita boleh 2,5× lebih gemuk dari yang dikalahkan; itu bukan menang). RAM target dari <150 MB menjadi **<100 MB** saat memutar. Ukur dengan `scripts/measure-apk.sh` (Task 6) dan jadikan gate rilis: gagal target = tidak rilis.
**Pembanding:** MusicToday 4,0 MB; InnerTune 6,5 MB; YTM ~70 MB; Spotify ~82 MB.

### #4 — Hemat kuota & storage: unduhan Opus 71 kbps sebagai default
**Dampak:** pengguna HP kentang umumnya pakai kuota terbatas dan storage kecil.
**Yang harus dilakukan:** jadikan Opus 71 kbps (~2,65 MB/lagu 5 menit) sebagai kualitas unduhan default (sudah terbukti di kontrak API); MP3 128 kbps hanya opsi. Thumbnail selalu w60/w120, cache gambar dibatasi. Tampilkan ukuran sebelum unduh.
**Pembanding:** kontrak API § Download; MusicToday asli tidak menunjukkan bukti ada pilihan kualitas hemat.

### #5 — Jalur cadangan saat proxy mati (perbaiki "Task 9" yang hilang)
**Dampak:** satu-satunya kelemahan fatal rebuild vs varian Lokal MusicToday. Bila ytapi mati, aplikasi kita mati total; varian Lokal asli tetap jalan.
**Yang harus dilakukan:** (a) tulis Task 9 yang sesungguhnya ke dalam rencana (saat ini hanya disebut di Global Constraints tanpa isi); (b) implementasikan mode Lokal/Innertube sebagai fallback otomatis mengikuti `LocalScraper` hasil decode — dipakai hanya bila ytapi error berulang; (c) beri tahu pengguna dengan jelas ("mode cadangan aktif") bukan error samar.
**Pembanding:** MusicToday Lokal = langsung + fallback proxy. Kita harus membaliknya: proxy + fallback langsung. Tanpa ini, kita lebih rapuh dari yang kita kalahkan.

### #6 — Lirik yang benar-benar sinkron, dan tidak pernah bikin error
**Dampak:** lirik sinkron adalah fitur yang dipamerkan di situs MusicToday ("ketuk artwork untuk lirik yang bergerak mengikuti lagu"). Lirik telat/rusak langsung terlihat.
**Yang harus dilakukan:** pakai `syncedLyrics` (LRC) bila ada, jatuh ke `plainLyrics` bila tidak ada, tampilkan "lirik tidak tersedia" bila kosong — jangan pernah error/crash. Fallback lrclib → lyrics.ovh bila endpoint ytapi kosong (sudah di rencana Task 5). Uji dengan lagu Indonesia yang liriknya sering tidak ada di database.
**Pembanding:** keluhan #5 di §3; SimpMusic memakai 4 sumber lirik (SimpMusic Lyrics, LRCLIB, Spotify, YouTube Transcript).

### #7 — Unduhan yang bisa di-resume dan tidak pernah corrupt
**Dampak:** pengguna HP kentang sering unduh di jaringan putus-putus; unduhan gagal = fitur offline mati.
**Yang harus dilakukan:** pakai Range request (sudah teruji 206 di kontrak API), resume otomatis, bersihkan file parsial bila dibatalkan/gagal, status unduhan jujur (progress nyata, bukan spinner). Uji: matikan data di tengah unduhan, nyalakan lagi — harus lanjut, bukan ulang dari nol.
**Pembanding:** keluhan #6 di §3; string APK asli ("Unduhan terpotong", "Download gagal, coba lagi") menunjukkan masalah ini sudah dikenal di aplikasi asli.

### #8 — Pencarian & discovery yang terasa pintar (tanpa akun)
**Dampak:** ini titik lemah semua klien tidak resmi (Android Police tentang SimpMusic) dan satu-satunya area aplikasi resmi jauh lebih unggul. Tanpa akun, kita tidak bisa personalisasi cloud — tapi bisa maksimalkan yang ada.
**Yang harus dilakukan:** topResult yang akurat, riwayat pencarian lokal, "karena kamu mendengarkan X" dari riwayat lokal (on-device, tanpa server), mixes & moods dari endpoint yang sudah ada. Jangan janjikan rekomendasi sekelas YTM; janjikan pencarian yang cepat dan hasil yang relevan.
**Pembanding:** YTM/Spotify menang di sini; SimpMusic kalah di sini. Target realistis: **setara MusicToday asli, lebih baik dari SimpMusic**.

### #9 — Baterai: tidak ada kerja background selain memutar musik
**Dampak:** aplikasi boros baterai dihapus duluan di HP kentang.
**Yang harus dilakukan:** tidak ada sync berkala, tidak ada analytics, tidak ada refresh diam-diam; cache dibersihkan terjadwal hanya saat aplikasi dibuka; sleep timer benar-benar melepas service. Ukur drain baterai di Task 6 (bandingkan dengan MusicToday asli bila memungkinkan).
**Pembanding:** Android Police (Jun 2025): SimpMusic menang karena tidak boros baterai; Spotify kalah di sini.

### #10 — Dirawat terus + kanal feedback yang terlihat (keunggulan yang tidak dimiliki aslinya)
**Dampak:** ViMusic mati karena berhenti dirawat; MusicToday asli v1.0.0 tanpa kanal update/feedback yang jelas. Pengguna yang menemukan bug dan tidak bisa melapor akan pergi diam-diam.
**Yang harus dilakukan:** (a) nomor versi + changelog di dalam aplikasi; (b) tombol "Laporkan masalah" yang membuka email/ formulir dengan info versi & perangkat otomatis; (c) jadwal update yang dijanjikan (mis. perbaikan bug kritis ≤7 hari); (d) kunci signing rilis yang dijaga (Task 7) agar update selalu bisa dipasang menimpa versi lama.
**Pembanding:** ViMusic mati (Issue #1492); MusicToday asli tanpa kanal feedback terlihat.

---

## 6. Cara mengukur "menang" (karena rating bintang tidak tersedia)

Karena tidak ada rating yang bisa dikutip, kemenangan didefinisikan dengan metrik yang bisa diukur dan dibuktikan:

| Metrik | MusicToday asli (yang diketahui) | Target rebuild (menang =) | Cara ukur |
|---|---|---|---|
| Ukuran APK | 4,0 MB | ≤5 MB (target rencana diperketat dari 10 MB) | `scripts/measure-apk.sh` |
| Cold start (RAM 2 GB) | Tidak diketahui | <2 detik | adb + Task 6 |
| Tap → suara keluar | Tidak diketahui | <1 detik (4G) | Uji manual Task 6 |
| RAM saat memutar | Tidak diketahui | <100 MB | adb dumpsys meminfo |
| Musik mati di background (30 mnt, layar kunci) | Tidak diketahui | 0 kejadian | Uji skenario Task 6 |
| Unduhan terpotong → resume | Ada string error di APK asli | Resume otomatis, 0 file corrupt | Uji putus jaringan |
| Lirik sinkron tampil benar | Ada (klaim situs) | ≥95% lagu populer tampil sinkron/baik | Uji 20 lagu Indonesia populer |
| Crash saat startup | Tidak diketahui | 0 crash dalam 100 kali buka | Uji + laporan pengguna |
| Waktu perbaikan bug kritis | Tidak diketahui (tanpa kanal) | ≤7 hari, diumumkan di changelog | Proses, bukan tes |

**Catatan jujur:** baris "MusicToday asli" sebagian besar "tidak diketahui" karena APK tidak pernah diuji runtime dan tidak ada data pengguna. Artinya klaim "mengalahkan" harus selalu dibuktikan dengan angka rebuild sendiri, bukan dengan membandingkan pada angka asli yang tidak ada. Jangan pernah menulis "lebih cepat dari MusicToday" tanpa angka pengukuran berdampingan.

---

## 7. Risiko & batasan analisis ini

1. **Tidak ada data rating MusicToday yang asli** — semua angka rating di §1 tentang perusahaan lain (toko merchandise AS). Jangan dikutip untuk APK.
2. **Tidak ada uji runtime APK asli** — perbandingan fitur di §4 didasarkan pada analisis statis + situs resmi, bukan pemakaian langsung. Perilaku nyata (mis. kecepatan, keandalan background) bisa berbeda.
3. **Angka Play Store dikutip dari media** (AppBrain, trendiapps; dibaca Nov 2026) — bukan dari Play Store langsung; bisa berubah.
4. **Kompetitor bergerak cepat** — SimpMusic bertambah ~1.400 stars/30 hari (Des 2026); fitur dan status bisa berubah dalam hitungan minggu. Laporan ini perlu diulang tiap rilis besar.
5. **Risiko hukum tetap ada** — semua klien YouTube Music tidak resmi (termasuk yang asli dan rebuild) melanggar ToS YouTube dan mengunduh konten berhak cipta; "menang" di sini adalah menang produk, bukan menang legalitas.

---

## 8. Ringkasan eksekutif

- **Rating MusicToday: tidak ada.** Jangan cari angka bintang — tidak ada, dan angka "MusicToday" yang beredar di internet adalah perusahaan merchandise AS yang berbeda.
- **Lawan sebenarnya bukan rating, tapi tiga hal:** kecepatan yang dirasakan, keandalan (musik tidak mati, unduhan tidak gagal), dan keberlangsungan (aplikasi terus dirawat).
- **Rencana rebuild saat ini baru menyamai, belum mengalahkan.** Tiga perubahan wajib sebelum klaim menang: (1) ketatkan target ukuran/RAM (≤5 MB, <100 MB); (2) tulis dan implementasikan Task 9 fallback mode Lokal — tanpa ini rebuild lebih rapuh dari varian Lokal aslinya; (3) tambahkan kanal feedback + janji update.
- **Yang tidak boleh ditiru dari kompetitor:** fitur menumpuk sampai berat (SimpMusic) dan proyek yang berhenti dirawat (ViMusic, InnerTune inti). Menang di HP kentang = sedikit fitur, semuanya bekerja, selamanya dirawat.
