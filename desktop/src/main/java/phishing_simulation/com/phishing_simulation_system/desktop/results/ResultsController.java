package phishing_simulation.com.phishing_simulation_system.desktop.results;

import phishing_simulation.com.phishing_simulation_system.desktop.client.DesktopSession;

import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.scene.chart.*;
import javafx.util.StringConverter;
import javafx.scene.layout.VBox;
import javafx.scene.layout.TilePane;
import javafx.geometry.Orientation;
import java.util.*;
import phishing_simulation.com.phishing_simulation_system.desktop.common.ErrorMessages;
import static phishing_simulation.com.phishing_simulation_system.desktop.common.ScreenLifecycle.dispose;
import java.util.function.Function;
import phishing_simulation.com.phishing_simulation_system.desktop.api.*;
import phishing_simulation.com.phishing_simulation_system.desktop.api.ExecutionDto.*;
import phishing_simulation.com.phishing_simulation_system.desktop.api.HistoryDto.*;

/** Shared manager/analyst results view. Detailed endpoints are requested only for analysts. */
public final class ResultsController implements AutoCloseable {
    @FXML private ComboBox<CampaignDto> campaignFilterComboBox;
    @FXML private Label pageTitleLabel, targetedValueLabel, successfulValueLabel, failedValueLabel, noResponseValueLabel;
    @FXML private PieChart outcomePieChart;
    @FXML private BarChart<String,Number> activityBarChart;
    @FXML private SplitPane resultsSplitPane;
    @FXML private SplitPane chartsSplitPane;
    @FXML private TilePane statisticsCards;
    @FXML private ScrollPane analystDetailsScrollPane;
    @FXML private TableView<Participant> participantsTable;
    @FXML private TableColumn<Participant,String> employeeColumn, outcomeColumn, stateColumn, sentColumn;
    @FXML private Label organizationLabel, summaryLabel, messageLabel, pageLabel, participantLabel, workLabel;
    @FXML private TextArea timelineText, reportsText;
    @FXML private VBox analystDetails;
    @FXML private ListView<Work> workList;
    @FXML private TextField retryReason;
    @FXML private Button refreshButton, nextButton, retryButton;
    private final DesktopSession session;
    private final ResultsApi resultsApi = new ResultsApi();
    private final boolean analyst;
    private AutoCloseable registration, listRequest, campaignRequest, historyRequest, commandRequest;
    private CampaignDto campaign;
    private Participant participant;
    private boolean closed, replacing, loading, historyLoading, mutating, more, initialized;
    private long pageAfter, lastId;

