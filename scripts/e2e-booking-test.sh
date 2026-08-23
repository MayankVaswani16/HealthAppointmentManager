#!/usr/bin/env bash
# End-to-end walk through the booking flow against a running instance.
#   bash scripts/e2e-booking-test.sh
set -uo pipefail

BASE="${BASE:-http://localhost:8080}"
PASS=0
FAIL=0

# Seeded logins depend on CLINIC_SEED_EMAIL_BASE, so they are read from the server
# rather than hard-coded here. Falls back to the @clinic.local defaults if the
# demo-accounts endpoint is absent (seeding switched off).
# Test recipients are routed into the same inbox as the seeded accounts when a
# real relay is configured. Sending to @example.com through a live SMTP provider
# generates hard bounces, and a bounce rate is what gets a free sending account
# suspended. Falls back to @example.com when no base is in use.
test_address() { # test_address <local-part-prefix>
  local admin local_part domain
  admin=$(demo_email Admin "")
  case "$admin" in
    *+*@*) local_part="${admin%%+*}"; domain="${admin#*@}";
           echo "${local_part}+$1@${domain}" ;;
    *)     echo "$1@example.com" ;;
  esac
}

demo_email() { # demo_email <Admin|Doctor> <fallback>
  local found
  found=$(curl -s --max-time 60 "$BASE/api/v1/demo-accounts" | node -e "
let d='';process.stdin.on('data',c=>d+=c).on('end',()=>{try{
  const o=JSON.parse(d);const a=(o.accounts||[]).find(x=>x.label==='$1');
  console.log(a?a.email:'')}catch(e){console.log('')}})" 2>/dev/null)
  [ -n "$found" ] && echo "$found" || echo "$2"
}


jsonf() { node -e "let d='';process.stdin.on('data',c=>d+=c).on('end',()=>{try{const o=JSON.parse(d);const p='$1'.split('.');let v=o;for(const k of p)v=v?.[k];console.log(v??'')}catch(e){console.log('')}})"; }

check() { # check <label> <actual> <expected>
  if [ "$2" = "$3" ]; then echo "  PASS  $1 ($2)"; PASS=$((PASS+1));
  else echo "  FAIL  $1 (got $2, expected $3)"; FAIL=$((FAIL+1)); fi
}

echo "=== 1. admin signs in ==="
ADMIN_TOK=$(curl -s --max-time 60 -X POST "$BASE/api/v1/auth/login" -H "Content-Type: application/json" \
  -d "{\"email\":\"$(demo_email Admin admin@clinic.local)\",\"password\":\"Passw0rd!23\"}" | jsonf accessToken)
[ -n "$ADMIN_TOK" ] && { echo "  PASS  admin token issued"; PASS=$((PASS+1)); } \
                    || { echo "  FAIL  no admin token"; FAIL=$((FAIL+1)); }

echo "=== 2. doctor directory (public, no token) ==="
DOCS=$(curl -s --max-time 60 "$BASE/api/v1/doctors")
DOC_ID=$(echo "$DOCS" | jsonf content.0.id)
DOC_COUNT=$(echo "$DOCS" | jsonf totalElements)
# Seeded data is three doctors, but an admin may have added more — assert the
# directory is populated rather than pinning a count that drifts.
if [ "${DOC_COUNT:-0}" -ge 3 ]; then
  echo "  PASS  doctor directory populated ($DOC_COUNT)"; PASS=$((PASS+1))
else
  echo "  FAIL  expected at least 3 doctors, got '$DOC_COUNT'"; FAIL=$((FAIL+1))
fi

echo "=== 3. availability for $DOC_ID ==="
AVAIL=$(curl -s --max-time 60 "$BASE/api/v1/availability/$DOC_ID")
SLOT=$(echo "$AVAIL" | node -e "
let d='';process.stdin.on('data',c=>d+=c).on('end',()=>{
  const o=JSON.parse(d);
  for (const day of o.days||[]) {
    const free=(day.slots||[]).find(s=>s.available);
    if (free) { console.log(free.startsAt); return; }
  }
  console.log('');
})")
[ -n "$SLOT" ] && { echo "  PASS  found bookable slot $SLOT"; PASS=$((PASS+1)); } \
              || { echo "  FAIL  no bookable slot"; FAIL=$((FAIL+1)); }

echo "=== 4. patient registers ==="
STAMP=$(date +%s)
PAT_TOK=$(curl -s --max-time 60 -X POST "$BASE/api/v1/auth/register" -H "Content-Type: application/json" \
  -d "{\"email\":\"$(test_address e2e.patient.$STAMP)\",\"password\":\"Passw0rd!23\",\"fullName\":\"E2E Patient\"}" \
  | jsonf accessToken)
[ -n "$PAT_TOK" ] && { echo "  PASS  patient registered"; PASS=$((PASS+1)); } \
                  || { echo "  FAIL  registration failed"; FAIL=$((FAIL+1)); }

echo "=== 5. hold the slot ==="
HOLD=$(curl -s --max-time 60 -X POST "$BASE/api/v1/appointments/hold" \
  -H "Authorization: Bearer $PAT_TOK" -H "Content-Type: application/json" \
  -d "{\"doctorId\":\"$DOC_ID\",\"startsAt\":\"$SLOT\"}")
APPT_ID=$(echo "$HOLD" | jsonf appointmentId)
[ -n "$APPT_ID" ] && { echo "  PASS  slot held, appointment $APPT_ID"; PASS=$((PASS+1)); } \
                  || { echo "  FAIL  hold failed: $HOLD"; FAIL=$((FAIL+1)); }

echo "=== 6. slot now shows as unavailable ==="
STILL_FREE=$(curl -s --max-time 60 "$BASE/api/v1/availability/$DOC_ID" | node -e "
let d='';process.stdin.on('data',c=>d+=c).on('end',()=>{
  const o=JSON.parse(d);
  for (const day of o.days||[])
    for (const s of day.slots||[])
      if (s.startsAt==='$SLOT') { console.log(String(s.available)); return; }
  console.log('missing');
})")
check "held slot no longer bookable" "$STILL_FREE" "false"

echo "=== 7. a second patient cannot take the held slot ==="
PAT2_TOK=$(curl -s --max-time 60 -X POST "$BASE/api/v1/auth/register" -H "Content-Type: application/json" \
  -d "{\"email\":\"$(test_address e2e.rival.$STAMP)\",\"password\":\"Passw0rd!23\",\"fullName\":\"Rival Patient\"}" \
  | jsonf accessToken)
RIVAL_CODE=$(curl -s --max-time 60 -o /dev/null -w "%{http_code}" -X POST "$BASE/api/v1/appointments/hold" \
  -H "Authorization: Bearer $PAT2_TOK" -H "Content-Type: application/json" \
  -d "{\"doctorId\":\"$DOC_ID\",\"startsAt\":\"$SLOT\"}")
check "rival hold rejected" "$RIVAL_CODE" "409"

echo "=== 8. confirm with the symptom form ==="
CONFIRM=$(curl -s --max-time 60 -X POST "$BASE/api/v1/appointments/$APPT_ID/confirm" \
  -H "Authorization: Bearer $PAT_TOK" -H "Content-Type: application/json" \
  -d '{"reasonForVisit":"Chest discomfort on exertion","symptoms":{"description":"Tightness in the chest when climbing stairs for the past two weeks, eases with rest. Some breathlessness.","durationDays":14,"severity":"MODERATE","existingConditions":"Hypertension","currentMedications":"Amlodipine 5mg","allergies":"None known"}}')
STATUS=$(echo "$CONFIRM" | jsonf status)
check "appointment confirmed" "$STATUS" "CONFIRMED"

echo "=== 9. appears in the patient history ==="
MINE=$(curl -s --max-time 60 "$BASE/api/v1/appointments/mine" -H "Authorization: Bearer $PAT_TOK" | jsonf totalElements)
check "one appointment in history" "$MINE" "1"

echo "=== 10. booking in the past is rejected ==="
PAST_CODE=$(curl -s --max-time 60 -o /dev/null -w "%{http_code}" -X POST "$BASE/api/v1/appointments/hold" \
  -H "Authorization: Bearer $PAT2_TOK" -H "Content-Type: application/json" \
  -d "{\"doctorId\":\"$DOC_ID\",\"startsAt\":\"2020-01-01T10:00:00Z\"}")
check "past booking rejected" "$PAST_CODE" "400"

echo "=== 11. off-grid start time is rejected ==="
OFFGRID=$(echo "$SLOT" | node -e "let d='';process.stdin.on('data',c=>d+=c).on('end',()=>{const t=new Date(d.trim());t.setMinutes(t.getMinutes()+7);console.log(t.toISOString())})")
OFF_CODE=$(curl -s --max-time 60 -o /dev/null -w "%{http_code}" -X POST "$BASE/api/v1/appointments/hold" \
  -H "Authorization: Bearer $PAT2_TOK" -H "Content-Type: application/json" \
  -d "{\"doctorId\":\"$DOC_ID\",\"startsAt\":\"$OFFGRID\"}")
check "off-grid slot rejected" "$OFF_CODE" "400"

echo "=== 12. cancelling frees the slot again ==="
curl -s --max-time 60 -o /dev/null -X POST "$BASE/api/v1/appointments/$APPT_ID/cancel" \
  -H "Authorization: Bearer $PAT_TOK" -H "Content-Type: application/json" -d '{"note":"Test cleanup"}'
FREED=$(curl -s --max-time 60 "$BASE/api/v1/availability/$DOC_ID" | node -e "
let d='';process.stdin.on('data',c=>d+=c).on('end',()=>{
  const o=JSON.parse(d);
  for (const day of o.days||[])
    for (const s of day.slots||[])
      if (s.startsAt==='$SLOT') { console.log(String(s.available)); return; }
  console.log('missing');
})")
check "cancelled slot bookable again" "$FREED" "true"

echo
echo "======================================"
echo "  PASSED: $PASS    FAILED: $FAIL"
echo "======================================"
[ "$FAIL" -eq 0 ]