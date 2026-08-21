package com.clinic.appointments.llm;

import com.clinic.appointments.config.AppProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

/**
 * Thin OpenAI chat-completions client.
 *
 * <p>Written against the REST API directly rather than through an SDK so that
 * the prompt, the JSON schema and the failure taxonomy are all visible in one
 * readable file — which is the part of this integration that actually matters.
 *
 * <p>Its single job beyond making the call is <b>classifying failure</b>. Every
 * error becomes either {@link LlmTransientException} (worth retrying: rate
 * limit, server error, timeout) or {@link LlmPermanentException} (retrying
 * cannot help: bad key, bad request, schema refusal). Resilience4j retries only
 * the former, so a rejected API key fails in milliseconds instead of burning
 * three attempts and thirty seconds on an outcome that will not change.
 */
@Slf4j
@Component
public class LlmClient {

    private final AppProperties.Llm config;
    private final ObjectMapper objectMapper;
    private final RestClient restClient;

    public LlmClient(AppProperties properties, ObjectMapper objectMapper) {
        this.config = properties.llm();
        this.objectMapper = objectMapper;

        // SimpleClientHttpRequestFactory is blocking-IO based. Deliberate: it
        // keeps this off the NIO selector path, which some hardened Windows
        // environments block outright.
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        int timeoutMillis = (int) config.timeout().toMillis();
        requestFactory.setConnectTimeout(Math.min(timeoutMillis, 10_000));
        requestFactory.setReadTimeout(timeoutMillis);

        this.restClient = RestClient.builder()
                // Trailing slashes are easy to leave on a pasted URL and would
                // otherwise produce a doubled path segment.
                .baseUrl(config.baseUrl().replaceAll("/+$", ""))
                .requestFactory(requestFactory)
                .defaultHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .build();
    }

    /**
     * Sends one structured-output completion and returns the parsed JSON.
     *
     * @param schemaName  identifier for the schema, surfaced in OpenAI errors
     * @param jsonSchema  strict JSON schema the response must satisfy
     * @return the parsed content object, guaranteed to match the schema
     */
    public JsonNode completeStructured(String systemPrompt, String userPrompt,
                                       String schemaName, String jsonSchema) {

        if (!config.isUsable()) {
            // Not an error worth retrying — there is simply no key configured.
            throw new LlmPermanentException("No LLM API key is configured");
        }

        ObjectNode body = buildRequest(systemPrompt, userPrompt, schemaName, jsonSchema);

        JsonNode response;
        try {
            // Read as String, not JsonNode. Spring selects a message converter
            // from the response Content-Type, and providers are inconsistent
            // about setting application/json - Gemini intermittently returns
            // application/octet-stream, which no JSON converter will touch.
            // Parsing the raw body ourselves removes that dependency entirely.
            String raw = restClient.post()
                    .uri("/chat/completions")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + config.apiKey())
                    .header(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                    .body(body)
                    .retrieve()
                    .body(String.class);

            if (raw == null || raw.isBlank()) {
                throw new LlmTransientException("LLM returned an empty response body");
            }
            try {
                response = objectMapper.readTree(raw);
            } catch (Exception ex) {
                throw new LlmTransientException("LLM response was not valid JSON", ex);
            }

        } catch (RestClientResponseException ex) {
            throw classifyHttpFailure(ex);

        } catch (ResourceAccessException ex) {
            // Connect or read timeout, DNS failure, connection reset.
            throw new LlmTransientException("LLM request could not complete: " + ex.getMessage(), ex);
        }

        return extractContent(response);
    }

    private ObjectNode buildRequest(String systemPrompt, String userPrompt,
                                    String schemaName, String jsonSchema) {
        ObjectNode body = objectMapper.createObjectNode();
        body.put("model", config.model());
        body.put("temperature", config.temperature());
        body.put("max_tokens", config.maxOutputTokens());

        ArrayNode messages = body.putArray("messages");
        messages.addObject().put("role", "system").put("content", systemPrompt);
        messages.addObject().put("role", "user").put("content", userPrompt);

        try {
            ObjectNode responseFormat = body.putObject("response_format");
            responseFormat.put("type", "json_schema");
            ObjectNode schemaNode = responseFormat.putObject("json_schema");
            schemaNode.put("name", schemaName);
            // strict mode makes the provider enforce the schema rather than
            // merely encouraging it, so the response either parses or errors.
            schemaNode.put("strict", true);
            schemaNode.set("schema", objectMapper.readTree(jsonSchema));
        } catch (Exception ex) {
            // A malformed schema is a programming error, not a runtime condition.
            throw new LlmPermanentException("Invalid JSON schema for " + schemaName, ex);
        }
        return body;
    }

    /**
     * Pulls the content out of the completion envelope and parses it.
     *
     * Even with strict schema enforcement this stays defensive: a refusal or a
     * length-truncated response arrives as a well-formed envelope with unusable
     * content, and that must not surface as a NullPointerException.
     */
    private JsonNode extractContent(JsonNode response) {
        if (response == null || !response.has("choices") || response.get("choices").isEmpty()) {
            throw new LlmTransientException("LLM returned no choices");
        }

        JsonNode choice = response.get("choices").get(0);
        String finishReason = choice.path("finish_reason").asText("");
        if ("length".equals(finishReason)) {
            // Truncated JSON will not parse. More tokens would fix it, so this
            // is a configuration problem rather than something to retry.
            throw new LlmPermanentException(
                    "LLM response was truncated - raise app.llm.max-output-tokens "
                            + "(CLINIC_LLM_MAX_TOKENS). Note that reasoning models spend "
                            + "thinking tokens from the same budget.");
        }

        JsonNode message = choice.path("message");
        if (message.hasNonNull("refusal")) {
            throw new LlmPermanentException(
                    "LLM refused the request: " + message.get("refusal").asText());
        }

        String content = message.path("content").asText("");
        if (content.isBlank()) {
            throw new LlmTransientException("LLM returned empty content");
        }

        try {
            return objectMapper.readTree(content);
        } catch (Exception ex) {
            throw new LlmPermanentException("LLM returned unparseable JSON", ex);
        }
    }

    /**
     * Maps an HTTP status onto the retry decision.
     *
     * 408, 409, 429 and every 5xx are worth another attempt. Everything else is
     * a request the caller got wrong and will keep getting wrong.
     */
    private RuntimeException classifyHttpFailure(RestClientResponseException ex) {
        int status = ex.getStatusCode().value();
        String detail = summarise(ex.getResponseBodyAsString());

        if (status == 429 || status == 408 || status == 409 || status >= 500) {
            return new LlmTransientException("LLM HTTP " + status + ": " + detail, ex);
        }
        if (status == 401 || status == 403) {
            log.error("LLM rejected our credentials (HTTP {}). Check the API key.", status);
        }
        return new LlmPermanentException("LLM HTTP " + status + ": " + detail, ex);
    }

    private String summarise(String body) {
        if (body == null || body.isBlank()) {
            return "(no body)";
        }
        try {
            JsonNode error = objectMapper.readTree(body).path("error");
            if (error.hasNonNull("message")) {
                return error.get("message").asText();
            }
        } catch (Exception ignored) {
            // Fall through to the raw body.
        }
        return body.length() > 300 ? body.substring(0, 300) + "..." : body;
    }
}
