package phishing_simulation.com.phishing_simulation_system.feasibility;

import com.google.gson.*;
import jakarta.mail.*;
import jakarta.mail.internet.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;

/**
 * Manual controlled-account spike. Never discovered by Surefire and never wired into App.
 * Private run state/raw files stay under ignored target/.
 */
public final class GmailProof {
    private final Path root;
    private final Path stateFile;
    private final GmailProofTransport sending, reporting;
    private final String sender, reporter, participant;
    private final Properties state = new Properties();
    GmailProof(Path root, GmailProofTransport sending, GmailProofTransport reporting,
               String sender, String reporter, String participant) throws Exception {
        this.root = root;
        this.stateFile = root.resolve("run.properties");
        this.sending = sending; this.reporting = reporting;
        this.sender = address(sender); this.reporter = address(reporter); this.participant = address(participant);
        require(Set.of(sender.toLowerCase(Locale.ROOT),reporter.toLowerCase(Locale.ROOT),participant.toLowerCase(Locale.ROOT)).size() == 3,
                "Three distinct controlled accounts required");
        Files.createDirectories(root);
        if (Files.exists(stateFile)) try (InputStream in = Files.newInputStream(stateFile)) { state.load(in); }
    }
    public static void main(String[] args) throws Exception {
        if (args.length == 0) throw new IllegalArgumentException("Use check, initial, refresh, collect, inspect <id>, reply [id], report <id>, lookup, verify");
        // Validate every required input before contacting Google or sending anything.
        for (String name : List.of("GMAIL_CLIENT_ID", "GMAIL_CLIENT_SECRET", "GMAIL_SENDER_REFRESH_TOKEN",
                "GMAIL_REPORT_REFRESH_TOKEN", "GMAIL_SENDER", "GMAIL_REPORTER", "GMAIL_PARTICIPANT"))
            GmailProofApi.env(name);
        if (!"YES".equals(System.getenv("GMAIL_PROOF_CONTROLLED_ACCOUNTS")))
            throw new IllegalStateException("BLOCKED live gate: set GMAIL_PROOF_CONTROLLED_ACCOUNTS=YES for owned accounts");
        new GmailProof(Path.of("target/gmail-proof"),new GmailProofApi("GMAIL_SENDER"),new GmailProofApi("GMAIL_REPORT"),
                GmailProofApi.env("GMAIL_SENDER"),GmailProofApi.env("GMAIL_REPORTER"),GmailProofApi.env("GMAIL_PARTICIPANT")).run(args);
    }
    void run(String... args) throws Exception {
        require(args.length > 0,"A command is required");
        require(sender.equalsIgnoreCase(sending.mailbox()), "Sender token/mailbox mismatch");
        require(reporter.equalsIgnoreCase(reporting.mailbox()), "Reporting token/mailbox mismatch");
        // Prevent accidentally switching participants/mailboxes within one proof run.
        bind("sender", sender); bind("reporter", reporter); bind("participant", participant);
        save();
        switch (args[0]) {
            case "check" -> System.out.println("OAuth profiles verified; live conversation gate still pending.");
            case "refresh" -> refresh();
            case "collect" -> {
                refresh();
                collectEmployee();
                collectReports();
            }
            case "initial" -> {
                require(!state.containsKey("initial.rfc"), "Initial already attempted; reconcile it; use a new run only deliberately");
                String id = "<gmail-proof-" + UUID.randomUUID() + "@example.invalid>";
                state.setProperty("subject", "Controlled Gmail proof " + UUID.randomUUID());
                send(sending, "initial", sender, participant, id, null, null);
            }
            case "inspect" -> {
                require(args.length == 2, "inspect requires Gmail message ID");
                capture(sending, "inspected", args[1]);
            }
            case "reply" -> {
                require(args.length <= 2 && state.containsKey("initial.gmail"), "reply requires a confirmed initial message");
                require(!state.containsKey("reply.rfc"), "Reply already attempted; reconcile before another send");
                String employeeGmailId = args.length == 2 ? args[1] : state.getProperty("employee.gmail");
                require(employeeGmailId != null,"Run collect after the participant replies, or supply an employee Gmail ID");
                byte[] raw = sending.raw(employeeGmailId);
                MimeMessage employee = ReportMime.parse(raw);
                JsonObject meta = sending.message(employeeGmailId);
                require(participant.equalsIgnoreCase(ReportMime.sender(employee)), "Employee sender mismatch");
                require(meta.get("threadId").getAsString().equals(state.getProperty("initial.thread")), "Employee thread mismatch");
                require(references(employee).contains(observed("initial")), "Employee lacks actual initial reference");
                require(normalSubject(employee.getSubject()).equals(normalSubject(state.getProperty("subject"))), "Employee subject mismatch");
                capture(sending, "employee", employeeGmailId);
                String id = "<gmail-proof-" + UUID.randomUUID() + "@example.invalid>";
                send(sending, "reply", sender, participant, id, state.getProperty("initial.thread"), employee);
            }
            case "report" -> {
                require(args.length == 2, "report requires reporting-mailbox Gmail message ID");
                byte[] raw = reporting.raw(args[1]);
                ReportMime.Report report = ReportMime.extract(raw);
                boolean matched = false;
                for (String kind : List.of("initial", "reply")) {
                    String id = state.getProperty(kind + ".observedRfc");
                    if (id != null && report.correlates(participant, id)) {
                        capture(reporting, kind + "-report", args[1]);
                        state.setProperty(kind + ".reported", "true");
                        matched = true;
                    }
                }
                require(matched, "Rejected report: outer reporter or embedded ID does not match");
            }
            case "lookup" -> {
                for (String kind : List.of("initial", "reply")) {
                    // Known provider IDs are authoritative for correlation. Without a receipt /
                    // observed header, search only the immutable chosen ID; absence stays uncertain.
                    String id = state.getProperty(kind + ".observedRfc",state.getProperty(kind + ".rfc"));
                    if (id == null) continue;
                    state.remove(kind + ".lookup");
                    save(); // a failed/ambiguous recheck must not leave an old successful lookup flag
                    List<String> matches = sending.lookup(id);
                    System.out.println(kind + ": " + matches.size() + " search candidates (empty is not failure evidence)");
                    List<String> exact = new ArrayList<>();
                    for (String candidate : matches) {
                        MimeMessage message = ReportMime.parse(sending.raw(candidate));
                        JsonObject meta = sending.message(candidate);
                        if (ReportMime.messageId(message).equals(id) && matchesSent(kind,message,meta))
                            exact.add(candidate);
                    }
                    require(exact.size() <= 1, "Multiple exact sent matches; manual reconciliation required");
                    if (exact.size() == 1) {
                        String receiptId = state.getProperty(kind + ".gmail");
                        require(receiptId == null || receiptId.equals(exact.getFirst()),"Lookup conflicts with the saved receipt");
                        capture(sending, kind, exact.getFirst());
                        state.setProperty(kind + ".lookup", "true");
                        state.setProperty(kind + ".delivery", "SENT");
                    }
                }
            }
            case "verify" -> {
                refresh();
                for (String kind : List.of("initial", "employee", "reply")) {
                    require(state.containsKey(kind + ".gmail"), "Missing " + kind);
                    require(state.getProperty(kind + ".thread").equals(state.getProperty("initial.thread")), "Conversation split");
                }
                for (String kind : List.of("initial", "reply")) {
                    require("true".equals(state.getProperty(kind + ".reported")), "Missing " + kind + " report");
                    require("true".equals(state.getProperty(kind + ".lookup")), "Missing exact sent lookup: " + kind);
                    require("SENT".equals(state.getProperty(kind + ".delivery")),"Missing confirmed send: " + kind);
                    require(state.containsKey(kind + ".rfc") && state.containsKey(kind + ".idPreserved"),"Missing ID-rewrite observation: " + kind);
                    observed(kind);
                }
                String employeeId = state.getProperty("employee.observedRfc");
                require(state.getProperty("reply.inReplyTo").trim().equals(employeeId), "Application In-Reply-To mismatch");
                require(state.getProperty("reply.references").contains(employeeId)
                        && state.getProperty("reply.references").contains(observed("initial")),
                        "Application References missing conversation IDs");
                state.setProperty("verifiedAtUtc", java.time.Instant.now().toString());
                state.setProperty("liveGate", "PASS");
                System.out.println("PASS live gate: conversation, chosen/observed ID evidence, exact lookup, both attached reports.");
            }
            default -> throw new IllegalArgumentException("Unknown command");
        }
        save();
    }
    private void bind(String key, String value) {
        require(!state.containsKey(key) || state.getProperty(key).equalsIgnoreCase(value), "Run account changed: " + key);
        state.setProperty(key, value);
    }
    private String observed(String kind) {
        String id = state.getProperty(kind + ".observedRfc");
        require(id != null && !id.isBlank(),"Missing provider RFC Message-ID; run refresh first: " + kind);
        return id;
    }
    private void refresh() throws Exception {
        for (String kind : List.of("initial","reply")) {
            String receipt = state.getProperty(kind + ".gmail");
            if (receipt != null) capture(sending,kind,receipt);
        }
    }
    private boolean matchesSent(String kind, MimeMessage message, JsonObject meta) throws Exception {
        if (!meta.has("labelIds") || !meta.getAsJsonArray("labelIds").contains(new JsonPrimitive("SENT"))
                || !sender.equalsIgnoreCase(ReportMime.sender(message))
                || !normalSubject(message.getSubject()).equals(normalSubject(state.getProperty("subject")))) return false;
        Address[] recipients = message.getRecipients(Message.RecipientType.TO);
        if (recipients == null || recipients.length != 1 || !(recipients[0] instanceof InternetAddress to)
                || !participant.equalsIgnoreCase(to.getAddress())) return false;
        String thread = state.getProperty(kind + ".thread");
        if (thread != null && !thread.equals(meta.get("threadId").getAsString())) return false;
        MimeMessage outgoing = ReportMime.parse(Files.readAllBytes(root.resolve(kind + "-outgoing.eml")));
        // A matching subject or rewritten ID alone is not delivery evidence.
        return message.isMimeType("text/plain") && outgoing.isMimeType("text/plain")
                && canonicalBody(message).equals(canonicalBody(outgoing))
                && references(message).equals(references(outgoing));
    }
    private static String canonicalBody(MimeMessage message) throws Exception {
        return ((String)message.getContent()).replace("\r\n","\n").replaceAll("\\n+$","");
    }
    private void collectEmployee() throws Exception {
        String thread = state.getProperty("initial.thread");
        require(thread != null,"Missing initial receipt");
        String parent = observed("initial");
        List<String> matches = new ArrayList<>();
        for (String id : sending.threadMessages(thread)) {
            MimeMessage m = ReportMime.parse(sending.raw(id));
            if (participant.equalsIgnoreCase(ReportMime.sender(m)) && references(m).contains(parent)
                    && normalSubject(m.getSubject()).equals(normalSubject(state.getProperty("subject")))
                    && thread.equals(sending.message(id).get("threadId").getAsString())) matches.add(id);
        }
        require(matches.size() <= 1,"Multiple employee replies; select the intended Gmail ID explicitly");
        if (matches.isEmpty()) System.out.println("WAITING: participant reply in the existing conversation.");
        else capture(sending,"employee",matches.getFirst());
    }
    private void collectReports() throws Exception {
        int rejected = 0;
        for (String gmail : reporting.from(participant)) {
            ReportMime.Report report;
            try { report = ReportMime.extract(reporting.raw(gmail)); }
            catch (MessagingException invalid) { rejected++; continue; }
            boolean matched = false;
            for (String kind : List.of("initial","reply")) {
                String actual = state.getProperty(kind + ".observedRfc");
                if (actual != null && report.correlates(participant,actual)) {
                    if (!"true".equals(state.getProperty(kind + ".reported"))) {
                        capture(reporting,kind + "-report",gmail);
                        state.setProperty(kind + ".reported","true");
                    }
                    matched = true;
                }
            }
            if (!matched) rejected++;
        }
        for (String kind : List.of("initial","reply"))
            if (!"true".equals(state.getProperty(kind + ".reported"))) System.out.println("WAITING: attached " + kind + " report.");
        if (rejected > 0) System.out.println("Unmatched/malformed reports not accepted: " + rejected);
    }
    private void send(GmailProofTransport api, String kind, String from, String to, String id,
                      String thread, MimeMessage parent) throws Exception {
        MimeMessage message = new MimeMessage(Session.getInstance(new Properties()));
        message.setFrom(new InternetAddress(from, true));
        message.setRecipient(Message.RecipientType.TO, new InternetAddress(to, true));
        message.setSubject(state.getProperty("subject"), "UTF-8");
        message.setText("Controlled feasibility exercise. Please reply and forward as attachment to the controlled reporting mailbox.", "UTF-8");
        if (parent != null) {
            message.setHeader("In-Reply-To", ReportMime.messageId(parent));
            message.setHeader("References", String.join(" ", references(parent)) + " " + ReportMime.messageId(parent));
        }
        message.saveChanges();
        message.setHeader("Message-ID", id);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        message.writeTo(out);
        state.setProperty(kind + ".rfc", id);
        state.setProperty(kind + ".delivery", "UNCERTAIN");
        Files.write(root.resolve(kind + "-outgoing.eml"), out.toByteArray());
        save(); // stable ID/content survive a failed or uncertain call; no automatic send retry
        JsonObject receipt = api.send(out.toByteArray(), thread);
        state.setProperty(kind + ".gmail", receipt.get("id").getAsString());
        state.setProperty(kind + ".thread", receipt.get("threadId").getAsString());
        state.setProperty(kind + ".delivery", "SENT");
        save(); // retain receipt even if subsequent retrieval fails
        capture(api, kind, receipt.get("id").getAsString());
    }
    private void capture(GmailProofTransport api, String kind, String id) throws Exception {
        byte[] raw = api.raw(id);
        MimeMessage message = ReportMime.parse(raw);
        JsonObject meta = api.message(id);
        String actual = ReportMime.messageId(message);
        if (kind.equals("initial") || kind.equals("reply")) {
            require(matchesSent(kind,message,meta),"Saved outgoing content/receipt does not match provider message");
            String previous = state.getProperty(kind + ".observedRfc");
            require(previous == null || previous.equals(actual),"Previously observed RFC Message-ID changed");
            state.setProperty(kind + ".idPreserved",Boolean.toString(actual.equals(state.getProperty(kind + ".rfc"))));
        }
        state.setProperty(kind + ".mailbox", api.mailbox());
        state.setProperty(kind + ".gmail", id);
        state.setProperty(kind + ".thread", meta.get("threadId").getAsString());
        state.setProperty(kind + ".observedRfc", actual);
        state.setProperty(kind + ".references", ReportMime.header(message, "References"));
        state.setProperty(kind + ".inReplyTo", ReportMime.header(message, "In-Reply-To"));
        Files.write(root.resolve(kind + "-raw.eml"), raw);
        Files.write(root.resolve(kind + "-sanitized.eml"), ReportMime.sanitize(raw));
        save();
        System.out.println("Captured " + kind + " privately under target/gmail-proof; sanitized fixture generated.");
    }
    static Set<String> references(MimeMessage message) throws Exception {
        Set<String> ids = new LinkedHashSet<>();
        var matcher = java.util.regex.Pattern.compile("<[^<>\\s]+>").matcher(
                ReportMime.header(message, "References") + " " + ReportMime.header(message, "In-Reply-To"));
        while (matcher.find()) ids.add(matcher.group());
        return ids;
    }
    private static String normalSubject(String value) {
        return value == null ? "" : value.replaceFirst("(?i)^(re:\\s*)+", "").trim();
    }
    private static String address(String value) throws Exception {
        InternetAddress address = new InternetAddress(value, true);
        address.validate();
        require(value.equals(address.getAddress()), "Use bare mailbox addresses");
        return value;
    }
    private static void require(boolean condition, String reason) {
        if (!condition) throw new IllegalStateException(reason);
    }
    private void save() throws Exception {
        Path temp = root.resolve("run.properties.tmp");
        try (OutputStream out = Files.newOutputStream(temp)) { state.store(out, "PRIVATE controlled Gmail proof"); }
        Files.move(temp, stateFile, StandardCopyOption.REPLACE_EXISTING);
        // Shareable observation table uses deterministic aliases, never mailbox addresses or tokens.
        Properties safe = new Properties();
        for (String key : state.stringPropertyNames()) {
            String value = state.getProperty(key);
            if (key.equals("liveGate") || key.equals("verifiedAtUtc") || key.endsWith(".delivery") || key.endsWith(".reported") || key.endsWith(".lookup") || key.endsWith(".idPreserved"))
                safe.setProperty(key, value);
            else if (!key.equals("subject")) {
                if (key.endsWith(".references") || key.endsWith(".inReplyTo")) {
                    var matcher = java.util.regex.Pattern.compile("<[^<>\\s]+>").matcher(value);
                    List<String> ids = new ArrayList<>();
                    while (matcher.find()) ids.add(ReportMime.aliasId(matcher.group()));
                    safe.setProperty(key, String.join(" ", ids));
                } else safe.setProperty(key, ReportMime.aliasId(value));
            }
        }
        try (OutputStream out = Files.newOutputStream(root.resolve("sanitized-observations.properties"))) {
            safe.store(out, "Sanitized observations; no PASS unless verify completed");
        }
    }
}
