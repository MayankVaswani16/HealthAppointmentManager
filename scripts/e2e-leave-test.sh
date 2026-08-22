#!/usr/bin/env bash
# Doctor marks themselves on leave; the day's patients are cancelled and emailed.
#   bash scripts/e2e-leave-test.sh
set -uo pipefail

BASE="${BASE:-http://localhost:8080}"
PASS=0
FAIL=0

jf() { node -e "let d='';process.stdin.on('data',c=>d+=c).on('end',()=>{try{const o=JSON.parse(d);const p='$1'.split('.');let v=o;for(const k of p)v=v?.[k];console.log(v??'')}catch(e){console.log('')}})"; }

check() { # check <label> <actual> <expected>
  if [ "$2" = "$3" ]; then echo "  PASS  $1 ($2)"; PASS=$((PASS+1));
  else echo "  FAIL  $1 (got '$2', expected '$3')"; FAIL=$((FAIL+1)); fi
}

# Seeded logins depend on CLINIC_SEED_EMAIL_BASE, so read them from the server.
demo_email() { # demo_email <Admin|Doctor> <fallback>
  local found
  found=$(curl -s "$BASE/api/v1/demo-accounts" | node -e "
let d='';process.stdin.on('data',c=>d+=c).on('end',()=>{try{
  const o=JSON.parse(d);const a=(o.accounts||[]).find(x=>x.label==='$1');
  console.log(a?a.email:'')}catch(e){console.log('')}})" 2>/dev/null)
  [ -n "$found" ] && echo "$found" || echo "$2"
}

# Route test recipients into the same inbox as the seeded accounts, so a live
# relay is never asked to deliver to a domain that will hard-bounce.
test_address() { # test_address <local-part-prefix>
  local admin local_part domain
  admin=$(demo_email Admin "")
  case "$admin" in
    *+*@*) local_part="${admin%%+*}"; domain="${admin#*@}"; echo "${local_part}+$1@${domain}" ;;
    *)     echo "$1@example.com" ;;
  esac
}

DOCTOR_EMAIL=$(demo_email Doctor dr.mehta@clinic.local)
STAMP=$(date +%s)

echo "=== 1. doctor signs in ==="
DOC_TOK=$(curl -s -X POST "$BASE/api/v1/auth/login" -H "Content-Type: application/json" \
  -d "{\"email\":\"$DOCTOR_EMAIL\",\"password\":\"Passw0rd!23\"}" | jf accessToken)
[ -n "$DOC_TOK" ] && { echo "  PASS  signed in as $DOCTOR_EMAIL"; PASS=$((PASS+1)); } \
                  || { echo "  FAIL  doctor login failed"; FAIL=$((FAIL+1)); }

