#!/usr/bin/env bash
# Verifies the LLM degradation contract: with the model unreachable, a booking
# still succeeds and the doctor still receives the patient's own words.
#
#   bash scripts/llm-degradation-test.sh
set -uo pipefail

BASE="${BASE:-http://localhost:8080}"
PASS=0; FAIL=0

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

STAMP=$(date +%s)

jf() { node -e "let d='';process.stdin.on('data',c=>d+=c).on('end',()=>{try{const o=JSON.parse(d);const p='$1'.split('.');let v=o;for(const k of p)v=v?.[k];console.log(typeof v==='object'?JSON.stringify(v):(v??''))}catch(e){console.log('')}})"; }
check() { if [ "$2" = "$3" ]; then echo "  PASS  $1"; PASS=$((PASS+1)); else echo "  FAIL  $1 (got '$2', expected '$3')"; FAIL=$((FAIL+1)); fi; }

# This suite asserts the DEGRADED path, so it is only meaningful when the model is
# unreachable. Rather than fail confusingly against a working provider, detect the
# mode up front and say so.
ADMIN_TOK=$(curl -s --max-time 60 -X POST "$BASE/api/v1/auth/login" -H "Content-Type: application/json"   -d "{\"email\":\"$(demo_email Admin admin@clinic.local)\",\"password\":\"Passw0rd!23\"}" | jf accessToken)
LLM_REACHABLE=$(curl -s --max-time 60 "$BASE/api/v1/admin/diagnostics/llm" -H "Authorization: Bearer $ADMIN_TOK" | jf reachable)

if [ "$LLM_REACHABLE" = "true" ]; then
  echo "SKIPPED - the LLM provider is currently reachable."
  echo
  echo "This suite verifies behaviour when the model is DOWN. To run it, blank"
  echo "CLINIC_OPENAI_API_KEY in backend/.env, restart the backend, and re-run."
  echo "The working-provider path is covered by scripts/e2e-consultation-test.sh."
  exit 0
fi

echo "=== setup: book and confirm with a symptom form ==="
DOC_ID=$(curl -s --max-time 60 "$BASE/api/v1/doctors" | jf content.0.id)
SLOT=$(curl -s --max-time 60 "$BASE/api/v1/availability/$DOC_ID" | node -e "
let d='';process.stdin.on('data',c=>d+=c).on('end',()=>{
  const o=JSON.parse(d);
  for (const day of o.days||[]) { const f=(day.slots||[]).find(s=>s.available); if (f) { console.log(f.startsAt); return; } }
  console.log('');
})")

PAT_TOK=$(curl -s --max-time 60 -X POST "$BASE/api/v1/auth/register" -H "Content-Type: application/json" \
  -d "{\"email\":\"$(test_address llm.test.$STAMP)\",\"password\":\"Passw0rd!23\",\"fullName\":\"LLM Test Patient\"}" | jf accessToken)

APPT=$(curl -s --max-time 60 -X POST "$BASE/api/v1/appointments/hold" -H "Authorization: Bearer $PAT_TOK" \
  -H "Content-Type: application/json" -d "{\"doctorId\":\"$DOC_ID\",\"startsAt\":\"$SLOT\"}" | jf appointmentId)

SYMPTOM_TEXT="Sharp chest pain when walking uphill for the last ten days, settles after a few minutes rest."
CONFIRM_CODE=$(curl -s --max-time 60 -o /tmp/confirm.json -w "%{http_code}" -X POST "$BASE/api/v1/appointments/$APPT/confirm" \
  -H "Authorization: Bearer $PAT_TOK" -H "Content-Type: application/json" \
  -d "{\"reasonForVisit\":\"Chest pain\",\"symptoms\":{\"description\":\"$SYMPTOM_TEXT\",\"durationDays\":10,\"severity\":\"MODERATE\",\"existingConditions\":\"Type 2 diabetes\",\"currentMedications\":\"Metformin\",\"allergies\":\"Penicillin\"}}")

echo
echo "=== 1. booking succeeds even though the model is unavailable ==="
check "confirm returned 200" "$CONFIRM_CODE" "200"
check "appointment is CONFIRMED" "$(cat /tmp/confirm.json | jf status)" "CONFIRMED"

echo
echo "=== 2. summary generated asynchronously (waiting) ==="
DOC_TOK=$(curl -s --max-time 60 -X POST "$BASE/api/v1/auth/login" -H "Content-Type: application/json" \
  -d "{\"email\":\"$(demo_email Doctor dr.mehta@clinic.local)\",\"password\":\"Passw0rd!23\"}" | jf accessToken)

BRIEF=""
for i in $(seq 1 15); do
  BRIEF=$(curl -s --max-time 60 "$BASE/api/v1/doctor-portal/appointments/$APPT/pre-visit" -H "Authorization: Bearer $DOC_TOK")
  GEN=$(echo "$BRIEF" | jf summaryGeneratedAt)
  [ -n "$GEN" ] && break
  sleep 1
done
[ -n "$GEN" ] && { echo "  PASS  summary row written"; PASS=$((PASS+1)); } \
              || { echo "  FAIL  no summary after 15s"; FAIL=$((FAIL+1)); }

echo
echo "=== 3. the degradation is explicit, not silent ==="
check "aiSummaryAvailable is false"  "$(echo "$BRIEF" | jf aiSummaryAvailable)" "false"
check "aiSummaryIsFallback is true"  "$(echo "$BRIEF" | jf aiSummaryIsFallback)" "true"
check "urgencyLevel is null, not guessed" "$(echo "$BRIEF" | jf urgencyLevel)" ""

REASON=$(echo "$BRIEF" | jf aiUnavailableReason)
[ -n "$REASON" ] && { echo "  PASS  failure reason recorded: $REASON"; PASS=$((PASS+1)); } \
                 || { echo "  FAIL  no failure reason stored"; FAIL=$((FAIL+1)); }

echo
echo "=== 4. the doctor still gets the clinical facts ==="
REPORTED=$(echo "$BRIEF" | jf reportedSymptoms)
[ "$REPORTED" = "$SYMPTOM_TEXT" ] && { echo "  PASS  raw symptoms preserved verbatim"; PASS=$((PASS+1)); } \
                                  || { echo "  FAIL  symptoms altered: $REPORTED"; FAIL=$((FAIL+1)); }
check "duration preserved"   "$(echo "$BRIEF" | jf durationDays)" "10"
check "severity preserved"   "$(echo "$BRIEF" | jf reportedSeverity)" "MODERATE"
check "allergies preserved"  "$(echo "$BRIEF" | jf allergies)" "Penicillin"

echo
echo "=== 5. schedule view flags the fallback ==="
SCHED=$(curl -s --max-time 60 "$BASE/api/v1/doctor-portal/schedule?date=$(echo "$SLOT" | cut -dT -f1)" \
  -H "Authorization: Bearer $DOC_TOK")
FLAGGED=$(echo "$SCHED" | node -e "
let d='';process.stdin.on('data',c=>d+=c).on('end',()=>{
  const a=JSON.parse(d); const e=a.find(x=>x.appointmentId==='$APPT');
  console.log(e ? String(e.summaryIsFallback) : 'not-found');
})")
check "schedule row marked as fallback" "$FLAGGED" "true"

echo
echo "======================================"
echo "  PASSED: $PASS    FAILED: $FAIL"
echo "======================================"
[ "$FAIL" -eq 0 ]