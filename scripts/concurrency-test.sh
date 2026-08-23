#!/usr/bin/env bash
# Fires N simultaneous hold requests at a single slot and asserts that exactly
# one wins. This is the practical proof behind the double-booking claim.
#
#   bash scripts/concurrency-test.sh [N]
set -uo pipefail

BASE="${BASE:-http://localhost:8080}"
N="${1:-50}"
TMPDIR_LOCAL="$(mktemp -d)"
trap 'rm -rf "$TMPDIR_LOCAL"' EXIT

jsonf() { node -e "let d='';process.stdin.on('data',c=>d+=c).on('end',()=>{try{const o=JSON.parse(d);const p='$1'.split('.');let v=o;for(const k of p)v=v?.[k];console.log(v??'')}catch(e){console.log('')}})"; }

echo "Preparing $N patient accounts..."
STAMP=$(date +%s)
DOC_ID=$(curl -s --max-time 60 "$BASE/api/v1/doctors" | jsonf content.0.id)

# Pick a slot far enough out that the seeded working hours definitely cover it.
SLOT=$(curl -s --max-time 60 "$BASE/api/v1/availability/$DOC_ID" | node -e "
let d='';process.stdin.on('data',c=>d+=c).on('end',()=>{
  const o=JSON.parse(d);
  const free=[];
  for (const day of o.days||[]) for (const s of day.slots||[]) if (s.available) free.push(s.startsAt);
  console.log(free[free.length-1] || '');
})")

if [ -z "$SLOT" ] || [ -z "$DOC_ID" ]; then
  echo "Could not find a doctor with a free slot. Is the app seeded and running?"
  exit 1
fi
echo "Target: doctor $DOC_ID at $SLOT"

# Register everyone up front so the timed section contains only the contended call.
for i in $(seq 1 "$N"); do
  curl -s --max-time 60 -X POST "$BASE/api/v1/auth/register" -H "Content-Type: application/json" \
    -d "{\"email\":\"race.$STAMP.$i@example.com\",\"password\":\"Passw0rd!23\",\"fullName\":\"Racer $i\"}" \
    | jsonf accessToken > "$TMPDIR_LOCAL/tok.$i" &
done
wait
echo "Accounts ready. Firing $N simultaneous holds..."

# All N requests are launched before any is awaited, so they genuinely contend.
for i in $(seq 1 "$N"); do
  (
    TOK=$(cat "$TMPDIR_LOCAL/tok.$i")
    curl -s --max-time 60 -o /dev/null -w "%{http_code}\n" -X POST "$BASE/api/v1/appointments/hold" \
      -H "Authorization: Bearer $TOK" -H "Content-Type: application/json" \
      -d "{\"doctorId\":\"$DOC_ID\",\"startsAt\":\"$SLOT\"}" > "$TMPDIR_LOCAL/code.$i"
  ) &
done
wait

WON=$(cat "$TMPDIR_LOCAL"/code.* | grep -c "^201$" || true)
LOST=$(cat "$TMPDIR_LOCAL"/code.* | grep -c "^409$" || true)
OTHER=$(cat "$TMPDIR_LOCAL"/code.* | grep -vcE "^(201|409)$" || true)

echo
echo "======================================"
echo "  requests : $N"
echo "  201 won  : $WON"
echo "  409 lost : $LOST"
echo "  other    : $OTHER"
echo "======================================"

if [ "$WON" -eq 1 ] && [ "$OTHER" -eq 0 ]; then
  echo "PASS - exactly one booking succeeded, every loser got a clean 409"
  exit 0
fi
echo "FAIL - expected exactly one 201 and no unexpected status codes"
echo "Status codes seen:"; cat "$TMPDIR_LOCAL"/code.* | sort | uniq -c
exit 1
