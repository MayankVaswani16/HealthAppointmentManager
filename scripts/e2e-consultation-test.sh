#!/usr/bin/env bash
# Walks the full post-visit flow: book, confirm, record notes and prescriptions,
# then check the AI summary, the medication reminders and the patient view.
#
#   bash scripts/e2e-consultation-test.sh
set -uo pipefail

BASE="${BASE:-http://localhost:8080}"
PASS=0; FAIL=0; STAMP=$(date +%s)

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


jf() { node -e "let d='';process.stdin.on('data',c=>d+=c).on('end',()=>{try{const o=JSON.parse(d);const p='$1'.split('.');let v=o;for(const k of p)v=v?.[k];console.log(typeof v==='object'?JSON.stringify(v):(v??''))}catch(e){console.log('')}})"; }
check() { if [ "$2" = "$3" ]; then echo "  PASS  $1"; PASS=$((PASS+1)); else echo "  FAIL  $1 (got '$2', expected '$3')"; FAIL=$((FAIL+1)); fi; }
ok() { if [ -n "$2" ]; then echo "  PASS  $1"; PASS=$((PASS+1)); else echo "  FAIL  $1"; FAIL=$((FAIL+1)); fi; }

echo "=== setup: booked and confirmed appointment ==="
DOC_ID=$(curl -s --max-time 60 "$BASE/api/v1/doctors" | jf content.0.id)
SLOT=$(curl -s --max-time 60 "$BASE/api/v1/availability/$DOC_ID" | node -e "let d='';process.stdin.on('data',c=>d+=c).on('end',()=>{const o=JSON.parse(d);for(const day of o.days||[]){const f=(day.slots||[]).find(s=>s.available);if(f){console.log(f.startsAt);return;}}console.log('')})")
PAT=$(curl -s --max-time 60 -X POST "$BASE/api/v1/auth/register" -H "Content-Type: application/json" \
  -d "{\"email\":\"$(test_address consult.$STAMP)\",\"password\":\"Passw0rd!23\",\"fullName\":\"Ravi Kumar\"}" | jf accessToken)
APPT=$(curl -s --max-time 60 -X POST "$BASE/api/v1/appointments/hold" -H "Authorization: Bearer $PAT" \
  -H "Content-Type: application/json" -d "{\"doctorId\":\"$DOC_ID\",\"startsAt\":\"$SLOT\"}" | jf appointmentId)
curl -s --max-time 60 -o /dev/null -X POST "$BASE/api/v1/appointments/$APPT/confirm" -H "Authorization: Bearer $PAT" \
  -H "Content-Type: application/json" \
  -d '{"reasonForVisit":"Sore throat and fever","symptoms":{"description":"Sore throat and fever for three days, painful to swallow.","durationDays":3,"severity":"MODERATE"}}'
DOC=$(curl -s --max-time 60 -X POST "$BASE/api/v1/auth/login" -H "Content-Type: application/json" \
  -d "{\"email\":\"$(demo_email Doctor dr.mehta@clinic.local)\",\"password\":\"Passw0rd!23\"}" | jf accessToken)
ok "appointment prepared" "$APPT"

echo
echo "=== 1. doctor records notes and two prescriptions ==="
REC=$(curl -s --max-time 60 -X POST "$BASE/api/v1/doctor-portal/appointments/$APPT/consultation" \
  -H "Authorization: Bearer $DOC" -H "Content-Type: application/json" \
  -d '{"clinicalNotes":"Pharyngitis with tonsillar exudate and cervical lymphadenopathy. Afebrile on examination. Rapid strep positive. Commenced on amoxicillin. Advised rest, fluids and analgesia. Return if symptoms persist beyond 5 days or if breathing becomes difficult.","diagnosis":"Streptococcal pharyngitis","followUpDate":"2026-09-05","prescriptions":[{"medicationName":"Amoxicillin","dosage":"500mg","frequency":"THRICE_DAILY","durationDays":5,"instructions":"Take with food. Complete the full course."},{"medicationName":"Paracetamol","dosage":"500mg","frequency":"AS_NEEDED","durationDays":5,"instructions":"For pain or fever, maximum 4 doses a day."}]}')
