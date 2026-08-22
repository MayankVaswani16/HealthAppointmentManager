# LLM Prompts

Both prompts live in
[`PromptTemplates.java`](../backend/src/main/java/com/clinic/appointments/llm/PromptTemplates.java)
and are versioned. The version string is persisted alongside every generated summary,
because in a clinical setting "why did it say that?" has to be answerable months later,
and that means knowing which prompt revision and which model produced a given piece of
text.

Current version: **v1**

---

## Design principles

Four rules govern both prompts.

**Scope is limited explicitly.** Each system prompt opens by stating what the model is
*not*: it summarises, it does not diagnose, it does not prescribe, it does not
recommend treatment. The model is a triage aid for a clinician, not a clinician.

**Invention is forbidden in the strongest terms available.** The single worst failure
mode is a plausible-sounding symptom, dose or instruction that nobody reported or
prescribed. Both prompts say so directly, and the post-visit prompt additionally
receives the prescription as pre-formatted structured text so there is nothing left for
the model to improvise.

**Output shape is enforced by the API, not requested politely.** Both calls use
`response_format: {type: "json_schema", strict: true}` with `additionalProperties:
false` and every field required. The response either matches the schema exactly or the
provider rejects it, which removes an entire category of parsing defensiveness from the
calling code.

**Urgency is defined by clinical action, not by tone.** The triage prompt explicitly
grounds each level in how soon a clinician should review — and warns against reading
patient distress as severity.

---

## Pre-visit triage

Runs asynchronously after a booking is confirmed. Input is the patient's symptom form,
flattened by `SymptomSubmission.toPromptContext()`.

### System prompt

> You are a clinical triage assistant preparing a doctor for an upcoming appointment.
> You summarise what the patient reported. You do not diagnose, you do not prescribe,
> and you do not recommend treatment.
>
> Rules:
> - Use only information the patient actually provided. Never introduce a symptom,
>   duration, medication or condition that is not in the input.
> - If the input is too vague to triage confidently, say so in the chief complaint and
>   set urgency to LOW rather than guessing high.
> - Write for a busy clinician: plain clinical language, no filler, no restating the
>   whole input.
> - Urgency reflects how soon a clinician should review, not how distressed the patient
>   sounds:
>   - **HIGH** — red-flag features such as chest pain with exertion, breathlessness at
>     rest, neurological deficit, severe or worsening bleeding, or symptoms suggesting
>     sepsis.
>   - **MEDIUM** — persistent, worsening, or functionally limiting symptoms that need
>     review but are not emergent.
>   - **LOW** — stable, mild, chronic, routine or administrative.
> - The three questions must be ones the doctor should ask the patient, chosen to close
>   the biggest gaps in the information given. Do not ask anything the patient has
>   already answered.

### Response schema

```json
{
  "type": "object",
  "properties": {
    "urgencyLevel":       { "type": "string", "enum": ["LOW", "MEDIUM", "HIGH"] },
    "chiefComplaint":     { "type": "string" },
    "suggestedQuestions": { "type": "array", "items": { "type": "string" },
                            "minItems": 3, "maxItems": 3 }
  },
  "required": ["urgencyLevel", "chiefComplaint", "suggestedQuestions"],
  "additionalProperties": false
}
```

### Observed output

Patient wrote: *"Throbbing headaches on the right side of my head, about four times a
week for the past month. Usually starts mid-afternoon. Bright light makes it much worse
and I sometimes feel nauseous. Paracetamol barely helps now."*

```
urgencyLevel   : MEDIUM
chiefComplaint : 30-day history of frequent, right-sided throbbing headaches occurring
                 approximately four times per week, associated with photophobia and
                 nausea. Symptoms typically begin in the mid-afternoon and are
                 refractory to paracetamol.
questions      : 1. How long does a typical headache episode last from onset to resolution?
                 2. Do you experience any visual disturbances, aura, or sensory changes
                    prior to or during the headache?
                 3. Have you noticed any other specific triggers or neck pain?
```

Lay language became clinical terminology (*bright light* → photophobia, *barely helps*
→ refractory), urgency is MEDIUM rather than HIGH for a chronic recurrent presentation,
and question 2 targets aura — the primary migraine differential.

