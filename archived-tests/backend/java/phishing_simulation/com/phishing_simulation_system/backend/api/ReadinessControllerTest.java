package phishing_simulation.com.phishing_simulation_system.backend.api;

import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import phishing_simulation.com.phishing_simulation_system.backend.scheduling.PendingWorkScheduler;
import java.lang.reflect.Proxy;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class ReadinessControllerTest {
    @Test void unavailableDatabaseReturns503WithoutPrivateDetails() {
        var factory = (EntityManagerFactory) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{EntityManagerFactory.class}, (proxy, method, args) -> {
                    throw new IllegalStateException("private database credentials");
                });
        var controller = new ReadinessController(factory,
                new StaticListableBeanFactory().getBeanProvider(PendingWorkScheduler.class));
        var response = controller.ready();
        assertEquals(503, response.getStatusCode().value());
        assertEquals(Map.of("status", "DOWN"), response.getBody());
    }
}
