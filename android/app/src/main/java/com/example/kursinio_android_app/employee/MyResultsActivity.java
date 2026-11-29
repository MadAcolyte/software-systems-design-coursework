package com.example.kursinio_android_app.employee;

import static com.example.kursinio_android_app.Utils.EMPLOYEE_RESULTS_URL;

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
import com.example.kursinio_android_app.model.EmployeeResult;
import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

import java.io.IOException;
import java.lang.reflect.Type;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/** Simuliacijų, kuriose darbuotojas dalyvavo, rezultatai. */
public class MyResultsActivity extends AppCompatActivity {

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
        title.setText(R.string.my_results);

        String token = new SessionManager(this).getToken();

        Executor executor = Executors.newSingleThreadExecutor();
        Handler handler = new Handler(Looper.getMainLooper());

        executor.execute(() -> {
            try {
                String response = Utils.sendRequest(EMPLOYEE_RESULTS_URL, null, "GET", token);
                handler.post(() -> {
                    if (response != null && !response.equals("Error") && !response.isEmpty()) {
                        Gson gson = Utils.createGson();
                        Type listType = new TypeToken<List<EmployeeResult>>() {}.getType();
                        List<EmployeeResult> resultsListFromJson = gson.fromJson(response, listType);
                        showResults(resultsListFromJson);
                    } else {
                        Toast.makeText(this, R.string.request_failed, Toast.LENGTH_SHORT).show();
                    }
                });
            } catch (IOException e) {
                handler.post(() -> Toast.makeText(this, R.string.connection_failed, Toast.LENGTH_SHORT).show());
            }
        });
    }

    private void showResults(List<EmployeeResult> resultsListFromJson) {
        TextView emptyText = findViewById(R.id.emptyText);
        emptyText.setText(R.string.no_results);
        emptyText.setVisibility(resultsListFromJson.isEmpty() ? View.VISIBLE : View.GONE);

        ListView results = findViewById(R.id.list);
        ResultAdapter adapter = new ResultAdapter(this, resultsListFromJson);
        results.setAdapter(adapter);
    }
}