    public ResultsController(DesktopSession session) {
        this.session=session;
        analyst="CYBERSECURITY_ANALYST".equals(session.state().user().role());
    }
    @FXML private void initialize() {
        campaignFilterComboBox.setConverter(new StringConverter<>() {
            @Override public String toString(CampaignDto c) { return c==null ? "" : c.name()+" | "+c.status(); }
            @Override public CampaignDto fromString(String text) { throw new UnsupportedOperationException("Select a campaign"); }
        });
        pageTitleLabel.setText(analyst ? "Simulation Results" : "Results and Statistics");
        if (!analyst) resultsSplitPane.getItems().remove(analystDetailsScrollPane);
        // Leave a pixel per tile for JavaFX's pixel snapping, keeping all four on one row.
        statisticsCards.prefTileWidthProperty().bind(statisticsCards.widthProperty().subtract(34).divide(4));
        chartsSplitPane.widthProperty().addListener((o,a,b) -> {
            boolean narrow=b.doubleValue()<740;
            chartsSplitPane.setOrientation(narrow ? Orientation.VERTICAL : Orientation.HORIZONTAL);
            chartsSplitPane.setPrefHeight(narrow ? 500 : 250);
        });
        column(employeeColumn,p -> "Employee #"+p.employeeId());
        column(outcomeColumn,ResultPresentation::outcome);
        column(stateColumn,Participant::state);
        column(sentColumn,p -> ResultPresentation.time(p.sentAt()));
        organizationLabel.setText("Organization: "+session.state().user().organizationCode()+" | Europe/Vilnius");
        analystDetails.setVisible(analyst); analystDetails.setManaged(analyst);
        workList.setCellFactory(ignored -> new ListCell<>() {
            @Override protected void updateItem(Work work, boolean empty) {
                super.updateItem(work,empty); setText(empty || work==null ? null : work.kind()+" | "+work.state()+" | "+work.id());
            }
        });
        campaignFilterComboBox.getSelectionModel().selectedItemProperty().addListener((o,a,b) -> {
            if (!replacing) { dispose(listRequest); campaign=b; pageAfter=0; loadCampaign(null); }
        });
        participantsTable.getSelectionModel().selectedItemProperty().addListener((o,a,b) -> {
            if (!replacing) { participant=b; loadHistory(); }
        });
        workList.getSelectionModel().selectedItemProperty().addListener((o,a,b) -> {
            workLabel.setText(b==null?"Select work for error and retry details.":ResultPresentation.work(b)); update();
        });
        retryReason.textProperty().addListener((o,a,b) -> update());
        registration=session.onClear(this::close);
        initialized = true;
        refresh();
    }
    /** Cards/charts use whole-campaign server totals, never the current participant page. */
    private void displaySummary(Summary summary) {
        targetedValueLabel.setText(summary==null ? "-" : Long.toString(summary.targeted()));
        successfulValueLabel.setText(summary==null ? "-" : Long.toString(summary.successfulDetection()));
        failedValueLabel.setText(summary==null ? "-" : Long.toString(summary.failed()));
        noResponseValueLabel.setText(summary==null ? "-" : Long.toString(summary.noResponse()));
        outcomePieChart.getData().clear();
        activityBarChart.getData().clear();
        if (summary==null) return;
        outcomePieChart.getData().setAll(
                new PieChart.Data("Successful detection", summary.successfulDetection()),
                new PieChart.Data("Failed", summary.failed()),
                new PieChart.Data("No response", summary.noResponse()),
                new PieChart.Data("Undetermined", summary.undetermined()),
                new PieChart.Data("Cancelled", summary.cancelled()));
        var delivery=new XYChart.Series<String,Number>();
        delivery.getData().add(new XYChart.Data<>("Sent", summary.confirmedSent()));
        delivery.getData().add(new XYChart.Data<>("Delivery failed", summary.deliveryFailed()));
        delivery.getData().add(new XYChart.Data<>("Uncertain", summary.deliveryUncertain()));
        delivery.getData().add(new XYChart.Data<>("AI failed", summary.aiFailed()));
        activityBarChart.getData().add(delivery);
    }
    private static <T> void column(TableColumn<T,String> c, Function<T,String> f) {
        c.setCellValueFactory(v -> new ReadOnlyStringWrapper(f.apply(v.getValue())));
    }
    @FXML private void refresh() {
        if (closed || mutating) return;
        Long selected=campaign==null?null:campaign.id(), selectedParticipant=participant==null?null:participant.id();
        dispose(listRequest); dispose(campaignRequest); clearHistory();
        loading=true; displaySummary(null); summaryLabel.setText("Loading campaigns..."); messageLabel.setText("");
        replacing=true; participantsTable.getItems().clear(); replacing=false; update();
        listRequest=session.executeRead(resultsApi::campaigns, rows -> {
            replacing=true;
            campaignFilterComboBox.getItems().setAll(Arrays.stream(rows).filter(c -> !analyst || c.analystId()==session.state().user().userId()).toList());
            campaign=campaignFilterComboBox.getItems().stream().filter(c -> Objects.equals(c.id(),selected)).findFirst().orElse(null);
            campaignFilterComboBox.getSelectionModel().select(campaign); replacing=false;
            loadCampaign(selectedParticipant);
        }, e -> { campaign=null; campaignFilterComboBox.getItems().clear(); fail(e); });
    }
    private void loadCampaign(Long selectedParticipant) {
        dispose(campaignRequest); clearHistory();
        participant=null; replacing=true; participantsTable.getItems().clear(); replacing=false;
        displaySummary(null);
        summaryLabel.setText(campaign==null?"Select a campaign. No campaign data loaded.":"Loading summary and participants...");
        more=false; pageLabel.setText("");
        if (campaign==null || closed) { loading=false; update(); return; }
        loading=true; update();
        long campaignId = campaign.id();
        campaignRequest=session.executeRead(api -> resultsApi.campaign(api, campaignId, pageAfter), data -> {
            displaySummary(data.summary());
            summaryLabel.setText(ResultPresentation.summary(data.summary()));
            replacing=true; participantsTable.getItems().setAll(data.participants().items());
            participant=data.participants().items().stream().filter(p -> Objects.equals(p.id(),selectedParticipant)).findFirst().orElse(null);
            participantsTable.getSelectionModel().select(participant); replacing=false;
            more=data.participants().truncated(); lastId=data.participants().items().isEmpty()?pageAfter:data.participants().items().getLast().id();
            pageLabel.setText(data.participants().items().isEmpty()?"No participant results.":"Showing "+data.participants().items().size()+" participants"+(more?"; more available":""));
            loading=false; loadHistory(); update();
        },this::fail);
    }
    @FXML private void nextPage() {
        if (!closed && !loading && !mutating && more) { pageAfter=lastId; loadCampaign(null); }
    }
    private void loadHistory() {
        clearHistory();
        if (participant==null || closed) { update(); return; }
        participantLabel.setText("Employee #"+participant.employeeId()+" | "+ResultPresentation.outcome(participant)
                +" | "+participant.state()+" | Completed: "+ResultPresentation.time(participant.completedAt()));
        if (!analyst) { update(); return; }
        historyLoading=true; timelineText.setText("Loading persisted history..."); update();
        long expectedCampaign=campaign.id(), expectedResult=participant.id();
        historyRequest=session.executeRead(api -> resultsApi.history(api, expectedCampaign, expectedResult), h -> {
            if (h.participant().id()!=expectedResult || h.participant().campaignId()!=expectedCampaign) {
                historyFailed(new IllegalStateException("Mismatched result")); return;
            }
            participant=h.participant();
            participantLabel.setText("Employee #"+participant.employeeId()+" | "+ResultPresentation.outcome(participant)+" | "+participant.state());
            timelineText.setText(ResultPresentation.timeline(h.messages(),h.events()));
            workList.getItems().setAll(h.work().items());
            workLabel.setText(h.work().items().isEmpty()?"No persisted work.":"Select work for error and retry details."+(h.work().truncated()?" Work list is incomplete (500 limit).":""));
            StringJoiner reports=new StringJoiner("\n\n");
            h.reports().items().stream().filter(r -> r.simulationId()==expectedResult).forEach(r -> reports.add(
                    ResultPresentation.time(r.registeredAt())+" | Reporter: "+r.reporter()+"\nReason: "+r.reason()
                            +"\nEmbedded Message-ID: "+r.embeddedMessageId()+" | Outbound: "+r.outboundId()+" | Event: "+r.eventId()));
            reportsText.setText((reports.length()==0?"No safely attributed rejected reports.":reports.toString())
                    +(h.reports().truncated()?"\nCampaign report review limit reached; this list may be incomplete.":""));
            historyLoading=false; update();
        },this::historyFailed);
    }
    @FXML private void retry() {
        Work work=workList.getSelectionModel().getSelectedItem();
        if (closed || loading || historyLoading || mutating || !analyst || participant==null
                || !ResultPresentation.retryable(work) || retryReason.getText().isBlank() || retryReason.getText().strip().length()>500) return;
        long participantId = participant.id();
        String reason = retryReason.getText().strip();
        mutating=true; messageLabel.setText("Submitting retry..."); update();
        commandRequest=session.execute(api -> resultsApi.retry(api, participantId, work, reason), ignored -> {
            mutating=false; refresh(); messageLabel.setText("Retry queued; this is not a delivery receipt. Refresh to see worker progress.");
        }, e -> {
            mutating=false;
            // Never repeat a mutation automatically, including timeout and eligibility conflicts.
            refresh(); messageLabel.setText(error(e)+" Server state is being refreshed; retry was not repeated.");
        });
    }
    private void historyFailed(Throwable error) {
        if (error instanceof ApiException api && Set.of(403, 404, 409).contains(api.status())) {
            fail(error);
            return;
        }
        clearHistory();
        participantLabel.setText("Participant history could not be loaded. Select the participant again or refresh.");
        messageLabel.setText(error(error));
        update();
    }

