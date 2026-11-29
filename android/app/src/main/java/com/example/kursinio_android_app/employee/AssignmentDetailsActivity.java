package com.example.kursinio_android_app.employee;

import static com.example.kursinio_android_app.Utils.EMPLOYEE_ASSIGNMENTS_URL;
import static com.example.kursinio_android_app.Utils.EMPLOYEE_TRAININGS_URL;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.EditText;
import android.widget.RatingBar;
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
import com.example.kursinio_android_app.model.Rating;
import com.example.kursinio_android_app.model.Training;
import com.example.kursinio_android_app.model.TrainingAssignment;
import com.google.gson.Gson;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/** Mokymo medžiaga, pažymėjimas "atlikta" ir mokymo įvertinimas. */
public class AssignmentDetailsActivity extends AppCompatActivity {
    private SessionManager sessionManager;
    private long assignmentId;
    private TrainingAssignment assignment;
    // null reiškia, kad darbuotojas šio mokymo dar neįvertino.
    private Rating rating;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.enableEdgeToEdge(getWindow());
        setContentView(R.layout.activity_assignment_details);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        sessionManager = new SessionManager(this);
        assignmentId = getIntent().getLongExtra("assignment_id", 0);

        findViewById(R.id.acknowledgeButton).setVisibility(View.GONE);
        findViewById(R.id.ratingSection).setVisibility(View.GONE);
        loadAssignment();
    }

    private void loadAssignment() {
        String token = sessionManager.getToken();
        String url = EMPLOYEE_ASSIGNMENTS_URL + "/" + assignmentId;

        Executor executor = Executors.newSingleThreadExecutor();
        Handler handler = new Handler(Looper.getMainLooper());

        executor.execute(() -> {
            try {
                String response = Utils.sendRequest(url, null, "GET", token);
                handler.post(() -> {
                    if (response != null && !response.equals("Error") && !response.isEmpty()) {
                        Gson gson = Utils.createGson();
                        showAssignment(gson.fromJson(response, TrainingAssignment.class));
                    } else {
                        Toast.makeText(this, R.string.request_failed, Toast.LENGTH_SHORT).show();
                    }
                });
            } catch (IOException e) {
                handler.post(() -> Toast.makeText(this, R.string.connection_failed, Toast.LENGTH_SHORT).show());
            }
        });
    }

    private void showAssignment(TrainingAssignment loaded) {
        assignment = loaded;
        Training training = assignment.getTraining();

        TextView title = findViewById(R.id.trainingTitle);
        TextView status = findViewById(R.id.assignmentStatus);
        TextView dates = findViewById(R.id.assignmentDates);

        title.setText(training.getTitle());
        status.setText(Labels.assignmentStatus(this, assignment.getStatus()));

        String datesText = getString(R.string.assigned_at_format, Utils.formatDate(assignment.getAssignedAt()));
        if (assignment.getCompletedAt() != null) {
            datesText = datesText + "\n"
                    + getString(R.string.completed_at_format, Utils.formatDate(assignment.getCompletedAt()));
        }
        dates.setText(datesText);

        setOptionalText(R.id.trainingDescription, training.getDescription());
        setOptionalText(R.id.trainingContent, training.getLearningContent());
        setOptionalText(R.id.trainingUrl, training.getMaterialUrl());

        boolean completed = assignment.isCompleted();
        findViewById(R.id.acknowledgeButton).setVisibility(completed ? View.GONE : View.VISIBLE);
        findViewById(R.id.ratingSection).setVisibility(completed ? View.VISIBLE : View.GONE);
        if (completed) {
            loadRating();
        }
    }

    private void setOptionalText(int viewId, String text) {
        // Paslepiame neužpildytą lauką.
        TextView view = findViewById(viewId);
        view.setText(text);
        view.setVisibility(Utils.isEmpty(text) ? View.GONE : View.VISIBLE);
    }

    public void acknowledge(View view) {
        String token = sessionManager.getToken();
        String url = EMPLOYEE_ASSIGNMENTS_URL + "/" + assignmentId + "/acknowledge";

        Executor executor = Executors.newSingleThreadExecutor();
        Handler handler = new Handler(Looper.getMainLooper());

        executor.execute(() -> {
            try {
                String response = Utils.sendRequest(url, null, "POST", token);
                handler.post(() -> {
                    if (response != null && !response.equals("Error") && !response.isEmpty()) {
                        Toast.makeText(this, R.string.training_completed, Toast.LENGTH_SHORT).show();
                        Gson gson = Utils.createGson();
                        showAssignment(gson.fromJson(response, TrainingAssignment.class));
                    } else {
                        Toast.makeText(this, R.string.action_failed, Toast.LENGTH_SHORT).show();
                    }
                });
            } catch (IOException e) {
                handler.post(() -> Toast.makeText(this, R.string.connection_failed, Toast.LENGTH_SHORT).show());
            }
        });
    }

    private String ratingUrl() {
        return EMPLOYEE_TRAININGS_URL + "/" + assignment.getTraining().getId() + "/rating";
    }

    /** Jei įvertinimo nėra, serveris grąžina 404, t.y. "Error" - tada rodome tuščią formą. */
    private void loadRating() {
        String token = sessionManager.getToken();
        String url = ratingUrl();

        Executor executor = Executors.newSingleThreadExecutor();
        Handler handler = new Handler(Looper.getMainLooper());

        executor.execute(() -> {
            try {
                String response = Utils.sendRequest(url, null, "GET", token);
                handler.post(() -> {
                    if (response != null && !response.equals("Error") && !response.isEmpty()) {
                        Gson gson = Utils.createGson();
                        showRating(gson.fromJson(response, Rating.class));
                    } else {
                        showRating(null);
                    }
                });
            } catch (IOException e) {
                handler.post(() -> Toast.makeText(this, R.string.connection_failed, Toast.LENGTH_SHORT).show());
            }
        });
    }

    private void showRating(Rating loaded) {
        rating = loaded;
        RatingBar ratingBar = findViewById(R.id.ratingBar);
        EditText comment = findViewById(R.id.commentField);
        ratingBar.setRating(rating == null ? 0 : rating.getScore());
        comment.setText(rating == null ? "" : rating.getComment());
        findViewById(R.id.deleteRatingButton).setVisibility(rating == null ? View.GONE : View.VISIBLE);
    }

    public void saveRating(View view) {
        RatingBar ratingBar = findViewById(R.id.ratingBar);
        EditText comment = findViewById(R.id.commentField);
        int score = (int) ratingBar.getRating();
        if (score < 1) {
            Toast.makeText(this, R.string.score_required, Toast.LENGTH_SHORT).show();
            return;
        }

        Gson gson = new Gson();
        JsonObject jsonObject = new JsonObject();
        jsonObject.addProperty("score", score);
        jsonObject.addProperty("comment", comment.getText().toString().trim());
        String info = gson.toJson(jsonObject);

        // Pirmas įvertinimas kuriamas per POST, vėliau keičiamas per PUT.
        String method = rating == null ? "POST" : "PUT";
        String token = sessionManager.getToken();
        String url = ratingUrl();

        Executor executor = Executors.newSingleThreadExecutor();
        Handler handler = new Handler(Looper.getMainLooper());

        executor.execute(() -> {
            try {
                String response = Utils.sendRequest(url, info, method, token);
                handler.post(() -> {
                    if (response != null && !response.equals("Error") && !response.isEmpty()) {
                        Toast.makeText(this, R.string.rating_saved, Toast.LENGTH_SHORT).show();
                        showRating(Utils.createGson().fromJson(response, Rating.class));
                    } else {
                        Toast.makeText(this, R.string.action_failed, Toast.LENGTH_SHORT).show();
                    }
                });
            } catch (IOException e) {
                handler.post(() -> Toast.makeText(this, R.string.connection_failed, Toast.LENGTH_SHORT).show());
            }
        });
    }

    public void deleteRating(View view) {
        new AlertDialog.Builder(this)
                .setTitle(R.string.delete_rating)
                .setMessage(R.string.delete_rating_message)
                .setPositiveButton(R.string.delete, (dialog, which) -> sendDeleteRating())
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void sendDeleteRating() {
        String token = sessionManager.getToken();
        String url = ratingUrl();

        Executor executor = Executors.newSingleThreadExecutor();
        Handler handler = new Handler(Looper.getMainLooper());

        executor.execute(() -> {
            try {
                String response = Utils.sendRequest(url, null, "DELETE", token);
                handler.post(() -> {
                    // Serveris atsako 204 be turinio, todėl isEmpty() čia netikriname.
                    if (response != null && !response.equals("Error")) {
                        Toast.makeText(this, R.string.rating_deleted, Toast.LENGTH_SHORT).show();
                        showRating(null);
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
