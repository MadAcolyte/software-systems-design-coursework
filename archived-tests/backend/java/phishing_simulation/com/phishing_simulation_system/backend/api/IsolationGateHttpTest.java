package phishing_simulation.com.phishing_simulation_system.backend.api;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.*;
import org.springframework.context.annotation.*;
import phishing_simulation.com.phishing_simulation_system.service.campaign.InitialJobHandoff;
import phishing_simulation.com.phishing_simulation_system.support.TwoOrganizationFixture;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;
import static phishing_simulation.com.phishing_simulation_system.backend.api.SessionHttpTest.*;

/** Mandatory HTTP isolation matrix. Each denied request must preserve every business row. */
class IsolationGateHttpTest {
    static final AtomicInteger intents = new AtomicInteger();
    @Configuration(proxyBeanMethods = false)
    static class IntentProbe {
        @Bean InitialJobHandoff isolationIntentProbe() {
            return (scope, campaign, now) -> intents.incrementAndGet();
        }
    }
    @BeforeAll static void startServer() { SessionHttpTest.start(); data.addSameEmailManagers(); }
    @AfterAll static void stopServer() { SessionHttpTest.close(); }
    Client login(String org, String user) throws Exception { Client c = new Client(); c.login(org,user); return c; }
    JsonNode get(Client c, String path) throws Exception {
        var response = c.call("GET",path,null,null);
        assertEquals(200,response.statusCode(),response.body()); return JSON.readTree(response.body());
    }
    Map<String,Object> input(Client c) throws Exception { return new CampaignSetupHttpTest().input(c); }
    long campaign(Client c) throws Exception { return get(c,"/api/campaigns").get(0).get("id").asLong(); }
    void rejected(Client c, String method, String path, Object body, int status, String code, String... headers) throws Exception {
        var before = TwoOrganizationFixture.snapshot(data.factory); int outgoing = intents.get();
        JsonNode failure = error(c.call(method,path,body == null ? null : JSON.writeValueAsString(body),c.csrf,headers),status,code);
        assertEquals(Set.of("code","message","correlationId"), fieldNames(failure));
        if (status == 404) assertEquals("Resource not found",failure.get("message").asText());
        assertEquals(before,TwoOrganizationFixture.snapshot(data.factory),method+" "+path);
        assertEquals(outgoing,intents.get(),"Rejected operation reached outgoing-work handoff");
    }
    Set<String> fieldNames(JsonNode node) { Set<String> names = new HashSet<>(); node.fieldNames().forEachRemaining(names::add); return names; }

    @Test void everyForeignMissingAndUnauthenticatedRoutePreservesBothOrganizations() throws Exception {
        Client a = login("a","manager"), b = login("b","manager"), analyst = login("a","analyst"), anonymous = new Client();
        for (Client owner : List.of(a,b)) {
            Client other = owner == a ? b : a;
            for (String list : List.of("/api/users?role=EMPLOYEE","/api/users?role=CYBERSECURITY_ANALYST","/api/templates","/api/campaigns")) {
                Set<Long> ownIds = new HashSet<>(); get(owner,list).forEach(row -> ownIds.add(row.get("id").asLong()));
                get(other,list).forEach(row -> assertFalse(ownIds.contains(row.get("id").asLong())));
                rejected(anonymous,"GET",list,null,401,"SESSION_EXPIRED");
            }
            for (long id : List.of(campaign(other),999999L)) {
                String path = "/api/campaigns/"+id;
                for (String method : List.of("GET","PUT","DELETE"))
                    rejected(owner,method,path,method.equals("PUT") ? input(owner) : null,404,"NOT_FOUND");
            }
        }
        long foreign = campaign(b), own = campaign(a);
        for (String command : List.of("start","pause","resume","complete")) {
            for (long id : List.of(foreign,999999L))
                rejected(analyst,"POST","/api/campaigns/"+id+"/"+command,null,404,"NOT_FOUND");
            rejected(a,"POST","/api/campaigns/"+own+"/"+command,null,403,"FORBIDDEN");
            rejected(anonymous,"POST","/api/campaigns/"+own+"/"+command,null,401,"SESSION_EXPIRED");
        }
        rejected(anonymous,"GET","/api/campaigns/"+own,null,401,"SESSION_EXPIRED");
        for (String method : List.of("POST","PUT","DELETE"))
            rejected(anonymous,method,method.equals("POST") ? "/api/campaigns" : "/api/campaigns/"+own,
                    method.equals("DELETE") ? null : input(a),401,"SESSION_EXPIRED");
    }

