package phishing_simulation.com.phishing_simulation_system.backend.tracking;

import jakarta.persistence.EntityManagerFactory;
import org.springframework.stereotype.Service;
import phishing_simulation.com.phishing_simulation_system.domain.campaign.SimulationEventType;
import phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.JpaOrganizationRepository;
import phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.JpaUnitOfWork;
import phishing_simulation.com.phishing_simulation_system.service.exception.ResourceNotFoundException;
import phishing_simulation.com.phishing_simulation_system.service.campaign.SimulationObservationService;

import java.time.Clock;

/**
 * Restricted bootstrap lookup: only the opaque persisted token grants attribution.
 */
@Service
public final class PublicClickService {
    private final JpaUnitOfWork work;
    private final SimulationObservationService observations;

    public PublicClickService(EntityManagerFactory factory, Clock clock) {
        work = new JpaUnitOfWork(factory);
        observations = new SimulationObservationService(new JpaOrganizationRepository(work), clock);
    }

    public boolean record(String token) {
        if (!token.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")) return false;
        // Project only attribution, verify the parent organization, and fail closed on ambiguity.
        var matches = work.read(em -> em.createQuery("""
                select r.organization.id, r.campaign.id, r.id, r.trackingToken from CampaignResult r
                where r.trackingToken = :token and r.organization.id = r.campaign.organization.id
                """, Object[].class).setParameter("token", token).setMaxResults(2).getResultList());
        if (matches.size() != 1 || !token.equals(matches.getFirst()[3])) return false;
        Object[] owner = matches.getFirst();
        try {
            observations.record((Long) owner[0], (Long) owner[1], (Long) owner[2],
                    SimulationEventType.CLICKED, "public-link", null);
            return true;
        } catch (ResourceNotFoundException removed) {
            // The simulation may have been deleted between lookup and the scoped lock.
            return false;
        }
    }
}
