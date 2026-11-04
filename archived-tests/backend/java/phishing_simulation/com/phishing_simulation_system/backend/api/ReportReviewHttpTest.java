package phishing_simulation.com.phishing_simulation_system.backend.api;

import org.junit.jupiter.api.*;
import phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.JpaUnitOfWork;
import static org.junit.jupiter.api.Assertions.*;
import static phishing_simulation.com.phishing_simulation_system.backend.api.SessionHttpTest.*;

class ReportReviewHttpTest {
    @BeforeAll static void startServer() { SessionHttpTest.start(); }
    @AfterAll static void stopServer() { SessionHttpTest.close(); }
    @Test void reviewRequiresSessionAssignedAnalystAndOrganization() throws Exception {
        long campaign=new JpaUnitOfWork(data.factory).read(em -> em.createQuery(
                "select c.id from Campaign c where c.organization.code='a'",Long.class).getSingleResult());
        String path="/api/campaigns/"+campaign+"/reports";
        var anonymous=new Client(); error(anonymous.call("GET",path,null,null),401,"SESSION_EXPIRED");
        var assigned=new Client(); assigned.login("a","analyst");
        var response=assigned.call("GET",path,null,null);
        assertEquals(200,response.statusCode()); assertEquals("[]",response.body());
        var foreign=new Client(); foreign.login("b","analyst");
        error(foreign.call("GET",path,null,null),404,"NOT_FOUND");
        var manager=new Client(); manager.login("a","manager");
        error(manager.call("GET",path,null,null),403,"FORBIDDEN");
        error(assigned.call("GET","/api/reports",null,null),404,"NOT_FOUND");
    }
}
