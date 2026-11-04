package phishing_simulation.com.phishing_simulation_system.backend.persistence;

import jakarta.persistence.EntityManagerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

@Configuration
@Profile("mvp")
public class MvpPersistenceConfiguration {
    @Bean
    phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.JpaUnitOfWork durableWorkTransactions(EntityManagerFactory factory) {
        return new phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.JpaUnitOfWork(factory);
    }

    @Bean
    phishing_simulation.com.phishing_simulation_system.domain.repository.DurableWorkRepository durableWorkRepository(
            phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.JpaUnitOfWork transactions) {
        return new phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.JpaDurableWorkRepository(
                transactions);
    }

    @Bean
    phishing_simulation.com.phishing_simulation_system.service.campaign.SimulationObservationService simulationObservationService(
            phishing_simulation.com.phishing_simulation_system.domain.repository.OrganizationRepository repository) {
        return new phishing_simulation.com.phishing_simulation_system.service.campaign.SimulationObservationService(
                repository, java.time.Clock.systemUTC());
    }

    @Bean
    phishing_simulation.com.phishing_simulation_system.domain.repository.OrganizationRepository organizationRepository(EntityManagerFactory factory) {
        return new phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.JpaOrganizationRepository(
                new phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.JpaUnitOfWork(factory));
    }

    @Bean(destroyMethod = "close")
    EntityManagerFactory entityManagerFactory() {
        return MvpPersistence.open(MvpDatabaseSettings.from(System.getenv()));
    }
}
