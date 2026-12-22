package com.musictoday.ui.home

import android.app.Activity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.musictoday.data.smallThumbnail
import com.musictoday.ui.player.QueueTrack
import com.musictoday.ui.player.songQueueTracks
import uniffi.musictoday_core.MusicItem
import uniffi.musictoday_core.Section

/**
 * Layar Home (Task 5A): daftar section dari `repository.home()`,
 * tiap section menampilkan judul + item horizontal.
 * Thumbnail memakai [MusicItem.smallThumbnail] (w60/w120) — sesuai
 * Review Focus rencana (HP kentang). Tanpa animasi berat.
 *
 * Fix Pass 2 (F3): [onItemClick] menerima item yang ditap + antrean
 * lagu section itu, supaya tap lagu mengisi antrean dari section
 * tersebut (bukan hanya membuka player).
 */
@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    onItemClick: (MusicItem, List<QueueTrack>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsState()
    val isFallbackActive by viewModel.isFallbackActive.collectAsState()

    // BUG (audit runtime 2026-12-22, C2): flag fallback hanya dibaca di
    // dalam load(), jadi bila fallback aktif saat pengguna di layar lain
    // lalu kembali ke Home, banner "Mode cadangan" tidak tampil sampai
    // Home di-retry. Baca ulang tiap kali layar masuk komposisi
    // (navigasi kembali = masuk komposisi ulang, LaunchedEffect(Unit)
    // jalan lagi); pembacaannya best-effort dan murah (flag atomik).
    LaunchedEffect(Unit) {
        viewModel.refreshFallbackFlag()
    }

    // Cold start GILA (COLDSTART-RAM.md §8, butir 4): sinyal "fully
    // drawn" resmi untuk pengukuran TTFD. Saat Home pertama kali keluar
    // dari Loading (Success / Empty / Error — konten pertama yang
    // dilihat pengguna), beri tahu sistem bahwa aplikasi sudah tergambar
    // penuh; logcat mencatat `Fully drawn ... in ...ms` untuk batch
    // ukur (§5.3). Hanya sekali (guard `reported` + framework sendiri
    // mengabaikan panggilan ulang per activity): refresh atau retry
    // sesudahnya bukan cold start. Bila Home tidak pernah keluar dari
    // Loading (jaringan menggantung), sinyal tidak dikirim — sistem
    // tetap mencatat `Displayed` dari frame pertama, jadi pengukuran
    // TTID tidak hilang. Tidak ada perilaku yang berubah:
    // `reportFullyDrawn()` murni sinyal pengukuran, tanpa SplashScreen
    // library (lihat §8 butir 4 kenapa `installSplashScreen()` ditunda).
    //
    // D4 (gelombang 50 agent): tunggu SATU frame lewat `withFrameNanos`
    // sebelum melapor. `LaunchedEffect` jalan setelah rekomposisi
    // commit, TAPI sebelum frame berisi konten baru itu digambar —
    // melapor di situ terlalu dini (sinyal mendahului gambar sampai
    // satu frame). Setelah `withFrameNanos` kembali, frame yang
    // menggambar konten sudah diproduksi, jadi sinyal tepat saat UI
    // pertama benar-benar selesai digambar. Pola yang sama dipakai
    // MainActivity untuk startService setelah frame pertama. Thumbnail
    // sengaja TIDAK ditunggu (placeholder sudah tampil; menunggu
    // gambar jaringan membuat TTFD tak terbatas jaringan).
    val context = LocalContext.current
    var fullyDrawnReported by remember { mutableStateOf(false) }
    LaunchedEffect(uiState) {
        if (!fullyDrawnReported && uiState !is HomeUiState.Loading) {
            fullyDrawnReported = true
            withFrameNanos { }
            (context as? Activity)?.reportFullyDrawn()
        }
    }

    // Banner mode cadangan (Task 8) di atas konten, di semua state —
    // flag fallback di Rust bersifat sticky, jadi banner tetap tampil
    // selama proses hidup bila sekali saja jalur lokal terpakai.
    Column(modifier = modifier.fillMaxSize()) {
        if (isFallbackActive) {
            FallbackBanner()
        }
        Box(modifier = Modifier.weight(1f)) {
            HomeContent(
                uiState = uiState,
                onItemClick = onItemClick,
                onRetry = { viewModel.retry() },
            )
        }
    }
}

