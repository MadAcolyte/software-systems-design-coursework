package phishing_simulation.com.phishing_simulation_system.desktop.results;

import phishing_simulation.com.phishing_simulation_system.desktop.api.CampaignDto;
import phishing_simulation.com.phishing_simulation_system.desktop.api.ExecutionDto.*;
import phishing_simulation.com.phishing_simulation_system.desktop.api.HistoryDto.*;
import phishing_simulation.com.phishing_simulation_system.desktop.client.DesktopClient;
import phishing_simulation.com.phishing_simulation_system.desktop.client.ReadClient;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.CompletionStage;

final class ResultsApi {
    private static final int PAGE_SIZE = 100;

    CompletionStage<CampaignDto[]> campaigns(ReadClient client) {
        return client.get("/api/campaigns", CampaignDto[].class);
    }

    CompletionStage<CampaignData> campaign(ReadClient client, long id, long afterId) {
        String path = "/api/campaigns/" + id;
        return client.get(path + "/summary", Summary.class).thenCombine(
                client.get(path + "/results?afterId=" + afterId + "&limit=" + PAGE_SIZE, Participants.class),
                CampaignData::new);
    }

    CompletionStage<History> history(ReadClient client, long campaignId, long resultId) {
        String path = "/api/results/" + resultId;
        var participant = client.get(path, Participant.class);
        var messages = client.get(path + "/conversation", Messages.class);
        var events = client.get(path + "/events", Events.class);
        var work = client.get(path + "/work", Works.class);
        var reports = client.get("/api/reports/rejected?campaignId=" + campaignId, Reports.class);
        return participant.thenCombine(messages, ParticipantMessages::new)
                .thenCombine(events, (pair, timeline) -> new Conversation(pair.participant(), pair.messages(), timeline))
                .thenCombine(work, (conversation, jobs) -> new Evidence(conversation, jobs))
                .thenCombine(reports, (evidence, rejected) -> new History(evidence.conversation().participant(),
                        evidence.conversation().messages(), evidence.conversation().events(), evidence.work(), rejected));
    }

    CompletionStage<Void> retry(DesktopClient client, long resultId, Work work, String reason) {
        String path = "/api/results/" + resultId + ("AI".equals(work.kind()) ? "/ai-work/" : "/outbound-jobs/")
                + URLEncoder.encode(work.id(), StandardCharsets.UTF_8) + "/retry";
        return client.request("POST", path, Map.of("reason", reason), Void.class);
    }

    record CampaignData(Summary summary, Participants participants) {}
    record History(Participant participant, Messages messages, Events events, Works work, Reports reports) {}
    private record ParticipantMessages(Participant participant, Messages messages) {}
    private record Conversation(Participant participant, Messages messages, Events events) {}
    private record Evidence(Conversation conversation, Works work) {}
}
