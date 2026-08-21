package com.clinic.appointments.admin;

import com.clinic.appointments.llm.LlmProbe;
import com.clinic.appointments.notification.OutboxEntry;
import com.clinic.appointments.notification.OutboxRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Operational visibility for admins.
 *
 * <p>Everything the system is designed to survive — an unreachable model, a
 * failing mail server — degrades quietly by design. That is correct behaviour,
 * but it means the failures are invisible unless something surfaces them. These
 * endpoints are that something.
 *
 * <p>Gated to ROLE_ADMIN by the {@code /api/v1/admin/**} rule in SecurityConfig.
 */
@Tag(name = "Admin - Diagnostics", description = "Operational health of degradable dependencies")
@RestController
@RequestMapping("/api/v1/admin/diagnostics")
@RequiredArgsConstructor
public class AdminDiagnosticsController {

    private final LlmProbe llmProbe;
    private final OutboxRepository outboxRepository;

    /**
     * Makes a real, minimal call to the model provider.
     *
     * Worth running before any demo: it answers "will summaries actually
     * generate right now?" in about a second, instead of finding out by booking
     * an appointment and discovering a fallback.
     */
    @Operation(summary = "Live check that the LLM provider is reachable and the key is valid")
    @GetMapping("/llm")
    public LlmProbe.LlmProbeResult llm() {
        return llmProbe.probe();
    }

    @Operation(summary = "Notification queue health, including anything that gave up")
    @GetMapping("/notifications")
    public Map<String, Object> notifications() {
        long pending = outboxRepository.countByStatus(OutboxEntry.Status.PENDING);
        long sent = outboxRepository.countByStatus(OutboxEntry.Status.SENT);
        long dead = outboxRepository.countByStatus(OutboxEntry.Status.DEAD);

        List<Map<String, Object>> deadSample = outboxRepository
                .findByStatusOrderByCreatedAtDesc(OutboxEntry.Status.DEAD, PageRequest.of(0, 10))
                .stream()
                .map(entry -> Map.<String, Object>of(
                        "template", entry.getTemplateKey(),
                        "recipient", entry.getRecipient(),
                        "attempts", entry.getAttempts(),
                        "lastError", entry.getLastError() == null ? "" : entry.getLastError(),
                        "createdAt", entry.getCreatedAt().toString()))
                .toList();

        return Map.of(
                "checkedAt", Instant.now().toString(),
                "pending", pending,
                "sent", sent,
                "dead", dead,
                "healthy", dead == 0,
                "deadLetterSample", deadSample);
    }
}
