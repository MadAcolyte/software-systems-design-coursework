package phishing_simulation.com.phishing_simulation_system.desktop;

import phishing_simulation.com.phishing_simulation_system.desktop.client.DesktopClient;
import phishing_simulation.com.phishing_simulation_system.desktop.client.DesktopSession;
import phishing_simulation.com.phishing_simulation_system.desktop.shell.MainForm;
import phishing_simulation.com.phishing_simulation_system.desktop.client.FakeDesktopClient;

import phishing_simulation.com.phishing_simulation_system.desktop.assignedsimulations.AssignedSimulationsController;

import javafx.application.Platform;
import javafx.scene.control.*;
import javafx.scene.layout.StackPane;
import org.junit.jupiter.api.Test;
import phishing_simulation.com.phishing_simulation_system.desktop.api.*;
import phishing_simulation.com.phishing_simulation_system.desktop.api.ExecutionDto.*;
import phishing_simulation.com.phishing_simulation_system.fxcontrollers.common.ViewLoader;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

/** Adapted assigned simulation checks against the production FXML and asynchronous wire DTOs. */
class AssignedSimulationsViewTest {
    final StackPane root=new StackPane();
    javafx.stage.Stage stage;
    static void fx(Runnable action) throws Exception {
        var task=new FutureTask<Void>(() -> { action.run(); return null; });
        Platform.runLater(task); task.get(10,TimeUnit.SECONDS);
    }
    Button button(String id) { return (Button)root.lookup("#"+id); }
    String label(String id) { return ((Label)root.lookup("#"+id)).getText(); }
    @SuppressWarnings("unchecked") TableView<CampaignDto> table() { return (TableView<CampaignDto>)root.lookup("#assignmentsTableView"); }
    @SuppressWarnings("unchecked") TableView<Participant> participants() { return (TableView<Participant>)root.lookup("#participantsTableView"); }
    static CampaignDto campaign(long id,String state) {
        return new CampaignDto(id,"Campaign "+id,state,1,2,1,"2026-10-22T06:00:00Z","2026-10-22T14:00:00Z",
                "2026-10-21T00:00:00Z",List.of(3L,4L,5L),state.equals("COMPLETED")?"2026-10-22T10:00:00Z":null,
                state.equals("COMPLETED")?"ADMINISTRATIVE_COMPLETION":null);
    }
    void actions(boolean start,boolean pause,boolean resume,boolean complete) {
        assertEquals(!start,button("startButton").isDisabled());
        assertEquals(!pause,button("pauseButton").isDisabled());
        assertEquals(!resume,button("resumeButton").isDisabled());
        assertEquals(!complete,button("completeButton").isDisabled());
    }
    void confirmation(ButtonType choice) {
        Platform.runLater(() -> List.copyOf(javafx.stage.Window.getWindows()).forEach(w -> {
            if (w.getScene()!=null && w.getScene().getRoot() instanceof DialogPane dialog) {
                assertTrue(dialog.getContentText().contains("administratively cancelled"));
                ((Button)dialog.lookupButton(choice)).fire();
            }
        }));
        button("completeButton").fire();
    }
    @Test void statesProgressConflictsBusyPaginationAndDisposal() throws Exception {
        Platform.startup(() -> Platform.setImplicitExit(false));
        Api api=new Api();
        DesktopSession session=new DesktopSession(() -> api,Platform::runLater);
        AssignedSimulationsController controller=new AssignedSimulationsController(session);
        try {
            fx(() -> session.login("a","analyst","secret"));
            fx(() -> {
                try { ViewLoader.show(root,"/mvp/assignedSimulations-view.fxml",AssignedSimulationsController.class,() -> controller); }
                catch (Exception e) { throw new RuntimeException(e); }
                stage=new javafx.stage.Stage(); stage.setScene(new javafx.scene.Scene(root,1200,850)); stage.show();
                actions(false,false,false,false);
                assertTrue(button("refreshButton").isDisabled());
                assertTrue(label("organizationLabel").contains("Organization: a"));
            });
            api.rows(campaign(10,"DRAFT"),campaign(11,"PAUSED"));
            fx(() -> {
                actions(false,false,false,false);
                ((TextField)root.lookup("#assignmentSearchField")).setText("11");
                assertEquals(1, table().getItems().size());
                assertEquals(11, table().getItems().getFirst().id());
                ((TextField)root.lookup("#assignmentSearchField")).clear();
                @SuppressWarnings("unchecked") var filter=(ComboBox<String>)root.lookup("#statusFilterComboBox");
                filter.setValue("DRAFT");
                assertEquals(1, table().getItems().size());
                assertEquals(10, table().getItems().getFirst().id());
                filter.setValue("All statuses");
                assertEquals("2 assignments", label("assignmentCountLabel"));
                table().getSelectionModel().selectFirst();
            });
            Call stale=api.last("GET","/api/campaigns/10");
            fx(() -> table().getSelectionModel().select(1));
            stale.complete(campaign(10,"ACTIVE"));
            api.details(campaign(11,"PAUSED"),false,false,true,true);
            fx(() -> {
                actions(false,false,true,true); assertTrue(label("detailLabel").contains("Campaign 11"));
                assertFalse(button("nextButton").isDisabled());
                ((TextField)root.lookup("#assignmentSearchField")).setText("no matching campaign");
                assertTrue(participants().getItems().isEmpty());
                assertTrue(button("nextButton").isDisabled());
                ((TextField)root.lookup("#assignmentSearchField")).clear();
                assertTrue(button("nextButton").isDisabled());
                table().getSelectionModel().selectFirst();
            });
            api.details(campaign(10,"DRAFT"),true,false,false,false);
            fx(() -> {
                actions(true,false,false,false);
                assertTrue(label("snapshotLabel").contains("Draft template preview"));
                assertTrue(label("detailLabel").contains("09:00:00"));
                button("startButton").fire(); button("startButton").fire();
                assertEquals(1,api.commands()); actions(false,false,false,false);
                assertTrue(table().isDisabled());
                assertTrue(button("nextButton").isDisabled());
            });
            // Pending requests leave FX responsive. Success must reload backend progress.
            api.last("POST","/api/campaigns/10/start").complete(campaign(10,"ACTIVE"));
            api.rows(campaign(10,"ACTIVE"));
            fx(() -> actions(false,false,false,false));
            api.details(campaign(10,"ACTIVE"),false,true,false,true);
            fx(() -> {
                actions(false,true,false,true);
                assertTrue(label("snapshotLabel").contains("Recorded template snapshot"));
                assertTrue(label("progressLabel").contains("Confirmed initial sends: 1 / 3"));
                assertTrue(label("progressLabel").contains("AI failure: 1"));
                assertTrue(label("progressLabel").contains("Uncertain delivery: 1"));
                assertEquals(1d/3,((ProgressBar)root.lookup("#deliveryProgress")).getProgress(),0.0001);
                assertEquals("SUCCESSFUL_DETECTION",participants().getItems().getFirst().outcome());
                assertFalse(button("nextButton").isDisabled()); button("nextButton").fire();
                assertTrue(button("nextButton").isDisabled());
            });
            api.last("GET","/api/campaigns/10/results?afterId=21&limit=100").complete(new Participants(List.of(new Participant(22,10,5,"CANCELLED","UNDETERMINED",null,null)),false));
            fx(() -> {
                assertEquals("CANCELLED",participants().getItems().getFirst().state());
                assertTrue(button("nextButton").isDisabled()); button("pauseButton").fire();
            });
            api.last("POST","/api/campaigns/10/pause").complete(campaign(10,"PAUSED"));
            api.rows(campaign(10,"PAUSED")); api.details(campaign(10,"PAUSED"),false,false,true,false);
            fx(() -> {
                actions(false,false,true,false); // In-flight or uncertain sends block completion.
                button("resumeButton").fire();
            });
            api.last("POST","/api/campaigns/10/resume").fail(409);
            fx(() -> { actions(false,false,false,false); assertTrue(label("messageLabel").contains("Conflict")); });
            api.rows(campaign(10,"ACTIVE")); api.details(campaign(10,"ACTIVE"),false,true,false,true);
            fx(() -> {
                long count=api.commands(); confirmation(ButtonType.CANCEL); assertEquals(count,api.commands());
                confirmation(ButtonType.OK); assertEquals(count+1,api.commands());
            });
            api.last("POST","/api/campaigns/10/complete").complete(campaign(10,"COMPLETED"));
            api.rows(campaign(10,"COMPLETED")); api.details(campaign(10,"COMPLETED"),false,false,false,false);
            fx(() -> { actions(false,false,false,false); assertTrue(label("detailLabel").contains("ADMINISTRATIVE_COMPLETION")); });
            for (int status:List.of(403,404,409)) {
                fx(() -> button("refreshButton").fire());
                api.rows(campaign(10,"ACTIVE"));
                api.last("GET","/api/campaigns/10").fail(status);
                // Fail the combined read as well; then the controller refreshes its assigned list once.
                api.last("GET","/api/campaigns/10/execution").complete(new ExecutionDto("S","C","P",true,0,0,false,true,false,true));
                api.last("GET","/api/campaigns/10/summary").complete(new Summary(3,1,2,1,0,0,0,0,0,0));
                fx(() -> actions(false,false,false,false));
                api.rows(campaign(10,"ACTIVE"));
                fx(() -> { assertTrue(label("detailLabel").contains("Select")); table().getSelectionModel().selectFirst(); });
                api.details(campaign(10,"ACTIVE"),false,true,false,true);
            }
            fx(() -> button("refreshButton").fire());
            api.last("GET","/api/campaigns").fail(0);
            fx(() -> { actions(false,false,false,false); assertFalse(button("refreshButton").isDisabled()); button("refreshButton").fire(); });
            api.rows(campaign(10,"ACTIVE"));
            fx(() -> table().getSelectionModel().selectFirst());
            Call old=api.last("GET","/api/campaigns/10");
            fx(session::logout);
            old.complete(campaign(10,"ACTIVE"));
            fx(() -> { assertTrue(table().getItems().isEmpty()); assertTrue(participants().getItems().isEmpty()); assertEquals("",label("organizationLabel")); });
            // Reopen, navigate away while a request is pending, and prove it cannot repopulate.
            fx(() -> session.login("b","analyst","secret"));
            MainForm[] main=new MainForm[1];
            // The completed login still queues its state update on the FX thread.
            fx(() -> {
                var user=session.state().user();
                assertNotNull(user);
                assertEquals("b",user.organizationCode());
                main[0]=new MainForm(session,user);
                try { ViewLoader.show(root,"/mvp/main-form.fxml",MainForm.class,() -> main[0]); }
                catch (Exception e) { throw new RuntimeException(e); }
                Call pending=api.last("GET","/api/campaigns");
                main[0].show(MainForm.View.RESULTS); pending.complete(new CampaignDto[]{campaign(10,"ACTIVE")});
            });
            fx(() -> { assertNull(root.lookup("#assignedSimulationsRoot")); main[0].clear(); });
        } finally { fx(() -> { session.close(); stage.close(); }); Platform.exit(); }
    }
    static class Call {
        final String method,path; final CompletableFuture<Object> result=new CompletableFuture<>();
        Call(String method,String path) { this.method=method; this.path=path; }
        void complete(Object value) { result.complete(value); }
        void fail(int status) { result.completeExceptionally(new ApiException(status,"CONFLICT","Conflict "+status,Map.of(),"ref")); }
    }
    static class Api implements DesktopClient {
        final List<Call> calls=new CopyOnWriteArrayList<>();
        public CompletionStage<SessionDto> login(String o,String e,String p) { return CompletableFuture.completedFuture(FakeDesktopClient.view(o,"CYBERSECURITY_ANALYST")); }
        public CompletionStage<SessionDto> currentSession() { return login("a","",""); }
        public CompletionStage<Void> logout() { return CompletableFuture.completedFuture(null); }
        public void close() {}
        @SuppressWarnings("unchecked") public <T> CompletionStage<T> request(String method,String path,Object body,Class<T> type) {
            Call c=new Call(method,path); calls.add(c); return (CompletionStage<T>)(CompletionStage<?>)c.result;
        }
        Call last(String method,String path) { return calls.stream().filter(c -> c.method.equals(method)&&c.path.equals(path)).reduce((a,b) -> b).orElseThrow(); }
        long commands() { return calls.stream().filter(c -> c.method.equals("POST")).count(); }
        void rows(CampaignDto... rows) throws Exception { fx(() -> {}); last("GET","/api/campaigns").complete(rows); fx(() -> {}); }
        void details(CampaignDto c,boolean start,boolean pause,boolean resume,boolean complete) throws Exception {
            String path="/api/campaigns/"+c.id();
            last("GET",path).complete(c);
            last("GET",path+"/execution").complete(new ExecutionDto("Subject","Scenario","Persona",!c.status().equals("DRAFT"),2,1,start,pause,resume,complete));
            last("GET",path+"/summary").complete(new Summary(3,1,2,0,1,0,0,1,1,1));
            fx(() -> {});
            last("GET",path+"/results?afterId=0&limit=100").complete(new Participants(List.of(new Participant(21,c.id(),3,"COMPLETED","SUCCESSFUL_DETECTION","2026-10-22T07:00:00Z",null)),true));
            fx(() -> {});
        }
    }
}