    @Test void nestedSelectionsNeverPartiallyCreateOrReplaceTargets() throws Exception {
        Client a = login("a","manager"), b = login("b","manager");
        Map<String,Object> own = input(a), foreign = input(b);
        long id = campaign(a);
        List<Map<String,Object>> attacks = new ArrayList<>();
        for (String field : List.of("templateId","analystId","employeeIds")) {
            for (Object invalid : List.of(foreign.get(field),field.equals("employeeIds") ? List.of(999999L) : 999999L)) {
                var attack = new LinkedHashMap<>(own); attack.put(field,invalid); attacks.add(attack);
            }
        }
        for (boolean reverse : List.of(false,true)) {
            var attack = new LinkedHashMap<>(own);
            Object x = ((List<?>)own.get("employeeIds")).getFirst(), y = ((List<?>)foreign.get("employeeIds")).getFirst();
            attack.put("employeeIds",reverse ? List.of(y,x) : List.of(x,y)); attacks.add(attack);
        }
        attacks.add(foreign);
        for (var attack : attacks) {
            rejected(a,"POST","/api/campaigns",attack,404,"NOT_FOUND");
            rejected(a,"PUT","/api/campaigns/"+id,attack,404,"NOT_FOUND");
        }
    }

    @Test void wrongRolesAndUnassignedActorsCannotMutateOrReadPrivateCampaigns() throws Exception {
        Client owner = login("a","manager"), analyst = login("a","analyst"), employee = login("b","employee1");
        new phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.JpaUnitOfWork(data.factory).inTransaction(em -> {
            var original = em.createQuery("from User where email='analyst@a.example.invalid'",
                    phishing_simulation.com.phishing_simulation_system.domain.identity.User.class).getSingleResult();
            var other = new phishing_simulation.com.phishing_simulation_system.domain.identity.User(original.getOrganization(),
                    "Unassigned", "Analyst", "gateanalyst@a.example.invalid", original.getPasswordHash(), original.getUserRole(),
                    TwoOrganizationFixture.NOW, original.getAccountStatus());
            other.verifyEmail(TwoOrganizationFixture.NOW); em.persist(other); return null;
        });
        Client unassigned = login("a","gateanalyst");
        String path = "/api/campaigns/"+campaign(owner);
        var request = input(owner);
        for (Client c : List.of(analyst,employee)) {
            for (String list : List.of("/api/templates","/api/users?role=EMPLOYEE"))
                rejected(c,"GET",list,null,403,"FORBIDDEN");
            for (String method : List.of("POST","PUT","DELETE"))
                rejected(c,method,method.equals("POST") ? "/api/campaigns" : path,
                        method.equals("DELETE") ? null : request,403,"FORBIDDEN");
        }
        for (Client c : List.of(unassigned,employee)) {
            rejected(c,"GET",path,null,403,"FORBIDDEN");
            for (String command : List.of("start","pause","resume","complete"))
                rejected(c,"POST",path+"/"+command,null,403,"FORBIDDEN");
        }
    }

