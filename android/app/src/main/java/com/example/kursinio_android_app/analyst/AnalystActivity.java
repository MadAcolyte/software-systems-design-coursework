package com.example.kursinio_android_app.analyst;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import com.example.kursinio_android_app.LoginActivity;
import com.example.kursinio_android_app.R;
import com.example.kursinio_android_app.SessionManager;
import com.example.kursinio_android_app.model.User;

/** Analitiko pagrindinis langas. */
public class AnalystActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.enableEdgeToEdge(getWindow());
        setContentView(R.layout.activity_analyst);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        User user = new SessionManager(this).getCurrentUser();
        if (user == null) {
            LoginActivity.logout(this);
            return;
        }
        TextView welcome = findViewById(R.id.welcomeText);
        welcome.setText(getString(R.string.welcome_format, user.getFullName()));
    }

    public void openCampaigns(View view) {
        Intent intent = new Intent(AnalystActivity.this, CampaignsActivity.class);
        startActivity(intent);
    }

    public void openTrainings(View view) {
        Intent intent = new Intent(AnalystActivity.this, TrainingsActivity.class);
        startActivity(intent);
    }

    public void logout(View view) {
        LoginActivity.logout(this);
    }
}
