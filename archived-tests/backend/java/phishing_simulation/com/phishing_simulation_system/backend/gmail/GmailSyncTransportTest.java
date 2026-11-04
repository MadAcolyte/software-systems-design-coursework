package phishing_simulation.com.phishing_simulation_system.backend.gmail;

import org.junit.jupiter.api.Test;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class GmailSyncTransportTest {
    final OAuthGmailTransportTest.RecordingClient http = new OAuthGmailTransportTest.RecordingClient();
    final OAuthGmailTransport transport = new OAuthGmailTransport(http,"client","secret","refresh",Clock.systemUTC());
    static final String BASE = "/gmail/v1/users/me/";
    void response(String path, String json) { http.bodies.put(BASE+path,json); }
    @Test void fullSyncKeepsOriginalAnchorAcrossRestartAndIncludesArchivedMail() throws Exception {
        response("profile","{\"emailAddress\":\"sender@example.invalid\",\"historyId\":\"10\"}");
        response("messages","{\"messages\":[{\"id\":\"one\"}],\"nextPageToken\":\"page+two\"}");
        response("messages/one","{\"id\":\"one\",\"threadId\":\"thread\",\"raw\":\"Ym9keQ\",\"labelIds\":[]}");
        var first = transport.sync(null);
        assertEquals("FULL:10:page+two",first.nextCursor());
        assertFalse(first.complete());
        assertEquals("body",new String(first.messages().getFirst().raw(),java.nio.charset.StandardCharsets.UTF_8));
        response("profile","{\"historyId\":\"99\"}");
        response("messages","{}");
        var restarted = new OAuthGmailTransport(http,"client","secret","refresh",Clock.systemUTC());
        assertEquals("HISTORY:10",restarted.sync(first.nextCursor()).nextCursor());
        String url = http.requests.getLast().uri().toString();
        assertTrue(url.contains("includeSpamTrash=true")); assertFalse(url.contains("INBOX"));
        assertTrue(url.contains("pageToken=page%2Btwo"));
        assertEquals(1,http.requests.stream().filter(r -> r.uri().getPath().endsWith("/profile")).count());
    }
    @Test void historyPagesKeepStartIdAndDeduplicateMessageAddedIds() throws Exception {
        response("history","{\"historyId\":\"30\",\"nextPageToken\":\"next\",\"history\":[{\"messagesAdded\":[{\"message\":{\"id\":\"one\"}},{\"message\":{\"id\":\"one\"}}]}]}");
        response("messages/one","{\"id\":\"one\",\"threadId\":\"thread\",\"raw\":\"Ym9keQ\"}");
        var first = transport.sync("HISTORY:10");
        assertEquals(1,first.messages().size()); assertEquals("HISTORY:10:next",first.nextCursor());
        response("history","{\"historyId\":\"31\"}");
        var last = transport.sync(first.nextCursor());
        assertEquals("HISTORY:31",last.nextCursor()); assertTrue(last.complete());
        assertTrue(http.requests.getLast().uri().getQuery().contains("startHistoryId=10"));
        assertTrue(http.requests.getLast().uri().getQuery().contains("pageToken=next"));
    }
    @Test void onlyHistory404ExpiresCursorAndFetch404DoesNot() throws Exception {
        for (int status : List.of(401,403,429)) {
            http.statuses.put(BASE+"history",status);
            assertThrows(GmailTransport.Rejected.class,() -> transport.sync("HISTORY:10"));
        }
        http.statuses.put(BASE+"history",404);
        assertThrows(ExpiredGmailCursorException.class,() -> transport.sync("HISTORY:10"));
        http.statuses.put(BASE+"history",200);
        response("history","{\"historyId\":\"30\",\"history\":[{\"messagesAdded\":[{\"message\":{\"id\":\"one\"}}]}]}");
        http.statuses.put(BASE+"messages/one",404);
        assertThrows(GmailTransport.Rejected.class,() -> transport.sync("HISTORY:10"));
    }
    @Test void wrongOAuthAccountFailsBeforeReadingOrAdvancing() {
        assertThrows(IllegalStateException.class,() ->
                GmailInboundConfiguration.account("reporter@example.invalid",transport).transport().sync(null));
        assertEquals(2,http.requests.size()); // token + profile only
    }
}