/** Banner penanda mode cadangan: jalur lokal, sebagian fitur terbatas. */
@Composable
private fun FallbackBanner() {
    Text(
        text = "Mode cadangan — memakai jalur lokal, sebagian fitur mungkin terbatas",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onTertiaryContainer,
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.tertiaryContainer)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

@Composable
private fun HomeContent(
    uiState: HomeUiState,
    onItemClick: (MusicItem, List<QueueTrack>) -> Unit,
    onRetry: () -> Unit,
) {
    when (val state = uiState) {
        HomeUiState.Loading -> Box(
            Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator()
        }

        is HomeUiState.Error -> Box(
            Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.padding(24.dp),
            ) {
                Text(state.message, style = MaterialTheme.typography.bodyMedium)
                Button(onClick = onRetry) {
                    Text("Coba lagi")
                }
            }
        }

        HomeUiState.Empty -> Box(
            Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            // Kosong bisa sesaat (mis. API mengembalikan 0 section); beri
            // jalan keluar yang sama seperti Error, bukan teks buntu.
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.padding(24.dp),
            ) {
                Text(
                    "Belum ada musik untuk ditampilkan.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Button(onClick = onRetry) {
                    Text("Muat ulang")
                }
            }
        }

        // Fix Pass 3 item 6 (N8 lanjutan): di bawah section home tampil
        // grup "Jelajahi" (explore) dan "Tangga Lagu" (charts). Grup yang
        // kosong tidak dirender — sama seperti section tanpa item.
        is HomeUiState.Success -> LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            items(state.sections) { section ->
                HomeSection(section = section, onItemClick = onItemClick)
            }
            if (state.exploreSections.isNotEmpty()) {
                item { SectionGroupTitle("Jelajahi") }
                items(state.exploreSections) { section ->
                    HomeSection(section = section, onItemClick = onItemClick)
                }
            }
            if (state.chartSections.isNotEmpty()) {
                item { SectionGroupTitle("Tangga Lagu") }
                items(state.chartSections) { section ->
                    HomeSection(section = section, onItemClick = onItemClick)
                }
            }
        }
    }
}

/** Judul grup section Home ("Jelajahi" / "Tangga Lagu") — lebih besar dari judul section. */
@Composable
private fun SectionGroupTitle(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleLarge,
        modifier = Modifier.padding(horizontal = 16.dp),
    )
}

@Composable
private fun HomeSection(
    section: Section,
    onItemClick: (MusicItem, List<QueueTrack>) -> Unit,
) {
    // F3: antrean section ini = lagu-lagunya saja (album/artis/playlist disaring).
    val queue = songQueueTracks(section.items)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = section.title,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(section.items) { item ->
                MusicItemCard(item = item, onClick = { onItemClick(item, queue) })
            }
        }
    }
}

/** Kartu item horizontal untuk Home: thumbnail kecil di atas, judul di bawah. */
@Composable
fun MusicItemCard(
    item: MusicItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .width(120.dp)
            .clickable(onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        AsyncImage(
            model = item.smallThumbnail()?.url,
            contentDescription = item.title,
            contentScale = ContentScale.Crop,
            placeholder = ColorPainter(MaterialTheme.colorScheme.surfaceVariant),
            error = ColorPainter(MaterialTheme.colorScheme.surfaceVariant),
            modifier = Modifier
                .size(120.dp)
                .clip(RoundedCornerShape(8.dp)),
        )
        Text(
            text = item.title,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        val subtitle = item.subtitle
        if (!subtitle.isNullOrBlank()) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
