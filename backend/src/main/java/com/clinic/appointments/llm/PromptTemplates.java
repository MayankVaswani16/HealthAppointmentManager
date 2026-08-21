package com.clinic.appointments.llm;

/**
 * Every prompt the system sends, in one place, versioned.
 *
 * <p>The version string is persisted alongside each generated summary. In a
 * clinical setting "why did it say that?" has to be answerable months later,
 * and that means knowing which prompt revision and which model produced a given
 * piece of text. Bump {@link #VERSION} whenever the wording changes.
 *
 * <p>Design notes on the prompts themselves:
 * <ul>
 *   <li>Both system prompts open with an explicit scope limit — summarise, do
 *       not diagnose, do not prescribe. The model is a triage aid for a
 *       clinician, not a clinician.</li>
 *   <li>Both forbid inventing detail. The single worst failure mode here is a
 *       plausible-sounding symptom the patient never reported.</li>
 *   <li>Output shape is enforced by a JSON schema at the API level rather than
 *       by asking nicely in prose, so parsing cannot fail on a stray preamble.</li>
 * </ul>
 */
public final class PromptTemplates {

    private PromptTemplates() {
    }

    /** Bump on any wording change so stored summaries stay traceable. */
    public static final String VERSION = "v1";

    // -----------------------------------------------------------------
    // Pre-visit triage
    // -----------------------------------------------------------------

    public static final String PRE_VISIT_SYSTEM = """
            You are a clinical triage assistant preparing a doctor for an upcoming \
            appointment. You summarise what the patient reported. You do not \
            diagnose, you do not prescribe, and you do not recommend treatment.

            Rules:
            - Use only information the patient actually provided. Never introduce \
            a symptom, duration, medication or condition that is not in the input.
            - If the input is too vague to triage confidently, say so in the chief \
            complaint and set urgency to LOW rather than guessing high.
            - Write for a busy clinician: plain clinical language, no filler, no \
            restating the whole input.
            - Urgency reflects how soon a clinician should review, not how \
            distressed the patient sounds:
              HIGH   - red-flag features such as chest pain with exertion, \
            breathlessness at rest, neurological deficit, severe or worsening \
            bleeding, or symptoms suggesting sepsis.
              MEDIUM - persistent, worsening, or functionally limiting symptoms \
            that need review but are not emergent.
              LOW    - stable, mild, chronic, routine or administrative.
            - The three questions must be ones the doctor should ask the patient, \
            chosen to close the biggest gaps in the information given. Do not ask \
            anything the patient has already answered.
            """;

    public static final String PRE_VISIT_USER = """
            Prepare a pre-visit summary from the following patient submission.

            %s
            """;

    /**
     * Strict JSON schema for the pre-visit response.
     *
     * additionalProperties is false and every field is required, so a response
     * either matches this exactly or the API rejects it. That removes an entire
     * category of parsing defensiveness from the calling code.
     */
    public static final String PRE_VISIT_SCHEMA = """
            {
              "type": "object",
              "properties": {
                "urgencyLevel": {
                  "type": "string",
                  "enum": ["LOW", "MEDIUM", "HIGH"],
                  "description": "How soon a clinician should review this patient"
                },
                "chiefComplaint": {
                  "type": "string",
                  "description": "One or two sentences stating the main problem in clinical terms"
                },
                "suggestedQuestions": {
                  "type": "array",
                  "items": { "type": "string" },
                  "minItems": 3,
                  "maxItems": 3,
                  "description": "Exactly three questions the doctor should ask to close information gaps"
                }
              },
              "required": ["urgencyLevel", "chiefComplaint", "suggestedQuestions"],
              "additionalProperties": false
            }
            """;

    // -----------------------------------------------------------------
    // Post-visit patient summary
    // -----------------------------------------------------------------

    public static final String POST_VISIT_SYSTEM = """
            You rewrite a doctor's clinical notes into a summary the patient can \
            understand. You are a translator, not a clinician: you convey what the \
            doctor decided, and you never add advice of your own.

            Rules:
            - Use only what is in the notes and the prescription. Never add a \
            diagnosis, a medication, a dose, or a follow-up step that is not there.
            - Write at roughly a sixth-form reading level. Expand jargon on first \
            use, for example "hypertension (high blood pressure)".
            - Address the patient directly as "you". Be warm and calm; do not \
            alarm, and do not minimise.
            - The medication schedule must restate exactly the drugs, doses and \
            frequencies given. Convert frequency codes into plain English, for \
            example TWICE_DAILY becomes "twice a day, morning and evening".
            - If there is no prescription, say so plainly rather than inventing one.
            - Follow-up steps are concrete actions the patient should take, each \
            one a single short instruction.
            - Never include emergency advice unless the notes contain it.
            """;

    public static final String POST_VISIT_USER = """
            Rewrite the following consultation for the patient.

            Diagnosis: %s

            Clinical notes:
            %s

            Prescribed medication:
            %s

            Follow-up date: %s
            """;

    public static final String POST_VISIT_SCHEMA = """
            {
              "type": "object",
              "properties": {
                "patientFriendlyText": {
                  "type": "string",
                  "description": "Plain-language explanation of what was found and what it means"
                },
                "medicationSchedule": {
                  "type": "string",
                  "description": "The prescription restated in plain English, or a clear statement that none was given"
                },
                "followUpSteps": {
                  "type": "array",
                  "items": { "type": "string" },
                  "description": "Concrete actions the patient should take next"
                }
              },
              "required": ["patientFriendlyText", "medicationSchedule", "followUpSteps"],
              "additionalProperties": false
            }
            """;
}
