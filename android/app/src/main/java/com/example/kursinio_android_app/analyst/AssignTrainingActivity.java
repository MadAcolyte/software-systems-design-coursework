package com.example.kursinio_android_app.analyst;

import static com.example.kursinio_android_app.Utils.ANALYST_EMPLOYEES_URL;
import static com.example.kursinio_android_app.Utils.ANALYST_TRAININGS_URL;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.SparseBooleanArray;
import android.view.View;
import android.widget.ArrayAdapter;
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
import com.example.kursinio_android_app.model.Employee;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.reflect.TypeToken;

import java.io.IOException;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/** Mokymo priskyrimas pasirinktiems darbuotojams. */
public class AssignTrainingActivity extends AppCompatActivity {
    private SessionManager sessionManager;
    private long trainingId;
    private List<Employee> employeesListFromJson = new ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.enableEdgeToEdge(getWindow());
        setContentView(R.layout.activity_assign_training);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        sessionManager = new SessionManager(this);
        trainingId = getIntent().getLongExtra("training_id", 0);

        loadEmployees();
    }

    private void loadEmployees() {
        String token = sessionManager.getToken();

        Executor executor = Executors.newSingleThreadExecutor();
        Handler handler = new Handler(Looper.getMainLooper());

        executor.execute(() -> {
            try {
                String response = Utils.sendRequest(ANALYST_EMPLOYEES_URL, null, "GET", token);
                handler.post(() -> {
                    if (response != null && !response.equals("Error") && !response.isEmpty()) {
                        Gson gson = new Gson();
                        Type listType = new TypeToken<List<Employee>>() {}.getType();
                        employeesListFromJson = gson.fromJson(response, listType);
                        showEmployees();
                    } else {
                        Toast.makeText(this, R.string.request_failed, Toast.LENGTH_SHORT).show();
                    }
                });
            } catch (IOException e) {
                handler.post(() -> Toast.makeText(this, R.string.connection_failed, Toast.LENGTH_SHORT).show());
            }
        });
    }

    private void showEmployees() {
        TextView emptyText = findViewById(R.id.emptyText);
        emptyText.setText(employeesListFromJson.isEmpty() ? R.string.no_employees : R.string.select_employees);

        // Paprastas ArrayAdapter su Android žymimąja eilute; tekstas imamas iš Employee.toString().
        ListView employees = findViewById(R.id.employeeList);
        ArrayAdapter<Employee> adapter = new ArrayAdapter<>(this,
                android.R.layout.simple_list_item_multiple_choice, employeesListFromJson);
        employees.setAdapter(adapter);
    }

    public void assignSelected(View view) {
        ListView employees = findViewById(R.id.employeeList);
        SparseBooleanArray checked = employees.getCheckedItemPositions();

        JsonArray employeeIds = new JsonArray();
        for (int i = 0; i < employeesListFromJson.size(); i++) {
            if (checked.get(i)) {
                employeeIds.add(employeesListFromJson.get(i).getId());
            }
        }
        if (employeeIds.isEmpty()) {
            Toast.makeText(this, R.string.select_at_least_one, Toast.LENGTH_SHORT).show();
            return;
        }

        Gson gson = new Gson();
        JsonObject jsonObject = new JsonObject();
        jsonObject.add("employeeIds", employeeIds);
        String info = gson.toJson(jsonObject);

        String token = sessionManager.getToken();
        String url = ANALYST_TRAININGS_URL + "/" + trainingId + "/assignments";

        Executor executor = Executors.newSingleThreadExecutor();
        Handler handler = new Handler(Looper.getMainLooper());

        executor.execute(() -> {
            try {
                String response = Utils.sendRequest(url, info, "POST", token);
                handler.post(() -> {
                    if (response != null && !response.equals("Error") && !response.isEmpty()) {
                        Toast.makeText(this, R.string.training_assigned, Toast.LENGTH_SHORT).show();
                        finish();
                    } else {
                        Toast.makeText(this, R.string.assign_failed, Toast.LENGTH_LONG).show();
                    }
                });
            } catch (IOException e) {
                handler.post(() -> Toast.makeText(this, R.string.connection_failed, Toast.LENGTH_SHORT).show());
            }
        });
    }
}
