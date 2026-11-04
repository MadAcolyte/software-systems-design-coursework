package phishing_simulation.com.phishing_simulation_system.backend.api;

import org.junit.jupiter.api.*;
import phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.JpaUnitOfWork;
import static org.junit.jupiter.api.Assertions.*;
import static phishing_simulation.com.phishing_simulation_system.backend.api.SessionHttpTest.*;

class WorkRecoveryHttpTest {
    @BeforeAll static void startServer() { SessionHttpTest.start(); }
    @AfterAll static void stopServer() { SessionHttpTest.close(); }
    @Test void retriesRequireSessionRoleOrganizationAndMatchingParent() throws Exception {
        long result=new JpaUnitOfWork(data.factory).read(em -> em.createQuery("select r.id from CampaignResult r where r.organization.code='a' order by r.id",Long.class).getResultList().getFirst());
        var assigned=new Client(); assigned.login("a","analyst");
        var manager=new Client(); manager.login("a","manager");
        var foreign=new Client(); foreign.login("b","analyst");
        String body="{\"reason\":\"Provider restored\"}";
        for (String kind:java.util.List.of("ai-work","outbound-jobs")) {
            String path="/api/results/"+result+"/"+kind+"/missing/retry";
            var anonymous=new Client(); error(anonymous.call("POST",path,body,null),401,"SESSION_EXPIRED");
            error(manager.call("POST",path,body,manager.csrf),403,"FORBIDDEN");
            error(foreign.call("POST",path,body,foreign.csrf),404,"NOT_FOUND");
            error(assigned.call("POST",path,body,assigned.csrf),404,"NOT_FOUND");
            assertEquals(400,assigned.call("POST",path,"{\"reason\":\"\"}",assigned.csrf).statusCode());
        }
        var tx=new JpaUnitOfWork(data.factory);
        long campaign=tx.read(em -> em.createQuery("select r.campaign.id from CampaignResult r where r.id=:id",Long.class).setParameter("id",result).getSingleResult());
        new CampaignLifecycleHttpTest().reset(campaign);
        assertEquals(200,assigned.call("POST","/api/campaigns/"+campaign+"/start","{}",assigned.csrf).statusCode());
        var scope=new phishing_simulation.com.phishing_simulation_system.domain.repository.DurableWorkRepository.Scope(
                tx.read(em -> em.createQuery("select r.organization.id from CampaignResult r where r.id=:id",Long.class).setParameter("id",result).getSingleResult()),campaign,result);
        // The shared HTTP harness installs an isolation handoff probe, so explicitly persist its jobs.
        new phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.JpaOrganizationRepository(tx).inTransaction(scope.organizationId(),org -> {
            var actor=phishing_simulation.com.phishing_simulation_system.service.auth.ActorContext.from(org.findByOrganizationAndEmail("analyst@a.example.invalid").orElseThrow());
            org.createInitialJobs(org.requireAnalystCampaign(actor,campaign),phishing_simulation.com.phishing_simulation_system.support.TwoOrganizationFixture.NOW.plusSeconds(60));
            return null;
        });
        var job=new phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.JpaDurableWorkRepository(tx).jobs(scope).getFirst();
        tx.inTransaction(em -> { em.createNativeQuery("update OutboundJob set state='FAILED',confirmed_failure=true,mime_base64='test-persisted-content' where id=:id").setParameter("id",job.id()).executeUpdate(); return null; });
        long other=tx.read(em -> em.createQuery("select r.id from CampaignResult r where r.campaign.id=:campaign and r.id<>:id",Long.class).setParameter("campaign",campaign).setParameter("id",result).getResultList().getFirst());
        String path="/api/results/"+result+"/outbound-jobs/"+job.id()+"/retry";
        var before=phishing_simulation.com.phishing_simulation_system.support.TwoOrganizationFixture.snapshot(data.factory);
        error(assigned.call("POST",path.replace("/"+result+"/","/"+other+"/"),body,assigned.csrf),404,"NOT_FOUND");
        error(foreign.call("POST",path,body,foreign.csrf),404,"NOT_FOUND");
        assertEquals(before,phishing_simulation.com.phishing_simulation_system.support.TwoOrganizationFixture.snapshot(data.factory));
        assertEquals(202,assigned.call("POST",path,body,assigned.csrf).statusCode());
        error(assigned.call("POST",path,body,assigned.csrf),409,"CONFLICT");
        assertEquals(0,new phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.JpaDurableWorkRepository(tx).jobs(scope).getFirst().attempts());
    }
}
