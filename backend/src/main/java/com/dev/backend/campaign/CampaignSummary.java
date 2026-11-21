package com.dev.backend.campaign;

import com.dev.backend.user.User;

import java.time.Instant;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;

/**
 * What a manager sees on the Results screen: how many participants ended in each outcome, how far email
 * delivery got, and one row per target. Every target appears, including those never queued for sending.
 * {@link CampaignOutcome#FAILED} means the employee fell for the simulation; it is unrelated to a failed delivery.
 */
public record CampaignSummary(Long campaignId, int targeted, Map<CampaignOutcome, Integer> outcomes,
                              Map<DeliveryStatus, Integer> deliveries, List<Participant> participants) {

    /** A target's progress; a null delivery means no email has been queued for them yet. */
    public record Participant(Long id, String name, String surname, String email, ParticipantState state,
                              CampaignOutcome outcome, DeliveryStatus delivery, Instant sentAt) {

        /** @param result the target's result, or null when the target has no result record yet */
        static Participant of(User target, CampaignResult result) {
            return result == null ? withoutResult(target) : withResult(target, result);
        }

        private static Participant withoutResult(User target) {
            return new Participant(target.getId(), target.getName(), target.getSurname(), target.getEmail(),
                    ParticipantState.PENDING, CampaignOutcome.UNDETERMINED, null, null);
        }

        private static Participant withResult(User target, CampaignResult result) {
            return new Participant(target.getId(), target.getName(), target.getSurname(), target.getEmail(),
                    result.getState(), result.getOutcome(), result.getDeliveryStatus(), result.getSentAt());
        }
    }

    static CampaignSummary of(Campaign campaign, List<CampaignResult> results) {
        List<Participant> participants = toParticipants(campaign, results);

        return new CampaignSummary(
                campaign.getId(),
                participants.size(),
                countOutcomes(participants),
                countDeliveries(participants),
                participants);
    }

    private static List<Participant> toParticipants(Campaign campaign, List<CampaignResult> results) {
        Map<Long, CampaignResult> resultsByTarget = new HashMap<>();
        for (CampaignResult result : results) {
            resultsByTarget.put(result.getTarget().getId(), result);
        }
        return campaign.getTargets().stream()
                .map(target -> Participant.of(target, resultsByTarget.get(target.getId())))
                .toList();
    }

    private static Map<CampaignOutcome, Integer> countOutcomes(List<Participant> participants) {
        return countEach(CampaignOutcome.class, participants.stream().map(Participant::outcome));
    }

    private static Map<DeliveryStatus, Integer> countDeliveries(List<Participant> participants) {
        return countEach(DeliveryStatus.class, participants.stream().map(Participant::delivery));
    }

    /** Counts every enum value, including those that never occur, so clients can chart a fixed set of bars. */
    private static <E extends Enum<E>> Map<E, Integer> countEach(Class<E> type, Stream<E> values) {
        Map<E, Integer> counts = new EnumMap<>(type);
        for (E value : type.getEnumConstants()) {
            counts.put(value, 0);
        }
        // A null value means "not applicable", e.g. a target with no queued delivery.
        values.filter(Objects::nonNull).forEach(value -> counts.merge(value, 1, Integer::sum));
        return counts;
    }
}
