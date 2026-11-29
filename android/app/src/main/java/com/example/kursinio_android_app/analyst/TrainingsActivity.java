package com.example.kursinio_android_app.analyst;

import static com.example.kursinio_android_app.Utils.ANALYST_TRAININGS_URL;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.EditText;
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
import com.example.kursinio_android_app.model.Training;
import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

import java.io.IOException;
import java.lang.reflect.Type;
import java.net.URLEncoder;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/** Analitiko sukurti aktyvūs mokymai. */
public class TrainingsActivity extends AppCompatActivity {
    private SessionManager sessionManager;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.enableEdgeToEdge(getWindow());
        setContentView(R.layout.activity_trainings);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        sessionManager = new SessionManager(this);
    }

    // Įkeliame iš naujo grįžus iš redagavimo lango.
    @Override
    protected void onResume() {
        super.onResume();
        loadTrainings();
    }

    public void search(View view) {
        loadTrainings();
    }

    private void loadTrainings() {
        EditText searchField = findViewById(R.id.searchField);
        String query = searchField.getText().toString().trim();
        String token = sessionManager.getToken();

        Executor executor = Executors.newSingleThreadExecutor();
        Handler handler = new Handler(Looper.getMainLooper());

        executor.execute(() -> {
            try {
                // GET užklausa turinio neturi, todėl paieškos tekstas perduodamas URL parametru ?q=...
                String url = ANALYST_TRAININGS_URL;
                if (!query.isEmpty()) {
                    url = url + "?q=" + URLEncoder.encode(query, "UTF-8");
                }
                String response = Utils.sendRequest(url, null, "GET", token);
                handler.post(() -> {
                    if (response != null && !response.equals("Error") && !response.isEmpty()) {
                        Gson gson = Utils.createGson();
                        Type listType = new TypeToken<List<Training>>() {}.getType();
                        List<Training> trainingsListFromJson = gson.fromJson(response, listType);
                        showTrainings(trainingsListFromJson);
                    } else {
                        Toast.makeText(this, R.string.request_failed, Toast.LENGTH_SHORT).show();
                    }
                });
            } catch (IOException e) {
                handler.post(() -> Toast.makeText(this, R.string.connection_failed, Toast.LENGTH_SHORT).show());
            }
        });
    }

    private void showTrainings(List<Training> trainingsListFromJson) {
        TextView emptyText = findViewById(R.id.emptyText);
        emptyText.setText(R.string.no_trainings);
        emptyText.setVisibility(trainingsListFromJson.isEmpty() ? View.VISIBLE : View.GONE);

        ListView trainings = findViewById(R.id.list);
        TrainingAdapter adapter = new TrainingAdapter(this, trainingsListFromJson);
        trainings.setAdapter(adapter);
        trainings.setOnItemClickListener((parent, view, position, id) -> {
            System.out.println(trainingsListFromJson.get(position));
            Intent intent1 = new Intent(TrainingsActivity.this, TrainingEditActivity.class);
            intent1.putExtra("training_id", trainingsListFromJson.get(position).getId());
            startActivity(intent1);
        });
    }

    public void createTraining(View view) {
        Intent intent = new Intent(TrainingsActivity.this, TrainingEditActivity.class);
        startActivity(intent);
    }
}
