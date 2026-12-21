#!/usr/bin/env bash
# Ukur APK / komponen APK terhadap anggaran HP kentang (Task 6, agen #14).
#
# Target (LEDGER Rulings 2026-12-20): APK <= 5 MB (APK asli 4,0 MB),
# cold start < 2 dtk di HP RAM 2-3 GB, RAM resident < 100 MB saat memutar.
# Satuan anggaran: MiB (1 MiB = 1.048.576 B); angka MB desimal juga ditampilkan.
#
# Dua mode pemakaian:
#   ./scripts/measure-apk.sh                 -> mode komponen (tanpa APK):
#        ukur .so per ABI, binding Kotlin, resource, file terbesar, dan
#        nilai tiap skenario (kedua ABI / single-ABI, mentah / strip).
#        Dipakai selama APK belum bisa di-build (blocker Gradle).
#   ./scripts/measure-apk.sh path/ke/app.apk  -> mode APK:
#        ukur ukuran APK + isi (aapt2, .so, dex) seperti sebelumnya.
#
# Cold start & RAM HANYA bisa diukur di emulator/perangkat — di VM ini
# selalu SKIP (tidak ada emulator/perangkat). Tidak ada klaim lolos
# untuk apa pun yang tidak terukur di sini.
#
# Skrip ini TIDAK menjalankan Gradle dan TIDAK mengubah file repo:
# uji strip dilakukan pada salinan di direktori temporer saja.
set -u
REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
BUDGET_MIB=5
BUDGET_BYTES=$((BUDGET_MIB * 1048576))
fail=0

mib()  { python3 -c "print(f'{$1 / 1048576:.2f}')" 2>/dev/null || echo "?"; }
mb()   { python3 -c "print(f'{$1 / 1000000:.2f}')" 2>/dev/null || echo "?"; }
human() { # bytes -> "N B (X.XX MiB / Y.YY MB)"
    echo "$1 B ($(mib "$1") MiB / $(mb "$1") MB)"
}
find_llvm_strip() {
    if [ -n "${LLVM_STRIP:-}" ] && [ -x "$LLVM_STRIP" ]; then echo "$LLVM_STRIP"; return 0; fi
    local ndk="$HOME/android-sdk/ndk/27.2.12479018/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip"
    if [ -x "$ndk" ]; then echo "$ndk"; return 0; fi
    command -v llvm-strip >/dev/null 2>&1 && command -v llvm-strip && return 0
    return 1
}

echo "== Anggaran: APK <= $BUDGET_MIB MiB ($BUDGET_BYTES B) | cold start < 2 dtk | RAM < 100 MB =="
echo "== Repo: $REPO_ROOT"
echo

# ---------------------------------------------------------------- mode APK
if [ -n "${1:-}" ]; then
    APK="$1"
    [ -f "$APK" ] || { echo "FAIL: APK tidak ditemukan: $APK"; echo "Pemakaian: $0 [path/ke.apk]"; exit 1; }
    size_bytes=$(stat -c %s "$APK")
    echo "APK: $APK"
    echo "Ukuran: $(human "$size_bytes") — target <= $BUDGET_MIB MiB"
    if [ "$size_bytes" -le "$BUDGET_BYTES" ]; then
        echo "PASS: ukuran APK dalam anggaran"
    else
        echo "FAIL: APK melebihi anggaran ${BUDGET_MIB} MiB (kelebihan $((size_bytes - BUDGET_BYTES)) B)"
        fail=1
    fi
    AAPT2="${AAPT2:-$HOME/android-sdk/build-tools/35.0.0/aapt2}"
    if [ -x "$AAPT2" ]; then
        echo "--- aapt2 dump badging ---"
        "$AAPT2" dump badging "$APK" | grep -E "package:|application-label|launchable-activity" || true
    else
        echo "SKIP: aapt2 tidak ditemukan di $AAPT2"
        fail=1
    fi
    echo "--- isi APK (12 entri terbesar, ukuran uncompressed) ---"
    unzip -l "$APK" | sort -k4 -n -r | head -n 14
    echo "--- native libs (.so) ---"
    unzip -l "$APK" | grep "\.so$" || echo "(tidak ada .so)"
    echo "--- dex ---"
    unzip -l "$APK" | grep "\.dex$" || echo "(tidak ada .dex)"
    echo "--- resource (res/ + assets/) ---"
    unzip -l "$APK" | grep -E "res/|assets/" | sort -k4 -n -r | head -n 10 || echo "(tidak ada res/assets)"
