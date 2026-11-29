package com.example.kursinio_android_app.analyst;

import static com.example.kursinio_android_app.Utils.ANALYST_TRAININGS_URL;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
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
import com.google.gson.JsonObject;

import java.io.IOException;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/** Naujo mokymo kūrimas arba esamo redagavimas. Be "training_id" atidaromas tuščias langas. */
public class TrainingEditActivity extends AppCompatActivity {
    private SessionManager sessionManager;
    private long trainingId;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.enableEdgeToEdge(getWindow());
        setContentView(R.layout.activity_training_edit);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        sessionManager = new SessionManager(this);
        trainingId = getIntent().getLongExtra("training_id", 0);

        updateScreenForMode();
        if (trainingId > 0) {
            loadTraining();
        }
    }

    /** Priskirti ir archyvuoti galima tik jau išsaugotą mokymą. */
    private void updateScreenForMode() {
        boolean existing = trainingId > 0;
        TextView title = findViewById(R.id.screenTitle);
        title.setText(existing ? R.string.edit_training : R.string.new_training);
        findViewById(R.id.assignButton).setVisibility(existing ? View.VISIBLE : View.GONE);
        findViewById(R.id.archiveButton).setVisibility(existing ? View.VISIBLE : View.GONE);
    }

    private void loadTraining() {
        String token = sessionManager.getToken();
        String url = ANALYST_TRAININGS_URL + "/" + trainingId;

        Executor executor = Executors.newSingleThreadExecutor();
        Handler handler = new Handler(Looper.getMainLooper());

        executor.execute(() -> {
            try {
                String response = Utils.sendRequest(url, null, "GET", token);
                handler.post(() -> {
                    if (response != null && !response.equals("Error") && !response.isEmpty()) {
                        Gson gson = Utils.createGson();
                        showTraining(gson.fromJson(response, Training.class));
                    } else {
                        Toast.makeText(this, R.string.request_failed, Toast.LENGTH_SHORT).show();
                    }
                });
            } catch (IOException e) {
                handler.post(() -> Toast.makeText(this, R.string.connection_failed, Toast.LENGTH_SHORT).show());
            }
        });
    }

    private void showTraining(Training training) {
        EditText title = findViewById(R.id.titleField);
        EditText description = findViewById(R.id.descriptionField);
        EditText content = findViewById(R.id.contentField);
        EditText materialUrl = findViewById(R.id.urlField);

        title.setText(training.getTitle());
        description.setText(training.getDescription());
        content.setText(training.getLearningContent());
        materialUrl.setText(training.getMaterialUrl());
    }

    public void saveTraining(View view) {
        EditText titleField = findViewById(R.id.titleField);
        EditText descriptionField = findViewById(R.id.descriptionField);
        EditText contentField = findViewById(R.id.contentField);
        EditText urlField = findViewById(R.id.urlField);

        String title = titleField.getText().toString().trim();
        String content = contentField.getText().toString().trim();
        String materialUrl = urlField.getText().toString().trim();

        // Tos pačios taisyklės, kurias tikrina serveris.
        if (title.isEmpty()) {
            Toast.makeText(this, R.string.training_title_required, Toast.LENGTH_SHORT).show();
            return;
        }
        if (content.isEmpty() && materialUrl.isEmpty()) {
            Toast.makeText(this, R.string.training_content_required, Toast.LENGTH_SHORT).show();
            return;
        }

        Gson gson = new Gson();
        JsonObject jsonObject = new JsonObject();
        jsonObject.addProperty("title", title);
        jsonObject.addProperty("description", descriptionField.getText().toString().trim());
        jsonObject.addProperty("learningContent", content);
        jsonObject.addProperty("materialUrl", materialUrl);
        String info = gson.toJson(jsonObject);

        // Naujas mokymas kuriamas per POST, esamas atnaujinamas per PUT.
        boolean existing = trainingId > 0;
        String url = existing ? ANALYST_TRAININGS_URL + "/" + trainingId : ANALYST_TRAININGS_URL;
        String method = existing ? "PUT" : "POST";
        String token = sessionManager.getToken();

        Executor executor = Executors.newSingleThreadExecutor();
        Handler handler = new Handler(Looper.getMainLooper());

        executor.execute(() -> {
            try {
                String response = Utils.sendRequest(url, info, method, token);
                handler.post(() -> {
                    if (response != null && !response.equals("Error") && !response.isEmpty()) {
                        Training saved = Utils.createGson().fromJson(response, Training.class);
                        trainingId = saved.getId();
                        updateScreenForMode();
                        Toast.makeText(this, R.string.training_saved, Toast.LENGTH_SHORT).show();
                    } else {
                        Toast.makeText(this, R.string.training_save_failed, Toast.LENGTH_LONG).show();
                    }
                });
            } catch (IOException e) {
                handler.post(() -> Toast.makeText(this, R.string.connection_failed, Toast.LENGTH_SHORT).show());
            }
        });
    }

    public void openAssign(View view) {
        Intent intent = new Intent(TrainingEditActivity.this, AssignTrainingActivity.class);
        intent.putExtra("training_id", trainingId);
        startActivity(intent);
    }

    public void archiveTraining(View view) {
        new AlertDialog.Builder(this)
                .setTitle(R.string.archive_training_title)
                .setMessage(R.string.archive_training_message)
                .setPositiveButton(R.string.archive, (dialog, which) -> sendArchiveRequest())
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void sendArchiveRequest() {
        String token = sessionManager.getToken();
        String url = ANALYST_TRAININGS_URL + "/" + trainingId;

        Executor executor = Executors.newSingleThreadExecutor();
        Handler handler = new Handler(Looper.getMainLooper());

        executor.execute(() -> {
            try {
                String response = Utils.sendRequest(url, null, "DELETE", token);
                handler.post(() -> {
                    // Serveris atsako 204 be turinio, todėl isEmpty() čia netikriname.
                    if (response != null && !response.equals("Error")) {
                        Toast.makeText(this, R.string.training_archived, Toast.LENGTH_SHORT).show();
                        finish();
                    } else {
                        Toast.makeText(this, R.string.action_failed, Toast.LENGTH_SHORT).show();
                    }
                });
            } catch (IOException e) {
                handler.post(() -> Toast.makeText(this, R.string.connection_failed, Toast.LENGTH_SHORT).show());
            }
        });
    }
}
