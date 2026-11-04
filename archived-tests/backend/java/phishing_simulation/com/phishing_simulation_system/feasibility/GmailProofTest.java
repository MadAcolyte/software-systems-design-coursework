package phishing_simulation.com.phishing_simulation_system.feasibility;

import com.google.gson.*;
import jakarta.mail.*;
import jakarta.mail.internet.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class GmailProofTest {
    static final String SENDER="sender@example.invalid", REPORTER="reports@example.invalid", PARTICIPANT="participant@example.invalid";
    @TempDir Path root;
    Fake sending = new Fake(SENDER), reporting = new Fake(REPORTER);
    GmailProof proof() throws Exception { return new GmailProof(root,sending,reporting,SENDER,REPORTER,PARTICIPANT); }
    Properties state() throws Exception {
        var p = new Properties(); try (var in = Files.newInputStream(root.resolve("run.properties"))) { p.load(in); } return p;
    }
    void save(Properties p) throws Exception { try (var out=Files.newOutputStream(root.resolve("run.properties"))) { p.store(out,"test"); } }
    String actual(String kind) throws Exception { return state().getProperty(kind+".observedRfc"); }
    String subject() throws Exception { return state().getProperty("subject"); }
    void employee(String reference) throws Exception {
        sending.add("employee",plain(PARTICIPANT,SENDER,"Re: "+subject(),"<employee@example.invalid>",reference,"Employee reply"),false);
    }
    void reports() throws Exception {
        for (String kind : List.of("initial","reply")) {
            byte[] attached=sending.raw(state().getProperty(kind+".gmail"));
            reporting.add(kind+"-report",report(PARTICIPANT,attached),false);
        }
    }
    @ParameterizedTest @ValueSource(booleans={false,true})
    void completesConversationAndReportsWithPreservedOrRewrittenIds(boolean rewrite) throws Exception {
        sending.rewrite=rewrite;
        proof().run("initial");
        String chosen=state().getProperty("initial.rfc");
        assertEquals(!rewrite,chosen.equals(actual("initial")));
        assertThrows(IllegalStateException.class,() -> proof().run("initial"));
        employee(actual("initial"));
        proof().run("collect");
        proof().run("reply");
        var reply=ReportMime.parse(sending.raw(state().getProperty("reply.gmail")));
        assertEquals("<employee@example.invalid>",ReportMime.header(reply,"In-Reply-To"));
        assertTrue(GmailProof.references(reply).contains(actual("initial")));
        reports(); proof().run("collect"); proof().run("lookup"); proof().run("verify");
        var p=state(); assertEquals("PASS",p.getProperty("liveGate"));
        assertEquals(Boolean.toString(!rewrite),p.getProperty("initial.idPreserved"));
        assertEquals(Boolean.toString(!rewrite),p.getProperty("reply.idPreserved"));
        assertEquals(chosen,p.getProperty("initial.rfc"));
        assertEquals("true",p.getProperty("initial.lookup")); assertEquals("true",p.getProperty("reply.reported"));
        assertEquals(2,sending.sends);
        proof().run("collect"); assertEquals(2,sending.sends);
    }
    @Test void upgradesExistingReceiptWithoutReplacingChosenIdentityOrSendingAgain() throws Exception {
        proof().run("initial");
        var p=state(); String chosen=p.getProperty("initial.rfc"), observed=p.getProperty("initial.observedRfc");
        p.remove("initial.idPreserved"); save(p);
        proof().run("refresh"); proof().run("lookup");
        assertEquals(chosen,state().getProperty("initial.rfc")); assertEquals(observed,actual("initial"));
        assertEquals("false",state().getProperty("initial.idPreserved")); assertEquals(1,sending.sends);
    }
    @Test void uncertainRewrittenSendCannotBeRedispatchedOrResolvedByEmptySearch() throws Exception {
        sending.loseReceipt=true;
        assertThrows(IOException.class,() -> proof().run("initial"));
        assertEquals("UNCERTAIN",state().getProperty("initial.delivery"));
        assertNull(state().getProperty("initial.gmail"));
        proof().run("lookup"); proof().run("refresh");
        assertEquals("UNCERTAIN",state().getProperty("initial.delivery"));
        assertNull(state().getProperty("initial.lookup"));
        assertThrows(IllegalStateException.class,() -> proof().run("initial"));
        assertThrows(IllegalStateException.class,() -> proof().run("verify"));
        assertEquals(1,sending.sends);
    }
    @Test void preservedIdWithLostReceiptCanBeReconciledOnlyByExactPositiveEvidence() throws Exception {
        sending.rewrite=false; sending.loseReceipt=true;
        assertThrows(IOException.class,() -> proof().run("initial"));
        proof().run("lookup");
        assertEquals("SENT",state().getProperty("initial.delivery"));
        assertEquals("true",state().getProperty("initial.lookup"));
        assertEquals("true",state().getProperty("initial.idPreserved"));
        assertEquals(1,sending.sends);
    }
    @Test void rejectsChosenIdReplyAndReportWhenProviderRewroteIt() throws Exception {
        proof().run("initial");
        String chosen=state().getProperty("initial.rfc"); employee(chosen);
        proof().run("collect"); assertNull(state().getProperty("employee.gmail"));
        assertThrows(IllegalStateException.class,() -> proof().run("reply","employee"));
        byte[] invented=plain(SENDER,PARTICIPANT,subject(),chosen,null,"Original content");
        reporting.add("wrong-id",report(PARTICIPANT,invented),false);
        assertThrows(IllegalStateException.class,() -> proof().run("report","wrong-id"));
        reporting.add("wrong-reporter",report("foreign@example.invalid",sending.raw(state().getProperty("initial.gmail"))),false);
        assertThrows(IllegalStateException.class,() -> proof().run("report","wrong-reporter"));
        assertNull(state().getProperty("initial.reported")); assertEquals(1,sending.sends);
    }
    @Test void receiptRefreshRejectsChangedContentOrChangedObservedId() throws Exception {
        proof().run("initial");
        var p=state(); String id=p.getProperty("initial.gmail"); byte[] original=sending.raw(id);
        sending.data.put(id,new String(original,StandardCharsets.UTF_8).replace("Controlled feasibility exercise.","Tampered content.").getBytes(StandardCharsets.UTF_8));
        assertThrows(IllegalStateException.class,() -> proof().run("refresh"));
        var message=ReportMime.parse(original); message.setHeader("Message-ID","<changed@example.invalid>");
        sending.data.put(id,bytes(message));
        assertThrows(IllegalStateException.class,() -> proof().run("refresh"));
        assertEquals(p.getProperty("initial.observedRfc"),actual("initial")); assertEquals(1,sending.sends);
    }
    @Test void duplicateExactSearchIsAmbiguousAndSubjectMatchAloneCannotResolve() throws Exception {
        proof().run("initial");
        String id=state().getProperty("initial.gmail");
        proof().run("lookup"); assertEquals("true",state().getProperty("initial.lookup"));
        sending.add("duplicate",sending.raw(id),true);
        assertThrows(IllegalStateException.class,() -> proof().run("lookup"));
        assertNull(state().getProperty("initial.lookup"));
        sending.data.remove("duplicate"); sending.metadata.remove("duplicate");
        sending.searchOverride=List.of("unrelated");
        sending.add("unrelated",plain(SENDER,PARTICIPANT,subject(),"<wrong@example.invalid>",null,"Body"),true);
        proof().run("lookup"); assertNull(state().getProperty("initial.lookup"));
        assertEquals(1,sending.sends);
    }
    static byte[] plain(String from,String to,String subject,String id,String references,String body) {
        return ("From: "+from+"\r\nTo: "+to+"\r\nSubject: "+subject+"\r\nMessage-ID: "+id+"\r\n"
                +(references==null?"":"References: "+references+"\r\nIn-Reply-To: "+references+"\r\n")
                +"MIME-Version: 1.0\r\nContent-Type: text/plain; charset=UTF-8\r\n\r\n"+body).getBytes(StandardCharsets.UTF_8);
    }
    static byte[] report(String from,byte[] attached) {
        return ("From: "+from+"\r\nTo: "+REPORTER+"\r\nMessage-ID: <report-"+UUID.randomUUID()+"@example.invalid>\r\n"
                +"MIME-Version: 1.0\r\nContent-Type: multipart/mixed; boundary=proof\r\n\r\n"
                +"--proof\r\nContent-Type: message/rfc822\r\nContent-Disposition: attachment; filename=original.eml\r\n\r\n"
                +new String(attached,StandardCharsets.UTF_8)+"\r\n--proof--\r\n").getBytes(StandardCharsets.UTF_8);
    }
    static byte[] bytes(MimeMessage message) throws Exception {
        var out=new ByteArrayOutputStream(); message.writeTo(out); return out.toByteArray();
    }
    static final class Fake implements GmailProofTransport {
        final String account;
        final Map<String,byte[]> data=new LinkedHashMap<>();
        final Map<String,JsonObject> metadata=new LinkedHashMap<>();
        boolean rewrite=true,loseReceipt;
        int sends;
        List<String> searchOverride;
        Fake(String account) { this.account=account; }
        public String mailbox() { return account; }
        public byte[] raw(String id) { return data.get(id); }
        public JsonObject message(String id) { return metadata.get(id); }
        void add(String id,byte[] raw,boolean sent) {
            data.put(id,raw); var meta=new JsonObject(); meta.addProperty("id",id); meta.addProperty("threadId","thread");
            var labels=new JsonArray(); if(sent) labels.add("SENT"); meta.add("labelIds",labels); metadata.put(id,meta);
        }
        public JsonObject send(byte[] raw,String thread) throws Exception {
            String id="send-"+(++sends); var m=ReportMime.parse(raw);
            if(rewrite) m.setHeader("Message-ID","<provider-"+sends+"@mail.gmail.com>");
            add(id,bytes(m),true);
            if(loseReceipt) throw new IOException("Simulated disconnect after acceptance");
            return metadata.get(id).deepCopy();
        }
        public List<String> lookup(String rfc) throws Exception {
            if(searchOverride!=null) return searchOverride;
            var result=new ArrayList<String>();
            for(var entry:data.entrySet()) if(ReportMime.messageId(ReportMime.parse(entry.getValue())).equals(rfc)) result.add(entry.getKey());
            return result;
        }
        public List<String> threadMessages(String thread) { return List.copyOf(data.keySet()); }
        public List<String> from(String address) { return List.copyOf(data.keySet()); }
    }
}
