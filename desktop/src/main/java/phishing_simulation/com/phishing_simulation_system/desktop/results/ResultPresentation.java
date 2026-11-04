package phishing_simulation.com.phishing_simulation_system.desktop.results;

import phishing_simulation.com.phishing_simulation_system.desktop.api.ExecutionDto.Participant;
import phishing_simulation.com.phishing_simulation_system.desktop.api.ExecutionDto.Summary;
import phishing_simulation.com.phishing_simulation_system.desktop.api.HistoryDto.*;
import phishing_simulation.com.phishing_simulation_system.desktop.common.CampaignTime;

import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * Plain text only: never pass employee or AI content to an HTML renderer.
 */
final class ResultPresentation {
    private ResultPresentation() {
    }

    static String time(String utc) {
        return utc == null ? "-" : CampaignTime.display(utc).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss XXX"));
    }

    static String outcome(Participant p) {
        if ("CANCELLED".equals(p.state())) return "Cancelled / technical closure";
        return switch (p.outcome()) {
            case "FAILED" -> "Failed";
            case "SUCCESSFUL_DETECTION" -> "Successful detection";
            case "NO_RESPONSE" -> "No response";
            default -> "Undetermined";
        };
    }

    static String summary(Summary s) {
        return "Targeted: " + s.targeted() + " | Confirmed initial sends: " + s.confirmedSent()
                + "\nFailed: " + s.failed() + " | Successful detection: " + s.successfulDetection()
                + " | No response: " + s.noResponse() + " | Undetermined: " + s.undetermined() + " | Cancelled: " + s.cancelled()
                + "\nParticipants with delivery failure: " + s.deliveryFailed() + " | Uncertain delivery: " + s.deliveryUncertain() + " | AI failure: " + s.aiFailed()
                + "\nOutcome counts use all targeted participants; cancelled cases are separate. Technical counts overlap outcomes and each other; do not add them. Opens and replies are observations.";
    }

    static String timeline(Messages messages, Events events) {
        List<Entry> entries = new ArrayList<>();
        for (Message m : messages.items())
            entries.add(new Entry(m.createdAt(), m.eventSequence(), "M:" + m.kind() + ":" + m.id(),
                    "MESSAGE " + m.direction() + " | " + m.kind() + " | " + m.state() + " | " + m.provider() + "\n" + messageStatus(m.state())
                            + "\nCreated: " + time(m.createdAt()) + " | Received: " + time(m.receivedAt()) + " | Sent: " + time(m.sentAt())
                            + "\n" + Objects.toString(m.content(), "(No candidate content)") + "\n" + Objects.toString(m.error(), "")));
        for (Event e : events.items())
            entries.add(new Entry(e.registeredAt(), e.sequence(), "E:" + e.kind(),
                    "EVENT " + e.kind() + " | " + e.state() + "\n" + Objects.toString(e.reason(), "")));
        entries.sort(Comparator.comparing((Entry e) -> e.at() == null ? Instant.MAX : Instant.parse(e.at()))
                .thenComparingLong(Entry::sequence).thenComparing(Entry::key));
        StringJoiner text = new StringJoiner("\n\n");
        for (Entry e : entries) text.add(time(e.at()) + " | Sequence " + e.sequence() + "\n" + e.text());
        if (entries.isEmpty()) text.add("No persisted messages or events.");
        if (messages.truncated() || events.truncated())
            text.add("History limit reached; this timeline is incomplete (backend limit: 500 per history type).");
        return text.toString();
    }

    static boolean retryable(Work w) {
        return w != null && w.retry() != null && w.retry().eligible() && !"UNCERTAIN".equals(w.state())
                && Set.of("AI", "DELIVERY").contains(w.kind());
    }

    private static String messageStatus(String state) {
        return switch (state) {
            case "DETERMINISTIC_REJECTED", "SEMANTIC_REJECTED" ->
                    "Invalid AI candidate rejected; no email sent from this candidate.";
            case "GENERATION_FAILED" -> "AI generation provider failed; employee input is preserved.";
            case "REVIEW_FAILED" -> "AI review failed; candidate was not approved for sending.";
            case "ACCEPTED" -> "Generated candidate approved; delivery is recorded separately.";
            case "UNCERTAIN" -> "Delivery is uncertain; do not resend while reconciliation is pending.";
            case "SENT" -> "Confirmed email delivery acceptance.";
            default -> "";
        };
    }

    static String work(Work w) {
        return w.kind() + " | " + w.state() + " | Attempts: " + w.attempts() + " | " + Objects.toString(w.error(), "")
                + ("DELIVERY".equals(w.kind()) && retryable(w) ? "\nConfirmed delivery failure; backend permits retry." : "")
                + "\n" + ("UNCERTAIN".equals(w.state()) ? "Uncertain delivery: awaiting reconciliation; cannot resend. " : "")
                + Objects.toString(w.retry() == null ? null : w.retry().reason(), "No retry permission")
                + "\nReconciliation: " + Objects.toString(w.reconciliationStatus(), "none") + " | Checks: " + w.reconciliations() + " | " + time(w.reconciledAt());
    }

    private record Entry(String at, long sequence, String key, String text) {
    }
}
