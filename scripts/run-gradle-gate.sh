#!/usr/bin/env bash
# Gate Gradle: tes Kotlin + build APK debug + ukur APK.
# JALANKAN HANYA SETELAH Malik menyetujui Gradle (perintah ini memicu
# kartu approval). Log ditulis ke docs/GRADLE-GATE-LOG.md (di-append).
# Keluar bukan-nol bila ada langkah gagal; JANGAN lanjut ke langkah berikut.
set -u
cd "$(dirname "$0")/.." || exit 1

export JAVA_HOME="${JAVA_HOME:-$HOME/jdk17}"
# Repo ini TIDAK punya wrapper gradlew — pakai biner Gradle langsung.
GRADLE_BIN="${GRADLE_BIN:-$HOME/gradle-8.9/bin/gradle}"
export PATH="$JAVA_HOME/bin:$(dirname "$GRADLE_BIN"):$PATH"
# Proxy + truststore untuk Gradle (JVM tidak membaca env http_proxy):
# host/port/user/pass diturunkan saat jalan dari $https_proxy — TIDAK pernah
# ditulis ke file. Truststore ~/.gradle/cacerts-sys = JDK cacerts + Hatch CA.
_proxy="${https_proxy:-$http_proxy}"
_proxy="${_proxy#http://}"; _proxy="${_proxy#https://}"
_proxy_up="${_proxy%%@*}"; _proxy_hp="${_proxy#*@}"
_proxy_host="${_proxy_hp%%:*}"; _proxy_port="${_proxy_hp##*:}"
_proxy_user="${_proxy_up%%:*}"; _proxy_pass="${_proxy_up#*:}"
export GRADLE_OPTS="${GRADLE_OPTS:-} -Djavax.net.ssl.trustStore=$HOME/.gradle/cacerts-sys -Djavax.net.ssl.trustStorePassword=changeit -Dhttp.proxyHost=$_proxy_host -Dhttp.proxyPort=$_proxy_port -Dhttp.proxyUser=$_proxy_user -Dhttp.proxyPassword=$_proxy_pass -Dhttps.proxyHost=$_proxy_host -Dhttps.proxyPort=$_proxy_port -Dhttps.proxyUser=$_proxy_user -Dhttps.proxyPassword=$_proxy_pass -Dhttp.nonProxyHosts=localhost|127.0.0.1"

LOG="docs/GRADLE-GATE-LOG.md"
{
    echo "## Gate Gradle — $(date -u +%Y-%m-%dT%H:%M:%SZ)"
    echo
    echo "### 1. Tes unit Kotlin"
    if "$GRADLE_BIN" --no-daemon :app:testDebugUnitTest; then
        echo "HASIL TES: LOLOS"
    else
        echo "HASIL TES: GAGAL (exit $?) — berhenti, jangan lanjut build."
        exit 1
    fi
    echo
    echo "### 2. Build APK debug"
    if "$GRADLE_BIN" --no-daemon :app:assembleDebug; then
        echo "HASIL BUILD: LOLOS"
    else
        echo "HASIL BUILD: GAGAL (exit $?) — berhenti, jangan lanjut ukur."
        exit 1
    fi
    echo
    echo "### 3. Ukur APK"
    APK=$(find app/build/outputs/apk/debug -name '*.apk' | head -n 1)
    echo "APK: $APK"
    ./scripts/measure-apk.sh "$APK" || echo "UKUR: gagal/skrip belum siap"
} 2>&1 | tee -a "$LOG"