---

## Post-visit patient summary

Runs asynchronously after a doctor records a consultation, then goes to the patient by
email and appears in their portal.

### System prompt

> You rewrite a doctor's clinical notes into a summary the patient can understand. You
> are a translator, not a clinician: you convey what the doctor decided, and you never
> add advice of your own.
>
> Rules:
> - Use only what is in the notes and the prescription. Never add a diagnosis, a
>   medication, a dose, or a follow-up step that is not there.
> - Write at roughly a sixth-form reading level. Expand jargon on first use, for example
>   "hypertension (high blood pressure)".
> - Address the patient directly as "you". Be warm and calm; do not alarm, and do not
>   minimise.
> - The medication schedule must restate exactly the drugs, doses and frequencies given.
>   Convert frequency codes into plain English, for example TWICE_DAILY becomes "twice a
>   day, morning and evening".
> - If there is no prescription, say so plainly rather than inventing one.
> - Follow-up steps are concrete actions the patient should take, each one a single
>   short instruction.
> - Never include emergency advice unless the notes contain it.

### Response schema

```json
{
  "type": "object",
  "properties": {
    "patientFriendlyText": { "type": "string" },
    "medicationSchedule":  { "type": "string" },
    "followUpSteps":       { "type": "array", "items": { "type": "string" } }
  },
  "required": ["patientFriendlyText", "medicationSchedule", "followUpSteps"],
  "additionalProperties": false
}
```

### Observed output

From notes reading *"Pharyngitis with tonsillar exudate and cervical lymphadenopathy.
Afebrile on examination. Rapid strep positive..."*:

> You have been diagnosed with streptococcal pharyngitis, which is a bacterial throat
> infection. During your examination, the doctor noted pharyngitis (inflammation of your
> throat), **tonsillar exudate (fluid or white spots on your tonsils)**, and **cervical
> lymphadenopathy (swollen glands in your neck)**...

Every clinical term is expanded inline, and each follow-up step traces back to something
in the notes.

---

## Failure handling

Neither method can throw. Every path returns a result; when the model is unavailable
that result is a deterministic fallback carrying `fallback: true` and the stored reason.

| Layer | Behaviour |
|---|---|
| HTTP timeout | 30s connect/read, so a hung request cannot pin a thread |
| Retry | 5 attempts, 2s → 4s → 8s → 16s. Affordable because generation is async and off the user's critical path |
| Failure classification | Transient (429, 5xx, timeouts) is retried; permanent (bad key, malformed request, schema refusal) fails in milliseconds |
| Circuit breaker | Opens at 50% failure over 10 calls, half-opens after 60s. During an outage calls fail instantly rather than each waiting out a timeout |
| Fallback | Returns usable content, never an error |

**What the fallback contains**

- *Pre-visit*: the patient's raw symptom text, `urgencyLevel: null`, and three generic
  history questions. Urgency is deliberately **not** defaulted to LOW — an unassessed
  patient displayed as low urgency is more dangerous than one displayed as unassessed,
  so the UI renders "Not assessed".
- *Post-visit*: the doctor's own clinical notes verbatim plus the prescription rendered
  from structured data. Less approachable than generated prose, but accurate and
  attributable.

Both are flagged in the UI, and doctors can retry generation from the portal.

## Provider notes

Verified against Google Gemini (`gemini-3.6-flash`) through its OpenAI-compatibility
layer. Three things cost real debugging time and are worth knowing:

- **Thinking tokens count against `max_tokens`.** At 1200 the post-visit summary
  truncated mid-JSON. The default is now 4096.
- **`Content-Type` is not reliably `application/json`.** The client reads the raw body
  and parses it itself rather than letting the HTTP layer pick a converter by header.
- **503 "high demand" is common** on free tiers, which is why the retry window is wide.

Any OpenAI-compatible endpoint works; only `CLINIC_LLM_BASE_URL` and
`CLINIC_LLM_MODEL` change. If a provider does not support strict JSON schema, calls
fail cleanly into the fallback rather than returning malformed data.
