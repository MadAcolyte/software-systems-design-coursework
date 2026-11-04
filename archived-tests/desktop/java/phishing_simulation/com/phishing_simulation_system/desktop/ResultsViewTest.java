package phishing_simulation.com.phishing_simulation_system.desktop;

import phishing_simulation.com.phishing_simulation_system.desktop.client.DesktopClient;
import phishing_simulation.com.phishing_simulation_system.desktop.client.DesktopSession;
import phishing_simulation.com.phishing_simulation_system.desktop.client.FakeDesktopClient;

import phishing_simulation.com.phishing_simulation_system.desktop.results.ResultsController;

import javafx.application.Platform;
import javafx.scene.control.*;
import javafx.scene.layout.StackPane;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import phishing_simulation.com.phishing_simulation_system.desktop.api.*;
import phishing_simulation.com.phishing_simulation_system.desktop.api.ExecutionDto.*;
import phishing_simulation.com.phishing_simulation_system.desktop.api.HistoryDto.*;
import phishing_simulation.com.phishing_simulation_system.fxcontrollers.common.ViewLoader;
import static org.junit.jupiter.api.Assertions.*;

class ResultsViewTest {
    StackPane root=new StackPane();
    static void fx(Runnable r) throws Exception { var t=new FutureTask<Void>(() -> {r.run();return null;}); Platform.runLater(t); t.get(10,TimeUnit.SECONDS); }
    Button button(String id) { return (Button)root.lookup("#"+id); }
    @SuppressWarnings("unchecked") <T> TableView<T> table(String id) { return (TableView<T>)root.lookup("#"+id); }
    @SuppressWarnings("unchecked") ListView<Work> work() { return (ListView<Work>)root.lookup("#workList"); }
    @SuppressWarnings("unchecked") ComboBox<CampaignDto> campaigns() { return (ComboBox<CampaignDto>)root.lookup("#campaignFilterComboBox"); }
    String text(String id) { return ((TextArea)root.lookup("#"+id)).getText(); }
    static Participant participant(long id) { return new Participant(id,10,3,"ACTIVE","UNDETERMINED",null,null); }
    void open(DesktopSession s) {
        try { ViewLoader.show(root,"/mvp/results-view.fxml",ResultsController.class,() -> new ResultsController(s)); }
        catch(Exception e) { throw new RuntimeException(e); }
    }
    @Test void analystHistoryRetryStaleResponsesAndManagerPolicy() throws Exception {
        Platform.startup(() -> Platform.setImplicitExit(false));
        Api api=new Api(); DesktopSession session=new DesktopSession(() -> api,Platform::runLater);
        javafx.stage.Stage[] stage={null};
        try {
            fx(() -> session.login("a","","")); fx(() -> { open(session); stage[0]=new javafx.stage.Stage(); stage[0].setScene(new javafx.scene.Scene(root,1200,850)); stage[0].show(); });
            api.complete("/api/campaigns",new CampaignDto[]{AssignedSimulationsViewTest.campaign(10,"ACTIVE")});
            fx(() -> campaigns().getSelectionModel().selectFirst());
            api.page();
            fx(() -> {
                assertTrue(((Label)root.lookup("#summaryLabel")).getText().contains("Successful detection: 1"));
                assertEquals("5", ((Label)root.lookup("#targetedValueLabel")).getText());
                assertEquals("1", ((Label)root.lookup("#successfulValueLabel")).getText());
                var outcomes = ((javafx.scene.chart.PieChart)root.lookup("#outcomePieChart")).getData();
                assertEquals(5, outcomes.size());
                assertTrue(outcomes.stream().anyMatch(d -> d.getName().equals("Cancelled") && d.getPieValue()==1));
                assertTrue(outcomes.stream().anyMatch(d -> d.getName().equals("Undetermined") && d.getPieValue()==1));
                assertEquals("Simulation Results", ((Label)root.lookup("#pageTitleLabel")).getText());
                table("participantsTable").getSelectionModel().selectFirst();
            });
            // Switch participant while all five reads are outstanding; discarded history must stay invisible.
            Call old=api.last("/api/results/21/conversation");
            fx(() -> table("participantsTable").getSelectionModel().select(1));
            api.history(21,"OLD PRIVATE CONTENT",false); api.history(22,"<script>employee input</script>",true);
            fx(() -> {
                assertFalse(text("timelineText").contains("OLD PRIVATE")); assertTrue(text("timelineText").contains("<script>employee input</script>"));
                assertTrue(text("reportsText").contains("WRONG_ATTACHMENT")); assertFalse(text("reportsText").contains("other participant"));
                work().getSelectionModel().select(1); assertFalse(button("retryButton").isVisible());
                work().getSelectionModel().selectFirst(); assertTrue(button("retryButton").isVisible()); assertTrue(button("retryButton").isDisabled());
                ((TextField)root.lookup("#retryReason")).setText("Provider repaired");
                button("retryButton").fire(); button("retryButton").fire(); assertEquals(1,api.commands());
            });
            assertEquals(Map.of("reason","Provider repaired"),api.last("/api/results/22/ai-work/ai/retry").body);
            api.last("/api/results/22/ai-work/ai/retry").result.complete(null);
            fx(() -> {}); api.complete("/api/campaigns",new CampaignDto[]{AssignedSimulationsViewTest.campaign(10,"ACTIVE")}); api.page(); api.history(22,"retained after queued retry",true);
            fx(() -> {
                assertTrue(text("timelineText").contains("retained after queued retry"));
                assertTrue(((Label)root.lookup("#messageLabel")).getText().contains("not a delivery receipt"));
                work().getSelectionModel().selectFirst(); ((TextField)root.lookup("#retryReason")).setText("Provider repaired again");
                button("retryButton").fire(); button("retryButton").fire(); assertEquals(2,api.commands());
            });
            api.last("/api/results/22/ai-work/ai/retry").result.completeExceptionally(new ApiException(409,"CONFLICT","No longer eligible",Map.of(),"ref"));
            fx(() -> {}); api.complete("/api/campaigns",new CampaignDto[]{AssignedSimulationsViewTest.campaign(10,"ACTIVE")}); api.page(); api.history(22,"retained input",false);
            fx(() -> { assertEquals(2,api.commands()); assertTrue(text("timelineText").contains("retained input")); work().getSelectionModel().selectFirst(); assertFalse(button("retryButton").isVisible()); button("refreshButton").fire(); });
            api.complete("/api/campaigns",new CampaignDto[]{AssignedSimulationsViewTest.campaign(10,"ACTIVE")});
            api.page();
            api.last("/api/results/22/conversation").result.completeExceptionally(
                    new ApiException(503,"UNAVAILABLE","History unavailable",Map.of(),null));
            api.history(22,"unavailable detail",false);
            fx(() -> {
                assertEquals("5", ((Label)root.lookup("#targetedValueLabel")).getText());
                assertEquals(2, table("participantsTable").getItems().size());
                assertFalse(button("refreshButton").isDisabled());
                assertFalse(button("retryButton").isVisible());
                assertTrue(((Label)root.lookup("#messageLabel")).getText().contains("History unavailable"));
                button("refreshButton").fire();
            });
            Call pending=api.last("/api/campaigns");
            fx(session::logout); pending.result.complete(new CampaignDto[]{AssignedSimulationsViewTest.campaign(10,"ACTIVE")});
            fx(() -> {
                assertTrue(campaigns().getItems().isEmpty()); assertEquals("",text("timelineText"));
                assertEquals("-", ((Label)root.lookup("#targetedValueLabel")).getText());
                assertTrue(((javafx.scene.chart.PieChart)root.lookup("#outcomePieChart")).getData().isEmpty());
            });
            // A new organization/manager session can read participant summaries only.
            api.role="CYBERSECURITY_MANAGER";
            fx(() -> session.login("b","","")); fx(() -> open(session));
            api.complete("/api/campaigns",new CampaignDto[]{AssignedSimulationsViewTest.campaign(10,"ACTIVE")});
            fx(() -> campaigns().getSelectionModel().selectFirst()); api.page();
            long before=api.calls.size(); fx(() -> table("participantsTable").getSelectionModel().selectFirst());
            assertEquals(before,api.calls.size());
            fx(() -> {
                assertNull(root.lookup("#analystDetails")); assertNull(root.lookup("#timelineText"));
                assertEquals("Results and Statistics", ((Label)root.lookup("#pageTitleLabel")).getText());
                assertEquals(1, ((SplitPane)root.lookup("#resultsSplitPane")).getItems().size());
            });
            fx(() -> button("refreshButton").fire());
            api.last("/api/campaigns").result.completeExceptionally(new ApiException(0,"UNAVAILABLE","Unavailable",Map.of(),null));
            fx(() -> { assertFalse(button("refreshButton").isDisabled()); assertTrue(table("participantsTable").getItems().isEmpty()); button("refreshButton").fire(); });
            api.complete("/api/campaigns",new CampaignDto[0]);
            fx(() -> assertTrue(campaigns().getItems().isEmpty()));
            assertTrue(old.result.isDone());
        } finally { fx(() -> { session.close(); if (stage[0]!=null) stage[0].close(); }); Platform.exit(); }
    }
    static class Call {
        final String method,path; final Object body; final CompletableFuture<Object> result=new CompletableFuture<>();
        Call(String method,String path,Object body) {this.method=method;this.path=path;this.body=body;}
    }
    static class Api implements DesktopClient {
        String role="CYBERSECURITY_ANALYST";
        List<Call> calls=new CopyOnWriteArrayList<>();
        public CompletionStage<SessionDto> login(String o,String e,String p) {return CompletableFuture.completedFuture(FakeDesktopClient.view(o,role));}
        public CompletionStage<SessionDto> currentSession() {return login("a","","");}
        public CompletionStage<Void> logout() {return CompletableFuture.completedFuture(null);}
        public void close() {}
        @SuppressWarnings("unchecked") public <T> CompletionStage<T> request(String m,String p,Object b,Class<T> t) {var c=new Call(m,p,b);calls.add(c);return (CompletionStage<T>)(CompletionStage<?>)c.result;}
        Call last(String p) {return calls.stream().filter(c -> c.path.equals(p)).reduce((a,b) -> b).orElseThrow(() -> new AssertionError(p));}
        long commands() {return calls.stream().filter(c -> c.method.equals("POST")).count();}
        void complete(String p,Object value) throws Exception {
            fx(() -> {});
            Call call=p.startsWith("/api/reports/")?calls.stream().filter(c -> c.path.equals(p)&&!c.result.isDone()).findFirst().orElseThrow():last(p);
            call.result.complete(value); fx(() -> {});
        }
        void page() throws Exception {
            complete("/api/campaigns/10/summary",new Summary(5,3,1,1,1,1,1,1,1,1));
            complete("/api/campaigns/10/results?afterId=0&limit=100",new Participants(List.of(participant(21),participant(22)),false));
        }
        void history(long id,String content,boolean retry) throws Exception {
            String p="/api/results/"+id;
            if (last(p).result.isCancelled()) return;
            complete(p,participant(id));
            complete(p+"/conversation",new Messages(List.of(new Message("m","INBOUND","EMPLOYEE",content,"READY","GMAIL",null,"2026-10-22T07:00:00Z",null,1,null)),false));
            complete(p+"/events",new Events(List.of(new Event(2,"2026-10-22T07:00:00Z","REPORT","IGNORED","LATE_ACTION")),false));
            complete(p+"/work",new Works(List.of(new Work("ai","AI","FAILED",1,"AI_PROCESSING_PROBLEM",new Retry(retry,retry?"ELIGIBLE":"TERMINAL"),null,0,null),
                    new Work("uncertain","DELIVERY","UNCERTAIN",1,"DELIVERY_PROBLEM",new Retry(false,"UNCERTAIN"),"NO_MATCH",1,null)),false));
            complete("/api/reports/rejected?campaignId=10",new Reports(List.of(new Report("r",id,"reporter","message","out","WRONG_ATTACHMENT",null,2L),
                    new Report("foreign",99,"other participant",null,null,"reason",null,null)),false));
        }
    }
}
