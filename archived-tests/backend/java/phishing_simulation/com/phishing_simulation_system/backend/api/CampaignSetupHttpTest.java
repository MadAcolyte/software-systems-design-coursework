package phishing_simulation.com.phishing_simulation_system.backend.api;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.*;
import phishing_simulation.com.phishing_simulation_system.domain.campaign.*;
import phishing_simulation.com.phishing_simulation_system.domain.identity.*;
import phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.JpaUnitOfWork;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static phishing_simulation.com.phishing_simulation_system.backend.api.SessionHttpTest.*;

/** Actual cookie/CSRF HTTP requests against migrated disposable H2 A/B data. */
class CampaignSetupHttpTest {
    @BeforeAll static void startServer() { SessionHttpTest.start(); }
    @AfterAll static void stopServer() { SessionHttpTest.close(); }
    Client manager(String org) throws Exception { Client c = new Client(); c.login(org, "manager"); return c; }
    JsonNode get(Client c, String path) throws Exception {
        var response = c.call("GET", path, null, null);
        assertEquals(200, response.statusCode(), response.body());
        return JSON.readTree(response.body());
    }
    Map<String,Object> input(Client c) throws Exception {
        return new LinkedHashMap<>(Map.of("name", "HTTP draft", "templateId", get(c,"/api/templates").get(0).get("id").asLong(),
                "analystId", get(c,"/api/users?role=CYBERSECURITY_ANALYST").get(0).get("id").asLong(),
                "startsAt", "2030-01-01T08:00:00Z", "endsAt", "2030-01-01T09:00:00Z",
                "employeeIds", List.of(get(c,"/api/users?role=EMPLOYEE").get(0).get("id").asLong())));
    }
    JsonNode create(Client c, Map<String,Object> input) throws Exception {
        var response = c.call("POST", "/api/campaigns", JSON.writeValueAsString(input), c.csrf);
        assertEquals(201, response.statusCode(), response.body());
        JsonNode result = JSON.readTree(response.body());
        assertEquals("/api/campaigns/" + result.get("id"), response.headers().firstValue("Location").orElseThrow());
        return result;
    }
    @Test void ownedDraftCrudAndSafeSelectionDtos() throws Exception {
        Client a = manager("a"), b = manager("b");
        var templates = get(a,"/api/templates");
        assertFalse(templates.get(0).get("scenario").asText().isBlank());
        assertFalse(templates.get(0).get("persona").asText().isBlank());
        assertEquals(0, get(a,"/api/users?role=EMPLOYEE&search=not-present").size());
        var request = input(a);
        JsonNode created = create(a,request);
        String path = "/api/campaigns/" + created.get("id");
        assertEquals(created, get(a,path));
        assertTrue(get(a,"/api/campaigns").toString().contains("HTTP draft"));
        assertFalse(get(b,"/api/campaigns").toString().contains("HTTP draft"));
        request.put("name", "Updated draft");
        request.put("employeeIds", List.of(get(a,"/api/users?role=EMPLOYEE").get(1).get("id").asLong()));
        var updated = a.call("PUT",path,JSON.writeValueAsString(request),a.csrf);
        assertEquals(200,updated.statusCode(),updated.body());
        assertEquals("Updated draft",get(a,path).get("name").asText());
        for (String secret : List.of("password", "bodyHtml", "trackingToken", "hibernateLazyInitializer", "seedKey")) {
            assertFalse(updated.body().contains(secret));
            assertFalse(templates.toString().contains(secret));
            assertFalse(get(a,"/api/users?role=EMPLOYEE").toString().contains(secret));
        }
        assertEquals(204,a.call("DELETE",path,null,a.csrf).statusCode());
        error(a.call("GET",path,null,null),404,"NOT_FOUND");
    }
    @Test void foreignSelectionsRollbackCreateAndReplacement() throws Exception {
        Client a = manager("a"), b = manager("b");
        Map<String,Object> own = input(a), foreign = input(b);
        JsonNode created = create(a,own);
        String path = "/api/campaigns/" + created.get("id");
        long before = data.count("Campaign");
        for (String field : List.of("templateId","analystId","employeeIds")) {
            var invalid = new LinkedHashMap<>(own);
            invalid.put(field, foreign.get(field));
            if (field.equals("employeeIds")) invalid.put(field, List.of(
                    ((List<?>)own.get(field)).getFirst(), ((List<?>)foreign.get(field)).getFirst()));
            error(a.call("POST","/api/campaigns",JSON.writeValueAsString(invalid),a.csrf),404,"NOT_FOUND");
            error(a.call("PUT",path,JSON.writeValueAsString(invalid),a.csrf),404,"NOT_FOUND");
            assertEquals(created,get(a,path));
            assertEquals(before,data.count("Campaign"));
        }
        for (String method : List.of("GET","PUT","DELETE"))
            error(b.call(method,path,method.equals("PUT") ? JSON.writeValueAsString(foreign) : null,b.csrf),404,"NOT_FOUND");
        assertEquals(created,get(a,path));
        a.call("DELETE",path,null,a.csrf);
    }
    @Test void invalidFieldsAndInactiveSelectionsAreUseful() throws Exception {
        Client a = manager("a"); var valid = input(a);
        JsonNode created = create(a,valid); String path = "/api/campaigns/" + created.get("id");
        var invalidValues = new LinkedHashMap<String,Object>();
        invalidValues.put("name", " "); invalidValues.put("employeeIds", List.of());
        invalidValues.put("startsAt","2020-01-01T00:00:00Z");
        invalidValues.put("endsAt","2029-01-01T00:00:00Z");
        invalidValues.put("templateId", null);
        invalidValues.put("analystId", ((List<?>)valid.get("employeeIds")).getFirst());
        for (var entry : invalidValues.entrySet()) {
            var invalid = new LinkedHashMap<>(valid); invalid.put(entry.getKey(),entry.getValue());
            JsonNode e = error(a.call("PUT",path,JSON.writeValueAsString(invalid),a.csrf),400,"INVALID_FIELDS");
            assertTrue(e.get("fieldErrors").has(entry.getKey()));
            assertEquals(created,get(a,path));
        }
        for (Object participants : Arrays.asList(null, List.of(valid.get("analystId")), Arrays.asList((Object)null))) {
            var invalid = new LinkedHashMap<>(valid); invalid.put("employeeIds", participants);
            var response = a.call("PUT",path,JSON.writeValueAsString(invalid),a.csrf);
            assertEquals(participants instanceof List<?> ids && ids.stream().anyMatch(Objects::isNull) ? 404 : 400,
                    response.statusCode(),response.body());
            assertEquals(created,get(a,path));
        }
        var duplicate = new LinkedHashMap<>(valid);
        Object employee = ((List<?>)valid.get("employeeIds")).getFirst();
        duplicate.put("employeeIds",List.of(employee,employee));
        error(a.call("POST","/api/campaigns",JSON.writeValueAsString(duplicate),a.csrf),400,"INVALID_FIELDS");
        var work = new JpaUnitOfWork(data.factory);
        work.inTransaction(em -> { em.find(User.class,employee).disableAccount(); return null; });
        try {
            assertFalse(get(a,"/api/users?role=EMPLOYEE").toString().contains("\"id\":"+employee+","));
            assertTrue(error(a.call("PUT",path,JSON.writeValueAsString(valid),a.csrf),400,"INVALID_FIELDS")
                    .get("fieldErrors").has("employeeIds"));
            assertEquals(created,get(a,path));
        } finally {
            work.inTransaction(em -> { em.find(User.class,employee).setAccountStatus(AccountStatus.ACTIVE); return null; });
            a.call("DELETE",path,null,a.csrf);
        }
    }
    @Test void sameOrganizationOwnershipAndAssignmentAreEnforced() throws Exception {
        var work = new JpaUnitOfWork(data.factory);
        work.inTransaction(em -> {
            Organization org = em.createQuery("from Organization where code = 'a'",Organization.class).getSingleResult();
            for (UserRole role : List.of(UserRole.CYBERSECURITY_MANAGER, UserRole.CYBERSECURITY_ANALYST)) {
                String name = role == UserRole.CYBERSECURITY_MANAGER ? "othermanager" : "otheranalyst";
                User user = new User(org,name,"Fixture",name+"@a.example.invalid",
                        new phishing_simulation.com.phishing_simulation_system.service.auth.PasswordHasher()
                                .hash("fixture-password".toCharArray()), role,
                        phishing_simulation.com.phishing_simulation_system.support.TwoOrganizationFixture.NOW,AccountStatus.ACTIVE);
                user.verifyEmail(phishing_simulation.com.phishing_simulation_system.support.TwoOrganizationFixture.NOW);
                em.persist(user);
            }
            return null;
        });
        Client a = manager("a"), otherManager = new Client(), otherAnalyst = new Client();
        otherManager.login("a","othermanager"); otherAnalyst.login("a","otheranalyst");
        var request = input(a); JsonNode created = create(a,request);
        String path = "/api/campaigns/"+created.get("id");
        for (Client other : List.of(otherManager,otherAnalyst)) {
            assertEquals(0,get(other,"/api/campaigns").size());
            error(other.call("GET",path,null,null),403,"FORBIDDEN");
            error(other.call("PUT",path,JSON.writeValueAsString(request),other.csrf),403,"FORBIDDEN");
            error(other.call("DELETE",path,null,other.csrf),403,"FORBIDDEN");
        }
        assertEquals(created,get(a,path));
        a.call("DELETE",path,null,a.csrf);
    }
    @Test void onlyDraftsMutateAndOnlyAuthorizedActorsRead() throws Exception {
        Client a = manager("a"), analyst = new Client(), employee = new Client();
        analyst.login("a","analyst"); employee.login("b","employee1");
        var request = input(a); JsonNode created = create(a,request);
        String path = "/api/campaigns/" + created.get("id");
        assertEquals(created,get(analyst,path));
        assertTrue(get(analyst,"/api/campaigns").toString().contains("HTTP draft"));
        for (String method : List.of("POST","PUT","DELETE"))
            error(analyst.call(method,method.equals("POST") ? "/api/campaigns" : path,
                    method.equals("DELETE") ? null : JSON.writeValueAsString(request),analyst.csrf),403,"FORBIDDEN");
        error(employee.call("GET",path,null,null),403,"FORBIDDEN");
        error(analyst.call("GET","/api/templates",null,null),403,"FORBIDDEN");
        error(a.call("GET","/api/users?role=CYBERSECURITY_MANAGER",null,null),400,"INVALID_FIELDS");
        var work = new JpaUnitOfWork(data.factory);
        for (CampaignStatus status : List.of(CampaignStatus.ACTIVE,CampaignStatus.PAUSED,CampaignStatus.COMPLETED)) {
            work.inTransaction(em -> { em.find(Campaign.class,created.get("id").asLong()).setStatus(status); return null; });
            error(a.call("PUT",path,JSON.writeValueAsString(request),a.csrf),409,"CONFLICT");
            error(a.call("DELETE",path,null,a.csrf),409,"CONFLICT");
            assertEquals(status.name(),get(a,path).get("status").asText());
        }
    }
}

