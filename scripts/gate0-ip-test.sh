#!/usr/bin/env bash
# Gate 0 — tes IP VPS terhadap Innertube (YouTube Music) + lrclib.
# Dijalankan DI VPS Boxd (bukan di VM ini). Tidak butuh API key:
# LocalClient (core/src/local.rs) memanggil Innertube tanpa ?key=.
# Hasil: ringkasan PASS/FAIL per tes + file gate0-result.txt di direktori ini.
# Cara pakai: bash gate0-ip-test.sh
#   lalu kirim isi gate0-result.txt ke Muse.
set -u
OUT="gate0-result.txt"
{
echo "Gate 0 — $(date -u '+%Y-%m-%d %H:%M UTC')"
echo "IP VPS: $(curl -s -m 10 https://ifconfig.me || echo '?')"
echo ""
} | tee "$OUT"

# 1. Browse (home) — WEB_REMIX, Chrome UA (sama seperti LocalClient::browse_home)
echo "=== 1. browse (home) ===" | tee -a "$OUT"
BROWSE_JSON=$(curl -s -m 20 -X POST "https://music.youtube.com/youtubei/v1/browse" \
  -H "Content-Type: application/json" \
  -H "User-Agent: Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36" \
  -H "Origin: https://music.youtube.com" \
  -d '{"context":{"client":{"clientName":"WEB_REMIX","clientVersion":"1.20261117.06.00"}},"browseId":"FEmusic_home"}')
echo "$BROWSE_JSON" | python3 -c "
import json,sys
try:
    d=json.load(sys.stdin)
except Exception as e:
    print('BROWSE: FAIL (bukan JSON:', e, ')'); sys.exit(0)
err=(d.get('error') or {})
if err:
    print('BROWSE: FAIL', 'code:', err.get('code'), '| message:', (err.get('message') or '')[:200])
elif 'contents' in d:
    print('BROWSE: PASS (contents diterima)')
else:
    print('BROWSE: MERAGUKAN (JSON tanpa contents/error) — keys:', sorted(d.keys())[:8])
" | tee -a "$OUT"

# 2. Player (audio) — iOS, videoId BLQPNaBklGA "Negoro Angin"
echo "=== 2. player (audio) ===" | tee -a "$OUT"
PLAYER_JSON=$(curl -s -m 20 -X POST "https://music.youtube.com/youtubei/v1/player" \
  -H "Content-Type: application/json" \
  -H "User-Agent: Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1" \
  -d '{"context":{"client":{"clientName":"IOS","clientVersion":"21.03.38","deviceModel":"iPhone16,2"}},"videoId":"BLQPNaBklGA"}')
echo "$PLAYER_JSON" | python3 -c "
import json,sys
try:
    d=json.load(sys.stdin)
except Exception as e:
    print('PLAYER: FAIL (bukan JSON:', e, ')'); sys.exit(0)
ps=d.get('playabilityStatus') or {}
status=ps.get('status'); reason=ps.get('reason') or ''
fmts=(d.get('streamingData') or {}).get('adaptiveFormats') or []
aud=[f for f in fmts if (f.get('mimeType') or '').startswith('audio/')]
if status=='OK' and aud:
    print(f'PLAYER: PASS (status OK, {len(aud)} format audio, terbaik itag {aud[0].get(\"itag\")})')
else:
    print('PLAYER: FAIL', '| status:', status, '| reason:', reason[:200], '| format audio:', len(aud))
" | tee -a "$OUT"

# 3. lrclib (lirik)
echo "=== 3. lrclib ===" | tee -a "$OUT"
LRC_JSON=$(curl -s -m 20 "https://lrclib.net/api/get?artist_name=Denny%20Caknan&track_name=Negoro%20Angin")
echo "$LRC_JSON" | python3 -c "
import json,sys
try:
    d=json.load(sys.stdin)
except Exception as e:
    print('LRCLIB: FAIL (bukan JSON:', e, ')'); sys.exit(0)
if d.get('syncedLyrics') or d.get('plainLyrics'):
    n=len(d.get('syncedLyrics') or d.get('plainLyrics') or '')
    print(f'LRCLIB: PASS (lirik ditemukan, {n} karakter)')
else:
    print('LRCLIB: FAIL/GAGAL', '| isi:', str(d)[:200])
" | tee -a "$OUT"

echo "" | tee -a "$OUT"
echo "Selesai. Kirim isi $OUT ke Muse." | tee -a "$OUT"
