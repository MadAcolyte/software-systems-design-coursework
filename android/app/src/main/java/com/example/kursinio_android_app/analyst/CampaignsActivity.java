package com.example.kursinio_android_app.analyst;

import static com.example.kursinio_android_app.Utils.CAMPAIGNS_URL;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import com.example.kursinio_android_app.R;
import com.example.kursinio_android_app.SessionManager;
import com.example.kursinio_android_app.Utils;
import com.example.kursinio_android_app.model.Campaign;
import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

import java.io.IOException;
import java.lang.reflect.Type;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/** Kampanijos, kurioms vadovas paskyrė šį analitiką. */
public class CampaignsActivity extends AppCompatActivity {
    private SessionManager sessionManager;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.enableEdgeToEdge(getWindow());
        setContentView(R.layout.activity_list);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        sessionManager = new SessionManager(this);
        TextView title = findViewById(R.id.screenTitle);
        title.setText(R.string.my_campaigns);
    }

    // Sąrašą įkeliame kiekvieną kartą grįžus į langą, nes kampanijos būsena galėjo pasikeisti.
    @Override
    protected void onResume() {
        super.onResume();
        loadCampaigns();
    }

    private void loadCampaigns() {
        String token = sessionManager.getToken();

        Executor executor = Executors.newSingleThreadExecutor();
        Handler handler = new Handler(Looper.getMainLooper());

        executor.execute(() -> {
            try {
                String response = Utils.sendRequest(CAMPAIGNS_URL, null, "GET", token);
                handler.post(() -> {
                    if (response != null && !response.equals("Error") && !response.isEmpty()) {
                        Gson gson = Utils.createGson();
                        Type listType = new TypeToken<List<Campaign>>() {}.getType();
                        List<Campaign> campaignsListFromJson = gson.fromJson(response, listType);
                        showCampaigns(campaignsListFromJson);
                    } else {
                        Toast.makeText(this, R.string.request_failed, Toast.LENGTH_SHORT).show();
                    }
                });
            } catch (IOException e) {
                handler.post(() -> Toast.makeText(this, R.string.connection_failed, Toast.LENGTH_SHORT).show());
            }
        });
    }

    private void showCampaigns(List<Campaign> campaignsListFromJson) {
        TextView emptyText = findViewById(R.id.emptyText);
        emptyText.setText(R.string.no_campaigns);
        emptyText.setVisibility(campaignsListFromJson.isEmpty() ? View.VISIBLE : View.GONE);

        ListView campaigns = findViewById(R.id.list);
        CampaignAdapter adapter = new CampaignAdapter(this, campaignsListFromJson);
        campaigns.setAdapter(adapter);
        campaigns.setOnItemClickListener((parent, view, position, id) -> {
            System.out.println(campaignsListFromJson.get(position));
            Intent intent1 = new Intent(CampaignsActivity.this, CampaignDetailsActivity.class);
            intent1.putExtra("campaign_id", campaignsListFromJson.get(position).getId());
            startActivity(intent1);
        });
    }
}
