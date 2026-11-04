package phishing_simulation.com.phishing_simulation_system.backend.api;

import org.junit.jupiter.api.*;
import phishing_simulation.com.phishing_simulation_system.domain.campaign.*;
import phishing_simulation.com.phishing_simulation_system.domain.identity.*;
import phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.JpaUnitOfWork;
import java.time.Instant;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static phishing_simulation.com.phishing_simulation_system.backend.api.SessionHttpTest.*;

class CampaignLifecycleHttpTest {
    @BeforeAll static void startServer() { SessionHttpTest.start(); }
    @AfterAll static void stopServer() { SessionHttpTest.close(); }
    Client login(String org, String user) throws Exception { Client c = new Client(); c.login(org,user); return c; }
    long campaign() {
        return new JpaUnitOfWork(data.factory).read(em -> em.createQuery(
                "select c.id from Campaign c where c.organization.code='a'",Long.class).getSingleResult());
    }
    void reset(long id) {
        new JpaUnitOfWork(data.factory).inTransaction(em -> {
            Campaign c = em.find(Campaign.class,id);
            c.setStatus(CampaignStatus.DRAFT);
            c.setSchedule(new CampaignSchedule(Instant.parse("2026-10-21T12:00:00Z"), Instant.parse("2026-10-21T13:00:00Z")));
            return null;
        });
    }
    @Test void assignedAnalystCommandsReturnDtosAndRejectStaleTransitions() throws Exception {
        long id = campaign(); reset(id);
        Client a = login("a","analyst"); String path = "/api/campaigns/"+id;
        var draft = JSON.readTree(a.call("GET",path+"/execution",null,null).body());
        assertTrue(draft.get("canStart").asBoolean());
        assertFalse(draft.get("snapshot").asBoolean());
        assertFalse(draft.get("canResume").asBoolean());
        error(a.call("POST",path+"/start",null,null),403,"CSRF_INVALID");
        for (String command : List.of("pause","resume","complete"))
            error(a.call("POST",path+"/"+command,null,a.csrf),409,"CONFLICT");
        for (String command : List.of("start","pause","resume","complete")) {
            var response = a.call("POST",path+"/"+command,null,a.csrf);
            assertEquals(200,response.statusCode(),response.body());
            var view = JSON.readTree(response.body());
            assertEquals(id,view.get("id").asLong());
            assertEquals(switch(command) { case "pause" -> "PAUSED"; case "complete" -> "COMPLETED"; default -> "ACTIVE"; },view.get("status").asText());
            var execution = JSON.readTree(a.call("GET",path+"/execution",null,null).body());
            // This shared HTTP fixture installs an intent-only initial-job hook.
            // Persisted snapshots and fake-provider dispatch are covered by ResultsReadTest.
            assertEquals(command.equals("pause"),execution.get("canResume").asBoolean());
            assertEquals(command.equals("start") || command.equals("resume"),execution.get("canPause").asBoolean());
            assertFalse(execution.get("canStart").asBoolean());
            error(a.call("POST",path+"/"+command,null,a.csrf),409,"CONFLICT");
            if (command.equals("complete")) {
                assertEquals("ADMINISTRATIVE_COMPLETION",view.get("completionReason").asText());
                assertEquals("2026-10-21T12:01:00Z",view.get("completedAt").asText());
            }
        }
        for (String command : List.of("start","pause","resume","complete"))
            error(a.call("POST",path+"/"+command,null,a.csrf),409,"CONFLICT");
    }
    @Test void rolesAssignmentScopeAndRevokedAccountAreEnforcedForEveryCommand() throws Exception {
        long id = campaign(); reset(id);
        new JpaUnitOfWork(data.factory).inTransaction(em -> {
            Campaign original = em.find(Campaign.class,id);
            User other = new User(original.getOrganization(),"Unassigned","Analyst","unassigned@a.example.invalid",
                    new phishing_simulation.com.phishing_simulation_system.service.auth.PasswordHasher().hash("fixture-password".toCharArray()),
                    UserRole.CYBERSECURITY_ANALYST, Instant.EPOCH,AccountStatus.ACTIVE);
            other.verifyEmail(Instant.EPOCH); em.persist(other); return null;
        });
        Client manager = login("a","manager"), employee = login("b","employee1"), other = login("a","unassigned"),
                foreign = login("b","analyst"), assigned = login("a","analyst");
        for (String command : List.of("start","pause","resume","complete")) {
            String path = "/api/campaigns/"+id+"/"+command;
            for (Client denied : List.of(manager,employee,other))
                error(denied.call("POST",path,null,denied.csrf),403,"FORBIDDEN");
            error(foreign.call("POST",path,null,foreign.csrf),404,"NOT_FOUND");
            error(assigned.call("POST","/api/campaigns/999999/"+command,null,assigned.csrf),404,"NOT_FOUND");
        }
        long analyst = new JpaUnitOfWork(data.factory).inTransaction(em -> {
            User u = em.createQuery("from User where email='analyst@a.example.invalid'",User.class).getSingleResult();
            u.disableAccount(); return u.getId();
        });
        try {
            for (String command : List.of("start","pause","resume","complete"))
                error(assigned.call("POST","/api/campaigns/"+id+"/"+command,null,assigned.csrf),401,"SESSION_EXPIRED");
        } finally {
            new JpaUnitOfWork(data.factory).inTransaction(em -> { em.find(User.class,analyst).setAccountStatus(AccountStatus.ACTIVE); return null; });
        }
    }
}
