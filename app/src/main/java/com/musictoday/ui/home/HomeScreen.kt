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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.musictoday.ColdStartTrace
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
    // drawn" resmi untuk pengukuran TTFD. Saat Home pertama kali
    // menampilkan konten yang berhasil dimuat (Success / Empty), beri
    // tahu sistem bahwa aplikasi sudah tergambar penuh; logcat mencatat
    // `Fully drawn ... in ...ms` untuk batch ukur (§5.3). Hanya sekali
    // (guard di [FullyDrawnReporter]; framework sendiri juga mengabaikan
    // panggilan ulang per activity): refresh atau retry sesudahnya bukan
    // cold start. Bila Home tidak pernah menampilkan konten (jaringan
    // menggantung di Loading, atau Error), sinyal tidak dikirim — Error
    // sengaja TIDAK melapor (E3): layar error bukan konten yang berhasil
    // tampil; sistem tetap mencatat `Displayed` dari frame pertama, jadi
    // pengukuran TTID tidak hilang, sementara TTFD yang hilang tetap
    // terlihat hilang di batch ukur, bukan tertutup sinyal palsu.
    // Selain sinyalnya sendiri, tidak ada perilaku UI yang berubah:
    // `reportFullyDrawn()` murni sinyal pengukuran, tanpa SplashScreen
    // library (lihat §8 butir 4 kenapa `installSplashScreen()` ditunda). Thumbnail sengaja TIDAK ditunggu
    // (placeholder sudah tampil; menunggu gambar jaringan membuat TTFD
    // tak terbatas jaringan).
    //
    // E3 (2026-12-22, perbaikan D4): D4 menunggu SATU `withFrameNanos`,
    // yang kembali di AWAL frame berikutnya — sebelum frame itu digambar —
    // jadi sinyal mendahului gambar sampai satu frame. [FullyDrawnReporter]
    // menunggu DUA frame (frame N menggambar konten, frame N+1 memastikan
    // draw frame N selesai) dan baru melapor sesudahnya; flag "sudah
    // melapor" baru disetel setelah kedua tunggu lolos, jadi pembatalan
    // saat menunggu tidak menghabiskan jatah satu kali itu. Pola yang
    // sama (satu `withFrameNanos`) tetap dipakai MainActivity untuk
    // startService setelah frame pertama — di sana memang cukup, karena
    // start service hanya perlu berada di luar jalur frame pertama,
    // bukan menunggu gambar selesai.
    val context = LocalContext.current
    val fullyDrawnReporter = remember {
        FullyDrawnReporter(report = { (context as? Activity)?.reportFullyDrawn() })
    }
    LaunchedEffect(uiState) {
        if (fullyDrawnReporter.reportIfReady(
            uiState is HomeUiState.Success || uiState is HomeUiState.Empty,
        )) {
            // E4 (2026-12-22): stempel TTFD sisi aplikasi — selisih
            // dengan app_onCreate_start ≈ TTFD; bandingkan dengan
            // `Fully drawn ... in ...ms` sistem di logcat yang sama.
            ColdStartTrace.mark("fully_drawn")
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
