package phishing_simulation.com.phishing_simulation_system.backend.tracking;

import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * Fixed classpath HTML has no model, substitutions, links, scripts or external assets.
 */
@RestController
public final class PublicClickController {
    private final PublicClickService clicks;
    private final String education;
    private final String notFound;

    public PublicClickController(PublicClickService clicks) throws IOException {
        this.clicks = clicks;
        education = load("education");
        notFound = load("not-found");
    }

    private static String load(String name) throws IOException {
        return new ClassPathResource("tracking/" + name + ".html").getContentAsString(StandardCharsets.UTF_8);
    }

    private static ResponseEntity<String> page(int status, String body) {
        return ResponseEntity.status(status)
                .contentType(new MediaType("text", "html", StandardCharsets.UTF_8))
                .header("Cache-Control", "no-store")
                .header("Referrer-Policy", "no-referrer")
                .header("Content-Security-Policy", "default-src 'none'; style-src 'unsafe-inline'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'")
                .header("X-Content-Type-Options", "nosniff")
                .header("X-Frame-Options", "DENY")
                .header("X-Robots-Tag", "noindex, nofollow, noarchive")
                .body(body);
    }

    @GetMapping("/t/{token}")
    ResponseEntity<String> click(@PathVariable("token") String token) {
        return clicks.record(token) ? page(200, education) : page(404, notFound);
    }

    // Spring normally delegates HEAD to GET; only an actual GET registers an observation.
    @RequestMapping(value = "/t/{token}", method = RequestMethod.HEAD)
    ResponseEntity<String> head() {
        return page(405, "");
    }
}
