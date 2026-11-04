package phishing_simulation.com.phishing_simulation_system.backend.api;

import org.junit.jupiter.api.*;
import java.time.Instant;
import java.util.*;
import phishing_simulation.com.phishing_simulation_system.domain.identity.*;
import phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.JpaUnitOfWork;
import phishing_simulation.com.phishing_simulation_system.service.auth.PasswordHasher;
import static org.junit.jupiter.api.Assertions.*;
import static phishing_simulation.com.phishing_simulation_system.backend.api.SessionHttpTest.*;

class ResultsHttpTest {
    @BeforeAll static void startServer() { SessionHttpTest.start(); }
    @AfterAll static void stopServer() { SessionHttpTest.close(); }
    @Test void everyRouteEnforcesRoleOrganizationAndAssignment() throws Exception {
        var tx=new JpaUnitOfWork(data.factory);
        long campaign=tx.read(em -> em.createQuery("select c.id from Campaign c where c.organization.code='a'",Long.class).getSingleResult());
        long result=tx.read(em -> em.createQuery("select r.id from CampaignResult r where r.campaign.id=:id order by r.id",Long.class).setParameter("id",campaign).getResultList().getFirst());
        tx.inTransaction(em -> {
            Organization org=em.createQuery("from Organization where code='a'",Organization.class).getSingleResult();
            for (var role:List.of(UserRole.CYBERSECURITY_ANALYST,UserRole.CYBERSECURITY_MANAGER)) {
                String who=role==UserRole.CYBERSECURITY_ANALYST ? "unassigned" : "othermanager";
                User u=new User(org,who,"User",who+"@a.example.invalid",new PasswordHasher().hash("fixture-password".toCharArray()),role,Instant.EPOCH,AccountStatus.ACTIVE);
                u.verifyEmail(Instant.EPOCH); em.persist(u);
            }
            return null;
        });
        Client analyst=new Client(),manager=new Client(),foreign=new Client(),unassigned=new Client(),otherManager=new Client(),anonymous=new Client();
        analyst.login("a","analyst"); manager.login("a","manager"); foreign.login("b","analyst"); unassigned.login("a","unassigned"); otherManager.login("a","othermanager");
        var before=phishing_simulation.com.phishing_simulation_system.support.TwoOrganizationFixture.snapshot(data.factory);
        var publicReads=List.of("/api/campaigns/"+campaign+"/summary","/api/campaigns/"+campaign+"/results","/api/results/"+result);
        var detailed=List.of("/api/campaigns/"+campaign+"/execution","/api/results/"+result+"/conversation","/api/results/"+result+"/events","/api/results/"+result+"/work","/api/reports/rejected?campaignId="+campaign);
        for (String path:java.util.stream.Stream.concat(publicReads.stream(),detailed.stream()).toList()) {
            error(anonymous.call("GET",path,null,null),401,"SESSION_EXPIRED");
            var response=analyst.call("GET",path,null,null); assertEquals(200,response.statusCode(),response.body());
            error(foreign.call("GET",path,null,null),404,"NOT_FOUND");
            error(unassigned.call("GET",path,null,null),403,"FORBIDDEN");
            error(otherManager.call("GET",path,null,null),403,"FORBIDDEN");
            if (publicReads.contains(path)) assertEquals(200,manager.call("GET",path,null,null).statusCode());
            else error(manager.call("GET",path,null,null),403,"FORBIDDEN");
        }
        for (String suffix:List.of("","/conversation","/events","/work")) error(analyst.call("GET","/api/results/999999"+suffix,null,null),404,"NOT_FOUND");
        for (String suffix:List.of("summary","results","execution")) error(analyst.call("GET","/api/campaigns/999999/"+suffix,null,null),404,"NOT_FOUND");
        error(analyst.call("GET","/api/reports/rejected?campaignId=999999",null,null),404,"NOT_FOUND");
        assertEquals(200,foreign.call("GET","/api/reports/rejected",null,null).statusCode());
        assertEquals(400,analyst.call("GET","/api/campaigns/"+campaign+"/results?limit=101",null,null).statusCode());
        assertEquals(before,phishing_simulation.com.phishing_simulation_system.support.TwoOrganizationFixture.snapshot(data.factory));
    }
}