fi

# ------------------------------------------------------------ mode komponen
# Dijalankan selalu (tanpa APK pun), dan juga sebagai pelengkap mode APK:
# komponen sumber adalah yang akan masuk ke APK berikutnya.
echo "--- komponen sumber (yang akan masuk APK) ---"
JINILIBS="$REPO_ROOT/core/jniLibs"
arm64_so="$JINILIBS/arm64-v8a/libmusictoday_core.so"
armv7_so="$JINILIBS/armeabi-v7a/libmusictoday_core.so"
arm64=0; armv7=0
for abi_path in "$arm64_so" "$armv7_so"; do
    if [ -f "$abi_path" ]; then
        sz=$(stat -c %s "$abi_path")
        echo ".so $(basename "$(dirname "$abi_path")"): $(human "$sz")"
        file "$abi_path" | sed 's/^[^:]*: /  /'
        if readelf -S "$abi_path" 2>/dev/null | grep -q "\.symtab"; then
            echo "  PERINGATAN: .so belum di-strip (masih ada .symtab) — buang-buang ukuran"
        fi
        case "$abi_path" in *arm64*) arm64=$sz;; *armeabi*) armv7=$sz;; esac
    else
        echo "TIDAK ADA: $abi_path"; fail=1
    fi
done
both_raw=$((arm64 + armv7))
echo "Total .so kedua ABI (mentah): $(human "$both_raw")"
if [ "$both_raw" -gt "$BUDGET_BYTES" ]; then
    echo "FAIL: .so kedua ABI saja sudah melebihi anggaran ${BUDGET_MIB} MiB (kelebihan $((both_raw - BUDGET_BYTES)) B)"
    fail=1
fi

# Uji strip pada salinan temporer (repo tidak disentuh).
arm64_stripped=0; armv7_stripped=0
if STRIP_BIN=$(find_llvm_strip); then
    echo "--- uji strip (salinan di /tmp, llvm-strip: $STRIP_BIN) ---"
    tmpdir="$(mktemp -d)"
    trap 'rm -rf "$tmpdir"' EXIT
    for abi_path in "$arm64_so" "$armv7_so"; do
        [ -f "$abi_path" ] || continue
        abi=$(basename "$(dirname "$abi_path")")
        cp "$abi_path" "$tmpdir/$abi.so"
        "$STRIP_BIN" "$tmpdir/$abi.so"
        sz=$(stat -c %s "$tmpdir/$abi.so")
        orig=$(stat -c %s "$abi_path")
        echo ".so $abi setelah strip: $(human "$sz") (hemat $((orig - sz)) B, $((100 * (orig - sz) / orig))%)"
        case "$abi" in arm64*) arm64_stripped=$sz;; armeabi*) armv7_stripped=$sz;; esac
    done
    both_stripped=$((arm64_stripped + armv7_stripped))
    echo "Total .so kedua ABI (strip): $(human "$both_stripped")"
else
    echo "SKIP: llvm-strip tidak ditemukan (set LLVM_STRIP atau pasang NDK) — ukuran setelah strip BELUM TERVERIFIKASI"
    fail=1
fi

# Binding Kotlin (UniFFI) + seluruh sumber Kotlin main + resource.
binding="$REPO_ROOT/app/src/main/java/com/musictoday/rust/uniffi/musictoday_core/musictoday_core.kt"
echo "--- binding & sumber Kotlin ---"
if [ -f "$binding" ]; then
    echo "Binding UniFFI musictoday_core.kt: $(human "$(stat -c %s "$binding")") ($(wc -l < "$binding") baris, sumber — BUKAN ukuran dex)"
else
    echo "TIDAK ADA: binding UniFFI"; fail=1
