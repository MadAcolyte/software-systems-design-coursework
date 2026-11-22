package com.dev.backend.tracking;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/**
 * Public landing endpoint for the per-participant tracking link. Visiting it records the click and
 * returns the awareness page. It is unauthenticated because the recipient opens it straight from the
 * email; the opaque token is the only thing tying a visit to a participant.
 */
@RestController
public class LandingController {
    private final ClickTrackingService clickTracking;

    public LandingController(ClickTrackingService clickTracking) {
        this.clickTracking = clickTracking;
    }

    @GetMapping(value = "/landing/{token}", produces = MediaType.TEXT_HTML_VALUE)
    public String landing(@PathVariable("token") String token) {
        clickTracking.recordClick(token);
        return AwarenessPage.html();
    }
}
