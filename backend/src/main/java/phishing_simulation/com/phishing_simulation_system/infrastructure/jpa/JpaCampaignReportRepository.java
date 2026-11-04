package phishing_simulation.com.phishing_simulation_system.infrastructure.jpa;

import phishing_simulation.com.phishing_simulation_system.domain.campaign.CampaignReport;

import java.util.List;

public final class JpaCampaignReportRepository extends JpaEntityStore<CampaignReport> {
    public JpaCampaignReportRepository(JpaUnitOfWork work) {
        super(work, CampaignReport.class);
    }

    @Override
    public List<CampaignReport> findAll() {
        return work.read(manager -> manager.createQuery(
                "select report from CampaignReport report join fetch report.campaign join fetch report.analyst",
                CampaignReport.class).getResultList());
    }
}