fi
kt_total=$(find "$REPO_ROOT/app/src/main/java" -name "*.kt" -exec stat -c %s {} + 2>/dev/null | awk '{s+=$1} END {print s+0}')
kt_count=$(find "$REPO_ROOT/app/src/main/java" -name "*.kt" 2>/dev/null | wc -l)
echo "Sumber Kotlin main: $(human "$kt_total") ($kt_count file — sumber, BUKAN dex; dex BELUM TERVERIFIKASI)"
echo "--- resource ---"
res_total=$(du -sb "$REPO_ROOT/app/src/main/res" 2>/dev/null | cut -f1)
echo "res/ total: $(human "${res_total:-0}")"
du -sb "$REPO_ROOT/app/src/main/res"/* 2>/dev/null | sort -rn | head -n 10 | while read -r b p; do
    echo "  $(basename "$p"): $(human "$b")"
done
echo "--- 10 file sumber terbesar (app/src, bukan yang masuk APK mentah-mentah) ---"
find "$REPO_ROOT/app/src" -type f -exec ls -l {} \; 2>/dev/null | sort -k5 -n -r | head -n 10 | awk '{printf "  %s B  %s\n", $5, $9}'
echo "--- konfigurasi build terkait ukuran ---"
grep -q "isMinifyEnabled = true" "$REPO_ROOT/app/build.gradle.kts" \
    && echo "R8/minify: AKTIF (isMinifyEnabled = true)" \
    || { echo "PERINGATAN: R8/minify NONAKTIF (isMinifyEnabled = false di app/build.gradle.kts) — dex akan besar"; }
if [ -s "$REPO_ROOT/app/proguard-rules.pro" ] && ! grep -q "placeholder" "$REPO_ROOT/app/proguard-rules.pro"; then
    echo "proguard-rules.pro: ada isi ($(wc -l < "$REPO_ROOT/app/proguard-rules.pro") baris)"
else
    echo "PERINGATAN: proguard-rules.pro hanya placeholder (1 baris komentar) — belum ada aturan keep/shrink"
fi
grep -q "abiFilters\|splits" "$REPO_ROOT/app/build.gradle.kts" \
    && echo "ABI split/filter: terkonfigurasi (periksa app/build.gradle.kts)" \
    || echo "PERINGATAN: tidak ada abiFilters/splits — APK universal membawa SEMUA ABI"
grep -q "profile.release" "$REPO_ROOT/core/Cargo.toml" \
    && echo "Cargo [profile.release]: ada (periksa core/Cargo.toml)" \
    || echo "PERINGATAN: core/Cargo.toml tanpa [profile.release] (tanpa strip/lto/panic=abort/opt-level eksplisit)"

# ------------------------------------------------- skenario vs anggaran
echo "--- skenario vs anggaran ${BUDGET_MIB} MiB ($BUDGET_BYTES B) ---"
echo "(.so disimpan TANPA kompresi di APK, jadi ukuran APK ~= jumlah komponen + dex + manifest + overhead zip)"
scenario() { # $1=nama $2=ukuran .so
    local headroom=$((BUDGET_BYTES - $2))
    if [ "$headroom" -ge 0 ]; then
        echo "  $1: .so $(human "$2") — sisa anggaran untuk dex+res+manifest+overhead: $(human "$headroom")"
    else
        echo "  $1: .so $(human "$2") — GAGAL: .so saja sudah melebihi anggaran sebesar $(human $((-headroom)))"
    fi
}
scenario "Kedua ABI, mentah (konfigurasi saat ini)" "$both_raw"
[ "$arm64_stripped" -gt 0 ] && [ "$armv7_stripped" -gt 0 ] && \
    scenario "Kedua ABI, setelah strip" $((arm64_stripped + armv7_stripped))
[ "$arm64" -gt 0 ] && scenario "arm64 saja, mentah" "$arm64"
[ "$arm64_stripped" -gt 0 ] && scenario "arm64 saja, setelah strip" "$arm64_stripped"
[ "$armv7_stripped" -gt 0 ] && scenario "armeabi-v7a saja, setelah strip" "$armv7_stripped"
echo "  Catatan: dex BELUM TERVERIFIKASI (butuh build Gradle yang lolos)."
echo "  Skenario 'sisa anggaran >= 0' baru LOLOS bila dex+res+manifest+overhead muat di sisa itu."

echo
echo "--- yang TIDAK terukur di VM ini ---"
echo "SKIP: ukuran dex (tidak ada APK; Gradle diblokir)"
echo "SKIP: cold start < 2 dtk (butuh emulator/perangkat)"
echo "SKIP: RAM < 100 MB saat memutar (butuh emulator/perangkat)"
echo "SKIP: ukuran APK final (tidak ada APK)"
[ "$fail" -eq 0 ] && echo "HASIL: semua yang terukur LOLOS" || echo "HASIL: ada yang GAGAL / tidak terukur (lihat FAIL/SKIP/PERINGATAN di atas)"
exit "$fail"
