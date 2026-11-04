package phishing_simulation.com.phishing_simulation_system.desktop.assignedsimulations;

import phishing_simulation.com.phishing_simulation_system.desktop.client.DesktopClient;

import phishing_simulation.com.phishing_simulation_system.desktop.api.CampaignDto;
import phishing_simulation.com.phishing_simulation_system.desktop.api.ExecutionDto;
import phishing_simulation.com.phishing_simulation_system.desktop.api.ExecutionDto.Participants;
import phishing_simulation.com.phishing_simulation_system.desktop.api.ExecutionDto.Summary;

import java.util.Locale;
import phishing_simulation.com.phishing_simulation_system.desktop.client.ReadClient;
import java.util.concurrent.CompletionStage;


final class AssignedSimulationsApi {
    private static final String CAMPAIGNS_PATH = "/api/campaigns";
    private static final int PARTICIPANT_PAGE_SIZE = 100;

    private static String campaignPath(long campaignId) {
        return CAMPAIGNS_PATH + "/" + campaignId;
    }

    CompletionStage<CampaignDto[]> loadAssignments(ReadClient client) {
        return client.get(CAMPAIGNS_PATH, CampaignDto[].class);
    }

    CompletionStage<CampaignDetails> loadDetails(ReadClient client, long campaignId) {
        String path = campaignPath(campaignId);
        var campaignRequest = client.<CampaignDto>get(path, CampaignDto.class);
        var campaignAndExecution = campaignRequest.thenCombine(
                client.get(path + "/execution", ExecutionDto.class),
                CampaignExecution::new);

        return campaignAndExecution.thenCombine(
                client.<Summary>get(path + "/summary", Summary.class),
                (details, summary) -> new CampaignDetails(details.campaign(), details.execution(), summary));
    }

    CompletionStage<Participants> loadParticipants(ReadClient client, long campaignId, long afterParticipantId) {
        String path = campaignPath(campaignId) + "/results?afterId=" + afterParticipantId
                + "&limit=" + PARTICIPANT_PAGE_SIZE;
        return client.get(path, Participants.class);
    }

    CompletionStage<CampaignDto> submitAction(DesktopClient client, long campaignId, CampaignAction action) {
        String path = campaignPath(campaignId) + "/" + action.apiValue();
        return client.request("POST", path, null, CampaignDto.class);
    }

    enum CampaignAction {
        START, PAUSE, RESUME, COMPLETE;

        String apiValue() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    record CampaignDetails(CampaignDto campaign, ExecutionDto execution, Summary summary) {
    }

    private record CampaignExecution(CampaignDto campaign, ExecutionDto execution) {
    }
}