# The doctor's own profile id, so we can book against the right person.
DOC_ID=$(curl -s "$BASE/api/v1/doctors" | node -e "
let d='';process.stdin.on('data',c=>d+=c).on('end',()=>{const o=JSON.parse(d);
const m=(o.content||[]).find(x=>x.fullName==='Dr Anita Mehta');console.log(m?m.id:'')})")

echo "=== 2. find a bookable slot on a day with no leave yet ==="
SLOT=$(curl -s "$BASE/api/v1/availability/$DOC_ID" | node -e "
let d='';process.stdin.on('data',c=>d+=c).on('end',()=>{const o=JSON.parse(d);
for (const day of o.days||[]) {
  const free=(day.slots||[]).find(s=>s.available);
  if (free) { console.log(free.startsAt); return; }
}
console.log('')})")
LEAVE_DATE="${SLOT%%T*}"
[ -n "$SLOT" ] && { echo "  PASS  slot $SLOT (target date $LEAVE_DATE)"; PASS=$((PASS+1)); } \
              || { echo "  FAIL  no bookable slot"; FAIL=$((FAIL+1)); }

echo "=== 3. a patient books it ==="
PATIENT=$(test_address "leave.patient.$STAMP")
PAT_TOK=$(curl -s -X POST "$BASE/api/v1/auth/register" -H "Content-Type: application/json" \
  -d "{\"email\":\"$PATIENT\",\"password\":\"Passw0rd!23\",\"fullName\":\"Leave Test Patient\"}" | jf accessToken)
APPT=$(curl -s -X POST "$BASE/api/v1/appointments/hold" -H "Authorization: Bearer $PAT_TOK" \
  -H "Content-Type: application/json" -d "{\"doctorId\":\"$DOC_ID\",\"startsAt\":\"$SLOT\"}" | jf appointmentId)
STATUS=$(curl -s -X POST "$BASE/api/v1/appointments/$APPT/confirm" -H "Authorization: Bearer $PAT_TOK" \
  -H "Content-Type: application/json" \
  -d '{"reasonForVisit":"Routine review","symptoms":{"description":"Occasional palpitations after coffee, no chest pain.","durationDays":7,"severity":"MILD"}}' | jf status)
check "appointment confirmed" "$STATUS" "CONFIRMED"

echo "=== 4. impact preview counts it before anything is destroyed ==="
IMPACT=$(curl -s "$BASE/api/v1/doctor-portal/leave/impact?date=$LEAVE_DATE" \
  -H "Authorization: Bearer $DOC_TOK" | jf appointmentsToCancel)
check "preview reports one appointment at risk" "$IMPACT" "1"

echo "=== 5. preview changed nothing ==="
STILL=$(curl -s "$BASE/api/v1/appointments/mine" -H "Authorization: Bearer $PAT_TOK" | jf content.0.status)
check "appointment untouched by the preview" "$STILL" "CONFIRMED"

echo "=== 6. a patient cannot mark a doctor on leave ==="
CODE=$(curl -s -o /dev/null -w "%{http_code}" -X POST "$BASE/api/v1/doctor-portal/leave" \
  -H "Authorization: Bearer $PAT_TOK" -H "Content-Type: application/json" \
  -d "{\"date\":\"$LEAVE_DATE\",\"reason\":\"not mine to take\"}")
check "patient blocked from the doctor route" "$CODE" "403"

echo "=== 7. doctor marks the day as leave ==="
RESULT=$(curl -s -X POST "$BASE/api/v1/doctor-portal/leave" \
  -H "Authorization: Bearer $DOC_TOK" -H "Content-Type: application/json" \
  -d "{\"date\":\"$LEAVE_DATE\",\"reason\":\"Attending a conference\"}")
check "one appointment cancelled" "$(echo "$RESULT" | jf cancelledAppointments)" "1"
check "the affected patient is named" "$(echo "$RESULT" | jf notifiedPatients.0)" "$PATIENT"

echo "=== 8. the appointment is actually cancelled ==="
NOW=$(curl -s "$BASE/api/v1/appointments/mine" -H "Authorization: Bearer $PAT_TOK" | jf content.0.status)
check "patient sees it cancelled" "$NOW" "CANCELLED"

echo "=== 9. the day is no longer bookable ==="
FREE=$(curl -s "$BASE/api/v1/availability/$DOC_ID" | node -e "
let d='';process.stdin.on('data',c=>d+=c).on('end',()=>{const o=JSON.parse(d);
const day=(o.days||[]).find(x=>x.date==='$LEAVE_DATE');
if(!day){console.log('absent');return}
console.log(String((day.slots||[]).some(s=>s.available)))})")
if [ "$FREE" = "false" ] || [ "$FREE" = "absent" ]; then
  echo "  PASS  no bookable slots remain on $LEAVE_DATE ($FREE)"; PASS=$((PASS+1))
else
  echo "  FAIL  slots still bookable on a leave day ($FREE)"; FAIL=$((FAIL+1))
fi

echo "=== 10. the same slot cannot be re-booked ==="
PAT2=$(curl -s -X POST "$BASE/api/v1/auth/register" -H "Content-Type: application/json" \
  -d "{\"email\":\"$(test_address "leave.rival.$STAMP")\",\"password\":\"Passw0rd!23\",\"fullName\":\"Rival\"}" | jf accessToken)
CODE=$(curl -s -o /dev/null -w "%{http_code}" -X POST "$BASE/api/v1/appointments/hold" \
  -H "Authorization: Bearer $PAT2" -H "Content-Type: application/json" \
  -d "{\"doctorId\":\"$DOC_ID\",\"startsAt\":\"$SLOT\"}")
check "booking onto a leave day rejected" "$CODE" "400"

echo "=== 11. the leave shows on the doctor's own list ==="
LISTED=$(curl -s "$BASE/api/v1/doctor-portal/leave?from=$LEAVE_DATE&to=$LEAVE_DATE" \
  -H "Authorization: Bearer $DOC_TOK" | jf 0.reason)
check "reason round-trips" "$LISTED" "Attending a conference"

echo "=== 12. marking the same date twice is refused ==="
CODE=$(curl -s -o /dev/null -w "%{http_code}" -X POST "$BASE/api/v1/doctor-portal/leave" \
  -H "Authorization: Bearer $DOC_TOK" -H "Content-Type: application/json" \
  -d "{\"date\":\"$LEAVE_DATE\"}")
check "duplicate leave rejected" "$CODE" "400"

echo "=== 13. leave in the past is refused ==="
CODE=$(curl -s -o /dev/null -w "%{http_code}" -X POST "$BASE/api/v1/doctor-portal/leave" \
  -H "Authorization: Bearer $DOC_TOK" -H "Content-Type: application/json" \
  -d '{"date":"2020-01-01"}')
check "past-dated leave rejected" "$CODE" "400"

echo
echo "======================================"
echo "  PASSED: $PASS    FAILED: $FAIL"
echo "======================================"
echo "Cancellation email queued to: $PATIENT"
[ "$FAIL" -eq 0 ]
