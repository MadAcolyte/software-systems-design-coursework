package phishing_simulation.com.phishing_simulation_system.backend.gmail;

import org.junit.jupiter.api.Test;
import phishing_simulation.com.phishing_simulation_system.service.messaging.GmailSender;
import static org.junit.jupiter.api.Assertions.*;

class FakeProviderConfigurationTest {
    @Test void fakeReceiptsAreStableSyntheticAndPreserveThreading() throws Exception {
        var sender = new FakeProviderConfiguration().fakeSender();
        var initial = new GmailSender.Request("sender@example.invalid", "recipient@example.invalid",
                "unused", "<test@example.invalid>", null, null, null);
        var receipt = sender.send(initial);
        assertEquals(receipt, sender.send(initial));
        assertTrue(receipt.gmailId().startsWith("fake-"));
        assertEquals(initial.messageId(), receipt.observedMessageId());
        var reply = sender.send(new GmailSender.Request(initial.mailboxId(), initial.recipient(), "unused",
                "<reply@example.invalid>", receipt.threadId(), initial.messageId(), initial.messageId()));
        assertEquals(receipt.threadId(), reply.threadId());
    }
}
