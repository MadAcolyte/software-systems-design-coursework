package com.example.kursinio_android_app.analyst;

import static com.example.kursinio_android_app.Utils.CAMPAIGNS_URL;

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
import com.example.kursinio_android_app.model.DeliveryRecord;
import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

import java.io.IOException;
import java.lang.reflect.Type;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/** Kampanijos laiškų siuntimo eiga. */
public class DeliveriesActivity extends AppCompatActivity {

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

        TextView title = findViewById(R.id.screenTitle);
        title.setText(R.string.delivery_list);

        long campaignId = getIntent().getLongExtra("campaign_id", 0);
        String token = new SessionManager(this).getToken();
        String url = CAMPAIGNS_URL + "/" + campaignId + "/deliveries";

        Executor executor = Executors.newSingleThreadExecutor();
        Handler handler = new Handler(Looper.getMainLooper());

        executor.execute(() -> {
            try {
                String response = Utils.sendRequest(url, null, "GET", token);
                handler.post(() -> {
                    if (response != null && !response.equals("Error") && !response.isEmpty()) {
                        Gson gson = Utils.createGson();
                        Type listType = new TypeToken<List<DeliveryRecord>>() {}.getType();
                        List<DeliveryRecord> deliveriesListFromJson = gson.fromJson(response, listType);
                        showDeliveries(deliveriesListFromJson);
                    } else {
                        Toast.makeText(this, R.string.request_failed, Toast.LENGTH_SHORT).show();
                    }
                });
            } catch (IOException e) {
                handler.post(() -> Toast.makeText(this, R.string.connection_failed, Toast.LENGTH_SHORT).show());
            }
        });
    }

    private void showDeliveries(List<DeliveryRecord> deliveriesListFromJson) {
        TextView emptyText = findViewById(R.id.emptyText);
        emptyText.setText(R.string.no_deliveries);
        emptyText.setVisibility(deliveriesListFromJson.isEmpty() ? View.VISIBLE : View.GONE);

        ListView deliveries = findViewById(R.id.list);
        DeliveryAdapter adapter = new DeliveryAdapter(this, deliveriesListFromJson);
        deliveries.setAdapter(adapter);
    }
}
