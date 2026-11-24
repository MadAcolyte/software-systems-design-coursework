package com.dev.backend.campaign;

import com.dev.backend.repository.CampaignResultRepo;
import com.dev.backend.user.User;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** The signed-in employee's own simulation results, limited to those that can no longer spoil a simulation. */
@Service
@Transactional(readOnly = true)
public class EmployeeResultService {
    private final CampaignResultRepo results;

    public EmployeeResultService(CampaignResultRepo results) {
        this.results = results;
    }

    public List<EmployeeResult> listResults(User employee) {
        List<EmployeeResult> visible = new ArrayList<>();
        for (CampaignResult result : results.findAllByTarget_IdAndSentAtNotNullOrderBySentAtDesc(employee.getId())) {
            if (result.isVisibleToTarget()) {
                visible.add(EmployeeResult.from(result));
            }
        }
        return List.copyOf(visible);
    }

    /**
     * One simulation as the employee sees it. {@code decidedAt} is when their click or report was
     * recorded, or when the campaign ended for an employee who did not react.
     */
    public record EmployeeResult(Long campaignId, String campaignName, Instant sentAt,
                                 CampaignOutcome outcome, Instant decidedAt) {

        static EmployeeResult from(CampaignResult result) {
            Campaign campaign = result.getCampaign();
            Instant decidedAt = result.getCompletedAt() != null ? result.getCompletedAt() : campaign.getCompletedAt();
            return new EmployeeResult(campaign.getId(), campaign.getName(), result.getSentAt(),
                    result.getOutcome(), decidedAt);
        }
    }
}
