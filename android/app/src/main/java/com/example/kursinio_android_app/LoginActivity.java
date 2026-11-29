package com.example.kursinio_android_app;

import static com.example.kursinio_android_app.Utils.LOGIN_URL;
import static com.example.kursinio_android_app.Utils.LOGOUT_URL;
import static com.example.kursinio_android_app.Utils.ME_URL;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import com.example.kursinio_android_app.analyst.AnalystActivity;
import com.example.kursinio_android_app.employee.EmployeeActivity;
import com.example.kursinio_android_app.model.User;
import com.google.gson.Gson;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

public class LoginActivity extends AppCompatActivity {
    private SessionManager sessionManager;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.enableEdgeToEdge(getWindow());
        setContentView(R.layout.activity_login);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        sessionManager = new SessionManager(this);

        // Jei vartotojas jau prisijungęs, patikriname, ar jo žetonas dar galioja.
        if (sessionManager.getToken() != null) {
            loadCurrentUser(false);
        }
    }

    public void validateUser(View view) {

        TextView email = findViewById(R.id.emailField);
        TextView password = findViewById(R.id.passwordField);

        Gson gson = new Gson();
        JsonObject jsonObject = new JsonObject();
        jsonObject.addProperty("email", email.getText().toString().trim());
        jsonObject.addProperty("password", password.getText().toString());
        String info = gson.toJson(jsonObject);

        Executor executor = Executors.newSingleThreadExecutor();
        Handler handler = new Handler(Looper.getMainLooper());

        setLoginEnabled(false);
        executor.execute(() -> {
            try {
                String response = Utils.sendRequest(LOGIN_URL, info, "POST");
                handler.post(() -> {
                    if (response != null && !response.equals("Error") && !response.isEmpty()
                            && sessionManager.saveToken(response)) {
                        loadCurrentUser(true);
                    } else {
                        setLoginEnabled(true);
                        Toast.makeText(this, R.string.login_failed, Toast.LENGTH_SHORT).show();
                    }
                });
            } catch (IOException e) {
                e.printStackTrace();
                // Toast galima rodyti tik pagrindinėje gijoje, todėl ir klaidą perduodame per handler.
                handler.post(() -> {
                    setLoginEnabled(true);
                    Toast.makeText(this, R.string.connection_failed, Toast.LENGTH_SHORT).show();
                });
            }
        });
    }

    /** Pagal žetoną gauname vartotojo duomenis ir jo rolę. */
    private void loadCurrentUser(boolean showErrors) {
        String token = sessionManager.getToken();

        Executor executor = Executors.newSingleThreadExecutor();
        Handler handler = new Handler(Looper.getMainLooper());

        setLoginEnabled(false);
        executor.execute(() -> {
            try {
                String response = Utils.sendRequest(ME_URL, null, "GET", token);
                handler.post(() -> {
                    if (response != null && !response.equals("Error") && !response.isEmpty()
                            && sessionManager.saveUser(response)) {
                        openHomeActivity(sessionManager.getCurrentUser());
                    } else {
                        sessionManager.clearSession();
                        setLoginEnabled(true);
                        if (showErrors) {
                            Toast.makeText(this, R.string.login_failed, Toast.LENGTH_SHORT).show();
                        }
                    }
                });
            } catch (IOException e) {
                handler.post(() -> {
                    setLoginEnabled(true);
                    Toast.makeText(this, R.string.connection_failed, Toast.LENGTH_SHORT).show();
                });
            }
        });
    }

    /** Analitikas ir darbuotojas turi skirtingus pagrindinius langus. */
    private void openHomeActivity(User user) {
        Intent intent;
        if (user != null && user.isAnalyst()) {
            intent = new Intent(LoginActivity.this, AnalystActivity.class);
        } else if (user != null && user.isEmployee()) {
            intent = new Intent(LoginActivity.this, EmployeeActivity.class);
        } else {
            sessionManager.clearSession();
            setLoginEnabled(true);
            Toast.makeText(this, R.string.role_not_supported, Toast.LENGTH_LONG).show();
            return;
        }
        startActivity(intent);
        finish();
    }

    private void setLoginEnabled(boolean enabled) {
        Button loginButton = findViewById(R.id.loginButton);
        loginButton.setEnabled(enabled);
    }

    /** Atsijungimas: pranešame serveriui, išvalome sesiją ir grįžtame į prisijungimo langą. */
    public static void logout(Activity activity) {
        SessionManager sessionManager = new SessionManager(activity);
        String token = sessionManager.getToken();
        sessionManager.clearSession();

        Executor executor = Executors.newSingleThreadExecutor();
        executor.execute(() -> {
            try {
                Utils.sendRequest(LOGOUT_URL, null, "POST", token);
            } catch (IOException e) {
                // Sesija įrenginyje jau išvalyta, todėl serverio klaida nesvarbi.
            }
        });

        Intent intent = new Intent(activity, LoginActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        activity.startActivity(intent);
        activity.finish();
    }
}