    private void fail(Throwable e) {
        loading=false; historyLoading=false; displaySummary(null); summaryLabel.setText("Results could not be loaded. Refresh to try again.");
        clearHistory(); participant=null; replacing=true; participantsTable.getItems().clear(); replacing=false;
        messageLabel.setText(error(e)); more=false; update();
        if (e instanceof ApiException a && Set.of(403,404,409).contains(a.status())) {
            campaign=null; campaignFilterComboBox.getSelectionModel().clearSelection();
        }
    }
    private static String error(Throwable e) {
        return ErrorMessages.describe(e, "Request failed. Refresh to try again.");
    }
    private void clearHistory() {
        dispose(historyRequest); historyLoading=false;
        timelineText.clear(); reportsText.clear(); workList.getItems().clear(); retryReason.clear();
        participantLabel.setText("Select a participant."); workLabel.setText("");
    }
    private void update() {
        refreshButton.setDisable(closed || loading || mutating);
        campaignFilterComboBox.setDisable(closed || loading || mutating);
        participantsTable.setDisable(closed || loading || mutating);
        nextButton.setDisable(closed || loading || mutating || !more);
        boolean eligible=analyst && !closed && !loading && !historyLoading && !mutating && ResultPresentation.retryable(workList.getSelectionModel().getSelectedItem());
        retryButton.setVisible(eligible); retryButton.setManaged(eligible);
        retryButton.setDisable(!eligible || retryReason.getText().isBlank() || retryReason.getText().strip().length()>500);
        retryReason.setDisable(!eligible); workList.setDisable(closed || mutating);
    }
    @Override public void close() {
        if (closed) return;
        closed=true; dispose(listRequest); dispose(campaignRequest); dispose(historyRequest); dispose(commandRequest); dispose(registration);
        campaign=null; participant=null;
        if (!initialized) return;
        clearHistory(); campaignFilterComboBox.getItems().clear(); participantsTable.getItems().clear();
        displaySummary(null); organizationLabel.setText(""); summaryLabel.setText(""); messageLabel.setText(""); pageLabel.setText(""); update();
    }
}
