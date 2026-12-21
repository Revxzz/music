# Proposal: SearchViewModel abaikan flag `success=false` dari API

- **Tanggal:** 20 Desember 2026
- **Penulis:** Agen UI Home/Search (#6)
- **File terkait:** `app/src/main/java/com/musictoday/ui/search/SearchViewModel.kt`
  (milik agen Bug Fixer C — **file ini tidak disentuh**, hanya proposal)
- **Status:** PROPOSAL — BELUM DITERAPKAN, BELUM TERVERIFIKASI (Gradle)

## Temuan

Kontrak API (`docs/API-CONTRACT.md` §2): bentuk error adalah
`{"success": false, "error": "<pesan>", "status": 400}`.

`SearchViewModel.search()` (dan sebelumnya `HomeViewModel.load()`)
tidak pernah memeriksa `response.success`. Bila API mengembalikan
`success=false` dengan `results` kosong dan `topResult` null, state
menjadi `Empty` ("Tidak ada hasil...") — padahal itu kegagalan API,
bukan "pencarian tidak menemukan apa-apa". Pengguna mendapat pesan
yang salah dan tidak ada sinyal bahwa ini error server; tombol
"Coba lagi" tidak muncul (hanya ada di state `Error`).

Kasus yang lebih buruk: `success=false` tapi `results` tidak kosong
(sebagian data) akan tampil sebagai `Success` — data yang seharusnya
ditolak sebagai error malah ditampilkan.

## Bukti

- `SearchResponse` punya field `success: Boolean` (binding UniFFI,
  `musictoday_core.kt:2558`) — tidak dibaca di `SearchViewModel.kt`.
- `HomeViewModel` punya celah yang sama dan **sudah diperbaiki** oleh
  agen UI Home/Search: `if (!response.success) → Error(...)` +
  2 tes baru (`success=false menjadi Error bukan Empty`,
  `success=false dengan sections tetap menjadi Error bukan Success`)
  di `HomeViewModelTest.kt`.

## Perbaikan yang diusulkan (minimal, 1 blok)

Di `SearchViewModel.search()`, setelah `repository.search(...)`,
sebelum cabang Empty/Success:

```kotlin
if (!response.success) {
    _uiState.value = SearchUiState.Error(
        "Pencarian gagal. Periksa koneksi internet, lalu coba lagi.",
    )
    return
}
```

Catatan: `SearchResponse` tidak membawa pesan `error` dari API
(binding hanya punya `success/query/filter/page/continuation/
topResult/results`), jadi pesan generik Bahasa Indonesia sudah tepat;
tidak perlu menampilkan detail error mentah.

## Tes yang diusulkan (di `SearchViewModelTest.kt`)

- `success=false menjadi Error bukan Empty` — fake mengembalikan
  `SearchResponse(success=false, ..., topResult=null, results=emptyList())`
  → assert `SearchUiState.Error` dengan pesan mengandung
  "Pencarian gagal".
- `success=false dengan results tetap menjadi Error bukan Success` —
  fake mengembalikan `success=false` + `sampleSearch(...)` →
  assert `Error`.

## Bukan bagian proposal ini

- Perbaikan `collect → collectLatest` dan guard `ensureActive()` sudah
  dikerjakan agen Bug Fixer C saat proposal ini ditulis (diff terlihat
  di `git status`); proposal ini tidak menyentuh area itu.
- Debounce 300 ms tidak berubah.
