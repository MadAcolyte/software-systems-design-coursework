package com.example.kursinio_android_app.analyst;

import static com.example.kursinio_android_app.Utils.CAMPAIGNS_URL;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import com.example.kursinio_android_app.Labels;
import com.example.kursinio_android_app.R;
import com.example.kursinio_android_app.SessionManager;
import com.example.kursinio_android_app.Utils;
import com.example.kursinio_android_app.model.Campaign;
import com.example.kursinio_android_app.model.CampaignSummary;
import com.google.gson.Gson;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/** Kampanijos informacija, rezultatai ir valdymas (pradėti, pristabdyti, tęsti, užbaigti, siųsti laiškus). */
public class CampaignDetailsActivity extends AppCompatActivity {
    private SessionManager sessionManager;
    private long campaignId;
    private View header;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.enableEdgeToEdge(getWindow());
        setContentView(R.layout.activity_campaign_details);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        sessionManager = new SessionManager(this);
        campaignId = getIntent().getLongExtra("campaign_id", 0);

        // Antraštė su kampanijos informacija rodoma sąrašo viršuje.
        ListView participants = findViewById(R.id.participantList);
        header = LayoutInflater.from(this).inflate(R.layout.campaign_details_header, participants, false);
        participants.addHeaderView(header, null, false);
        // Antraštė matoma tik tada, kai sąrašas turi adapterį.
        participants.setAdapter(new ParticipantAdapter(this, new ArrayList<>()));
        showButtonsFor(null);