    @Test void acceptedStartReachesHandoffButRejectedTransitionsNeverDo() throws Exception {
        Client owner = login("a","manager"), analyst = login("a","analyst");
        var request = input(owner);
        request.put("startsAt","2026-10-21T12:01:00Z"); request.put("endsAt","2026-10-21T13:00:00Z");
        var created = new CampaignSetupHttpTest().create(owner,request);
        String path = "/api/campaigns/"+created.get("id").asLong();
        for (String command : List.of("pause","resume","complete"))
            rejected(analyst,"POST",path+"/"+command,null,409,"CONFLICT");
        int before = intents.get();
        for (String command : List.of("start","pause","resume","complete")) {
            var response = analyst.call("POST",path+"/"+command,null,analyst.csrf);
            assertEquals(200,response.statusCode(),response.body());
            assertEquals(before+1,intents.get(),"Only accepted start invokes handoff");
            rejected(analyst,"POST",path+"/"+command,null,409,"CONFLICT");
            rejected(owner,"PUT",path,request,409,"CONFLICT");
            rejected(owner,"DELETE",path,null,409,"CONFLICT");
        }
    }

    @Test void forgedOrganizationCannotChangeScopeAndConcurrentSameEmailSessionsStayIndependent() throws Exception {
        Client a = new Client(), b = new Client();
        for (var entry : Map.of("a",a,"b",b).entrySet()) {
            String org = entry.getKey(); Client c = entry.getValue();
            var response = c.call("POST","/api/session/login",JSON.writeValueAsString(Map.of(
                    "organizationCode",org,"email","shared@example.invalid","password","password-"+org)),null);
            assertEquals(200,response.statusCode(),response.body()); c.csrf = JSON.readTree(response.body()).get("csrfToken").asText();
        }
        JsonNode identityA = get(a,"/api/session"), identityB = get(b,"/api/session");
        assertEquals(identityA.get("user").get("fullName"),identityB.get("user").get("fullName"));
        assertNotEquals(identityA.get("user").get("userId"),identityB.get("user").get("userId"));
        assertNotEquals(a.cookie(),b.cookie());
        var before = TwoOrganizationFixture.snapshot(data.factory);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var barrier = new CyclicBarrier(2);
            List<Future<Void>> futures = new ArrayList<>();
            for (Client c : List.of(a,b)) futures.add(executor.submit(() -> {
                barrier.await(10,TimeUnit.SECONDS);
                JsonNode expected = c == a ? identityA : identityB;
                String foreignOrg = (c == a ? identityB : identityA).get("user").get("organizationId").asText();
                for (int i=0;i<8;i++) {
                    var response = c.call("GET","/api/session",null,null,"X-Organization-Id",foreignOrg);
                    assertEquals(200,response.statusCode()); assertEquals(expected,JSON.readTree(response.body()));
                    assertEquals(0,get(c,"/api/campaigns").size());
                }
                return null;
            }));
            for (var future : futures) future.get(30,TimeUnit.SECONDS);
        }
        assertEquals(before,TwoOrganizationFixture.snapshot(data.factory));
        Client owner = login("a","manager"), foreignOwner = login("b","manager");
        var forged = input(owner); forged.put("organizationId",identityB.get("user").get("organizationId").asLong());
        forged.put("organizationCode","b");
        var foreignInput = input(foreignOwner);
        foreignInput.put("organizationId",identityB.get("user").get("organizationId").asLong());
        rejected(owner,"POST","/api/campaigns",foreignInput,404,"NOT_FOUND",
                "X-Organization-Id",identityB.get("user").get("organizationId").asText());
        var created = owner.call("POST","/api/campaigns",JSON.writeValueAsString(forged),owner.csrf,
                "X-Organization-Id",identityB.get("user").get("organizationId").asText());
        assertEquals(201,created.statusCode(),created.body());
        String path = "/api/campaigns/"+JSON.readTree(created.body()).get("id").asLong();
        rejected(foreignOwner,"GET",path,null,404,"NOT_FOUND");
        assertEquals(204,owner.call("DELETE",path,null,owner.csrf).statusCode());
        var state = TwoOrganizationFixture.snapshot(data.factory);
        error(a.call("POST","/api/session/logout",null,b.csrf),403,"CSRF_INVALID");
        assertEquals(state,TwoOrganizationFixture.snapshot(data.factory));
        assertEquals(204,a.call("POST","/api/session/logout",null,a.csrf).statusCode());
        assertEquals(identityB,get(b,"/api/session"));
    }
}
