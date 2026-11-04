package phishing_simulation.com.phishing_simulation_system.desktop.assignedsimulations;

import phishing_simulation.com.phishing_simulation_system.desktop.common.CampaignTime;

import phishing_simulation.com.phishing_simulation_system.desktop.api.ApiException;
import phishing_simulation.com.phishing_simulation_system.desktop.api.CampaignDto;
import phishing_simulation.com.phishing_simulation_system.desktop.api.ExecutionDto;
import phishing_simulation.com.phishing_simulation_system.desktop.api.ExecutionDto.Summary;

import java.time.format.DateTimeFormatter;


final class AssignedSimulationsPresentation {
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss z");

    private AssignedSimulationsPresentation() {}

    static String campaignDetails(CampaignDto campaign) {
        String description = campaign.name() + " | " + campaign.status()
                + " | " + campaign.employeeIds().size() + " participants";
        String completionDetails = "";
        if (campaign.completionReason() != null) {
            completionDetails = "\n" + campaign.completionReason() + " at " + time(campaign.completedAt());
        }
        return description + "\n" + schedule(campaign) + completionDetails;
    }

    static String schedule(CampaignDto campaign) {
        return time(campaign.startsAt()) + " - " + time(campaign.endsAt());
    }

    static String templateSnapshot(ExecutionDto execution) {
        String description = execution.snapshot()
                ? "Recorded template snapshot"
                : "Draft template preview (snapshot created on start)";
        return description
                + "\nSubject: " + execution.subject()
                + "\nScenario: " + execution.scenario()
                + "\nPersona: " + execution.persona();
    }

    static String deliverySummary(ExecutionDto execution, Summary summary) {
        return "Confirmed initial sends: " + summary.confirmedSent() + " / " + summary.targeted()
                + "\nPending delivery jobs: " + execution.pending()
                + " | In flight: " + execution.sending()
                + "\nParticipants with delivery failure: " + summary.deliveryFailed()
                + " | Uncertain delivery: " + summary.deliveryUncertain()
                + " | AI failure: " + summary.aiFailed()
                + "\nUnresolved: " + summary.undetermined()
                + " | Failed: " + summary.failed()
                + " | Detected: " + summary.successfulDetection()
                + " | No response: " + summary.noResponse()
                + " | Cancelled: " + summary.cancelled();
    }

    static String completionPrompt(CampaignDto campaign) {
        return "Complete " + campaign.name()
                + "? Before scheduled expiry, unresolved participants are administratively cancelled, preserving final outcomes. "
                + "At expiry, confirmed sent unresolved participants become No response. Pending sends stop. "
                + "In-flight work cannot be recalled; unknown delivery must be reconciled before completion.";
    }

    static String errorMessage(Throwable error) {
        return phishing_simulation.com.phishing_simulation_system.desktop.common.ErrorMessages.describe(
                error, "Request failed. Refresh to try again.")
                + (error instanceof ApiException ? " Refresh server state before another command." : "");
    }

    static String time(String value) {
        return value == null ? "—" : CampaignTime.display(value).format(TIME_FORMAT);
    }
}