        loadCampaign();
    }

    private void loadCampaign() {
        String token = sessionManager.getToken();
        String campaignUrl = CAMPAIGNS_URL + "/" + campaignId;

        Executor executor = Executors.newSingleThreadExecutor();
        Handler handler = new Handler(Looper.getMainLooper());

        executor.execute(() -> {
            try {
                String campaignResponse = Utils.sendRequest(campaignUrl, null, "GET", token);
                String summaryResponse = Utils.sendRequest(campaignUrl + "/summary", null, "GET", token);
                handler.post(() -> {
                    if (campaignResponse != null && !campaignResponse.equals("Error") && !campaignResponse.isEmpty()
                            && summaryResponse != null && !summaryResponse.equals("Error") && !summaryResponse.isEmpty()) {
                        Gson gson = Utils.createGson();
                        showCampaign(gson.fromJson(campaignResponse, Campaign.class));
                        showSummary(gson.fromJson(summaryResponse, CampaignSummary.class));
                    } else {
                        Toast.makeText(this, R.string.request_failed, Toast.LENGTH_SHORT).show();
                    }
                });
            } catch (IOException e) {
                handler.post(() -> Toast.makeText(this, R.string.connection_failed, Toast.LENGTH_SHORT).show());
            }
        });
    }

    private void showCampaign(Campaign campaign) {
        TextView name = header.findViewById(R.id.campaignName);
        TextView status = header.findViewById(R.id.campaignStatus);
        TextView info = header.findViewById(R.id.campaignInfo);

        name.setText(campaign.getName());
        status.setText(Labels.campaignStatus(this, campaign.getStatus()));

        StringBuilder text = new StringBuilder();
        if (campaign.getTemplate() != null) {
            text.append(getString(R.string.template_format,
                    campaign.getTemplate().getName(), campaign.getTemplate().getDifficulty()));
        }
        if (campaign.getCreatedBy() != null) {
            text.append("\n").append(getString(R.string.created_by_format, campaign.getCreatedBy().getFullName()));
        }
        text.append("\n").append(getString(R.string.created_at_format, Utils.formatDate(campaign.getCreatedAt())));
        if (campaign.getCompletedAt() != null) {
            text.append("\n").append(getString(R.string.completed_at_format,
                    Utils.formatDate(campaign.getCompletedAt())));
        }
        info.setText(text.toString());

        showButtonsFor(campaign.getStatus());
    }

    /** Rodome tik tuos mygtukus, kuriuos serveris leidžia esant dabartinei būsenai. */
    private void showButtonsFor(String status) {
        setVisible(R.id.startButton, Campaign.DRAFT.equals(status));
        setVisible(R.id.pauseButton, Campaign.ACTIVE.equals(status));
        setVisible(R.id.resumeButton, Campaign.PAUSED.equals(status));
        setVisible(R.id.completeButton, Campaign.ACTIVE.equals(status) || Campaign.PAUSED.equals(status));
        setVisible(R.id.sendSection, Campaign.ACTIVE.equals(status));
        setVisible(R.id.deliveriesButton, status != null && !Campaign.DRAFT.equals(status));
    }

    private void setVisible(int viewId, boolean visible) {
        header.findViewById(viewId).setVisibility(visible ? View.VISIBLE : View.GONE);
    }

    private void showSummary(CampaignSummary summary) {
        Map<String, Integer> outcomes = summary.getOutcomes();
        Map<String, Integer> deliveries = summary.getDeliveries();

        String text = getString(R.string.summary_format,
                summary.getTargeted(),
                count(outcomes, "FAILED"),
                count(outcomes, "SUCCESSFUL_DETECTION"),
                count(outcomes, "UNDETERMINED"),
                count(deliveries, "SENT"),
                count(deliveries, "PENDING") + count(deliveries, "PROCESSING"),
                count(deliveries, "FAILED") + count(deliveries, "UNKNOWN"));
        TextView summaryText = header.findViewById(R.id.summaryText);
        summaryText.setText(text);

        ListView participants = findViewById(R.id.participantList);
        ParticipantAdapter adapter = new ParticipantAdapter(this, summary.getParticipants());
        participants.setAdapter(adapter);
    }

    private int count(Map<String, Integer> counts, String key) {
        if (counts == null || counts.get(key) == null) {
            return 0;
        }
        return counts.get(key);
    }

    public void startCampaign(View view) {
        sendAction("start", R.string.campaign_started);
    }

    public void pauseCampaign(View view) {
        sendAction("pause", R.string.campaign_paused);
    }

    public void resumeCampaign(View view) {
        sendAction("resume", R.string.campaign_resumed);
    }

    public void completeCampaign(View view) {
        // Užbaigtos kampanijos nebegalima tęsti, todėl paklausiame patvirtinimo.
        new AlertDialog.Builder(this)
                .setTitle(R.string.complete_campaign_title)
                .setMessage(R.string.complete_campaign_message)
                .setPositiveButton(R.string.complete, (dialog, which) ->
                        sendAction("complete", R.string.campaign_completed))
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    /** Būsenos keitimo užklausos neturi turinio (requestBody yra null), todėl ir atsakymas tuščias. */
    private void sendAction(String action, int successMessage) {
        String token = sessionManager.getToken();
        String url = CAMPAIGNS_URL + "/" + campaignId + "/" + action;

        Executor executor = Executors.newSingleThreadExecutor();
        Handler handler = new Handler(Looper.getMainLooper());

        executor.execute(() -> {
            try {
                String response = Utils.sendRequest(url, null, "POST", token);
                handler.post(() -> {
                    // Serveris grąžina tuščią atsakymą, todėl isEmpty() čia netikriname.
                    if (response != null && !response.equals("Error")) {
                        Toast.makeText(this, successMessage, Toast.LENGTH_SHORT).show();
                        loadCampaign();
                    } else {
                        Toast.makeText(this, R.string.action_failed, Toast.LENGTH_SHORT).show();
                    }
                });
            } catch (IOException e) {
                handler.post(() -> Toast.makeText(this, R.string.connection_failed, Toast.LENGTH_SHORT).show());
            }
        });
    }

    public void sendEmails(View view) {
        EditText senderField = header.findViewById(R.id.senderField);
        String sender = senderField.getText().toString().trim();
        if (sender.isEmpty()) {
            Toast.makeText(this, R.string.sender_required, Toast.LENGTH_SHORT).show();
            return;
        }

        Gson gson = new Gson();
        JsonObject jsonObject = new JsonObject();
        jsonObject.addProperty("sender", sender);
        String info = gson.toJson(jsonObject);

        String token = sessionManager.getToken();
        String url = CAMPAIGNS_URL + "/" + campaignId + "/send";

        Executor executor = Executors.newSingleThreadExecutor();
        Handler handler = new Handler(Looper.getMainLooper());

        executor.execute(() -> {
            try {
                String response = Utils.sendRequest(url, info, "POST", token);
                handler.post(() -> {
                    // Serveris atsako 202 be turinio, todėl isEmpty() čia netikriname.
                    if (response != null && !response.equals("Error")) {
                        Toast.makeText(this, R.string.emails_queued, Toast.LENGTH_LONG).show();
                        loadCampaign();
                    } else {
                        Toast.makeText(this, R.string.send_failed, Toast.LENGTH_LONG).show();
                    }
                });
            } catch (IOException e) {
                handler.post(() -> Toast.makeText(this, R.string.connection_failed, Toast.LENGTH_SHORT).show());
            }
        });
    }

    public void openDeliveries(View view) {
        Intent intent = new Intent(CampaignDetailsActivity.this, DeliveriesActivity.class);
        intent.putExtra("campaign_id", campaignId);
        startActivity(intent);
    }
}
