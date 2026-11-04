package phishing_simulation.com.phishing_simulation_system.service.persistence;

import jakarta.persistence.metamodel.Attribute;
import org.hibernate.SessionFactory;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistry;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.junit.jupiter.api.Test;
import phishing_simulation.com.phishing_simulation_system.domain.campaign.*;
import phishing_simulation.com.phishing_simulation_system.domain.communication.ChatMessage;
import phishing_simulation.com.phishing_simulation_system.domain.communication.Comment;
import phishing_simulation.com.phishing_simulation_system.domain.communication.Conversation;
import phishing_simulation.com.phishing_simulation_system.domain.identity.LoginAttempt;
import phishing_simulation.com.phishing_simulation_system.domain.identity.User;
import phishing_simulation.com.phishing_simulation_system.domain.training.Training;
import phishing_simulation.com.phishing_simulation_system.domain.training.TrainingAssignment;
import phishing_simulation.com.phishing_simulation_system.domain.training.TrainingRating;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class CampaignJpaMappingTest {
    @Test
    void hibernateAcceptsCampaignAndItsRelatedMappingsWithoutConnectingToDatabase() {
        StandardServiceRegistry registry = new StandardServiceRegistryBuilder()
                .applySetting("hibernate.dialect", "org.hibernate.dialect.MySQLDialect")
                .applySetting("hibernate.boot.allow_jdbc_metadata_access", false)
                .applySetting("hibernate.hbm2ddl.auto", "none")
                .build();
        try {
            try (SessionFactory factory = new MetadataSources(registry)
                    .addAnnotatedClass(phishing_simulation.com.phishing_simulation_system.domain.identity.Organization.class)
                    .addAnnotatedClass(User.class)
                    .addAnnotatedClass(PhishingTemplate.class)
                    .addAnnotatedClass(Campaign.class)
                    .addAnnotatedClass(CampaignSchedule.class)
                    .addAnnotatedClass(CampaignResult.class)
                    .addAnnotatedClass(CampaignReport.class)
                    .addAnnotatedClass(Training.class)
                    .addAnnotatedClass(TrainingAssignment.class)
                    .addAnnotatedClass(TrainingRating.class)
                    .addAnnotatedClass(Rating.class)
                    .addAnnotatedClass(SimulationLog.class)
                    .addAnnotatedClass(Conversation.class)
                    .addAnnotatedClass(ChatMessage.class)
                    .addAnnotatedClass(Comment.class)
                    .addAnnotatedClass(LoginAttempt.class)
                    .buildMetadata().buildSessionFactory()) {
                var campaign = factory.getMetamodel().entity(Campaign.class);
                assertEquals(Attribute.PersistentAttributeType.EMBEDDED,
                        campaign.getAttribute("schedule").getPersistentAttributeType());
                assertEquals(Attribute.PersistentAttributeType.ONE_TO_MANY,
                        campaign.getAttribute("targets").getPersistentAttributeType());
                for (String relation : new String[]{"template", "manager", "analyst"}) {
                    assertEquals(Attribute.PersistentAttributeType.MANY_TO_ONE,
                            campaign.getAttribute(relation).getPersistentAttributeType());
                }
                assertNotNull(factory.getMetamodel().entity(CampaignResult.class));
                assertNotNull(factory.getMetamodel().entity(CampaignReport.class));
                assertNotNull(factory.getMetamodel().entity(TrainingAssignment.class));
                assertNotNull(factory.getMetamodel().entity(TrainingRating.class));
                assertNotNull(factory.getMetamodel().entity(Conversation.class));
                assertNotNull(factory.getMetamodel().entity(Comment.class));
            }
        } finally {
            StandardServiceRegistryBuilder.destroy(registry);
        }
    }
}
