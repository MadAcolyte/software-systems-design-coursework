package phishing_simulation.com.phishing_simulation_system.feasibility;

import com.google.gson.JsonObject;
import java.util.List;

/** Test-only seam: default tests use deterministic fakes and never contact Gmail. */
interface GmailProofTransport {
    String mailbox() throws Exception;
    byte[] raw(String id) throws Exception;
    JsonObject message(String id) throws Exception;
    JsonObject send(byte[] raw, String thread) throws Exception;
    List<String> lookup(String rfcId) throws Exception;
    List<String> threadMessages(String thread) throws Exception;
    List<String> from(String address) throws Exception;
}
