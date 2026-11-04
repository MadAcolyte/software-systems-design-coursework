package phishing_simulation.com.phishing_simulation_system.backend.persistence;

import jakarta.persistence.EntityManagerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import phishing_simulation.com.phishing_simulation_system.domain.repository.ResultsReadRepository;
import phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.JpaResultsReadRepository;
import phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.JpaUnitOfWork;

@Configuration(proxyBeanMethods = false)
public class ResultsReadConfiguration {
    @Bean
    ResultsReadRepository resultsReadRepository(EntityManagerFactory factory) {
        return new JpaResultsReadRepository(new JpaUnitOfWork(factory));
    }
}