check "consultation recorded"     "$(echo "$REC" | jf diagnosis)" "Streptococcal pharyngitis"
check "two prescriptions stored"  "$(echo "$REC" | node -e "let d='';process.stdin.on('data',c=>d+=c).on('end',()=>console.log(JSON.parse(d).prescriptions.length))")" "2"

echo
echo "=== 2. reminders expanded from frequency ==="
# Amoxicillin THRICE_DAILY x 5 days = up to 15 doses, minus any already past today.
REM=$(echo "$REC" | jf remindersScheduled)
echo "  reminders scheduled: $REM  (amoxicillin 3x daily for 5 days; past doses today are skipped)"
if [ "$REM" -ge 12 ] && [ "$REM" -le 15 ]; then echo "  PASS  reminder count in expected range"; PASS=$((PASS+1));
else echo "  FAIL  reminder count $REM outside 12-15"; FAIL=$((FAIL+1)); fi
echo "  (paracetamol is AS_NEEDED, so it correctly generates none)"

echo
echo "=== 3. appointment closed by recording notes ==="
STATUS=$(curl -s --max-time 60 "$BASE/api/v1/appointments/mine" -H "Authorization: Bearer $PAT" | jf content.0.status)
check "appointment is COMPLETED" "$STATUS" "COMPLETED"

echo
echo "=== 4. duplicate submission rejected ==="
DUP=$(curl -s --max-time 60 -o /dev/null -w "%{http_code}" -X POST "$BASE/api/v1/doctor-portal/appointments/$APPT/consultation" \
  -H "Authorization: Bearer $DOC" -H "Content-Type: application/json" \
  -d '{"clinicalNotes":"duplicate attempt"}')
check "second submission rejected" "$DUP" "400"

echo
echo "=== 5. AI post-visit summary reaches the patient ==="
SUM=""
for i in $(seq 1 25); do
  SUM=$(curl -s --max-time 60 "$BASE/api/v1/appointments/$APPT/summary" -H "Authorization: Bearer $PAT")
  [ "$(echo "$SUM" | jf summaryAvailable)" = "true" ] && break
  [ "$(echo "$SUM" | jf isFallback)" = "true" ] && break
  sleep 1
done
check "summary generated (not fallback)" "$(echo "$SUM" | jf summaryAvailable)" "true"
ok   "patient-friendly text present"     "$(echo "$SUM" | jf summaryText)"
ok   "medication schedule present"       "$(echo "$SUM" | jf medicationSchedule)"

echo
echo "=== 6. patient cannot read another patient's summary ==="
OTHER=$(curl -s --max-time 60 -X POST "$BASE/api/v1/auth/register" -H "Content-Type: application/json" \
  -d "{\"email\":\"$(test_address nosy.$STAMP)\",\"password\":\"Passw0rd!23\",\"fullName\":\"Nosy Person\"}" | jf accessToken)
FORBIDDEN=$(curl -s --max-time 60 -o /dev/null -w "%{http_code}" "$BASE/api/v1/appointments/$APPT/summary" -H "Authorization: Bearer $OTHER")
check "other patient gets 403" "$FORBIDDEN" "403"

echo
echo "--- generated patient summary ---"
echo "$SUM" | node -e "
let d='';process.stdin.on('data',c=>d+=c).on('end',()=>{const o=JSON.parse(d);
console.log('  summaryText        :', (o.summaryText||'').slice(0,300));
console.log('  medicationSchedule :', (o.medicationSchedule||'').slice(0,300));
console.log('  followUpSteps      :'); (o.followUpSteps||[]).forEach((s,i)=>console.log('     '+(i+1)+'. '+s));
})"

echo
echo "======================================"
echo "  PASSED: $PASS    FAILED: $FAIL"
echo "======================================"
[ "$FAIL" -eq 0 ]