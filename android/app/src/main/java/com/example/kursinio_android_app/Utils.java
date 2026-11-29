package com.example.kursinio_android_app;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.net.HttpURLConnection;
import java.net.URL;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

public class Utils {
    // 10.0.2.2 emuliatoriuje reiškia kompiuterio localhost.
    // Gale nėra "/", nes Spring Security atmeta adresus su "//".
    public static final String HOME_URL = "http://10.0.2.2:8080";

    public static final String LOGIN_URL = HOME_URL + "/auth/login";
    public static final String ME_URL = HOME_URL + "/auth/me";
    public static final String LOGOUT_URL = HOME_URL + "/auth/logout";

    public static final String CAMPAIGNS_URL = HOME_URL + "/campaigns";

    public static final String ANALYST_TRAININGS_URL = HOME_URL + "/api/analyst/trainings";
    public static final String ANALYST_EMPLOYEES_URL = HOME_URL + "/api/analyst/employees";

    public static final String EMPLOYEE_ASSIGNMENTS_URL = HOME_URL + "/api/employee/training-assignments";
    public static final String EMPLOYEE_TRAININGS_URL = HOME_URL + "/api/employee/trainings";
    public static final String EMPLOYEE_RESULTS_URL = HOME_URL + "/api/employee/results";

    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    public static String sendRequest(String requestUrl, String requestBody, String requestMethod) throws IOException {
        return sendRequest(requestUrl, requestBody, requestMethod, null);
    }

    public static String sendRequest(String requestUrl, String requestBody, String requestMethod, String token) throws IOException {
        URL url = new URL(requestUrl);
        HttpURLConnection httpURLConnection = (HttpURLConnection) url.openConnection();
        httpURLConnection.setRequestMethod(requestMethod);
        httpURLConnection.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
        httpURLConnection.setReadTimeout(15000);
        httpURLConnection.setConnectTimeout(15000);
        httpURLConnection.setRequestProperty("Accept", "application/json");

        // Serveris visoms užklausoms, išskyrus prisijungimą, reikalauja prisijungimo žetono.
        if (token != null) {
            httpURLConnection.setRequestProperty("Authorization", "Bearer " + token);
        }

        // setDoOutput(true) užklausą paverčia POST, todėl jį įjungiame tik kai siunčiame turinį.
        if (requestBody != null) {
            httpURLConnection.setDoInput(true);
            httpURLConnection.setDoOutput(true);
            OutputStream outputStream = httpURLConnection.getOutputStream();
            BufferedWriter bufferedWriter = new BufferedWriter(new OutputStreamWriter(outputStream, "UTF-8"));
            bufferedWriter.write(requestBody);
            bufferedWriter.close();
            outputStream.close();
        }

        int code = httpURLConnection.getResponseCode();
        System.out.println("Response code get " + code);

        // Serveris sėkmę grąžina ne tik 200 (HTTP_OK), bet ir 201, 202 ar 204.
        if (code >= 200 && code < 300) {
            BufferedReader in = new BufferedReader(new InputStreamReader(httpURLConnection.getInputStream()));
            String line;
            StringBuffer response = new StringBuffer();
            while ((line = in.readLine()) != null) {
                response.append(line);
            }
            in.close();
            return response.toString();
        } else {
            return "Error";
        }
    }

    /** Gson, kuris moka skaityti serverio datas. Naudojamas modeliams iš JSON sukurti. */
    public static Gson createGson() {
        return new GsonBuilder()
                .registerTypeAdapter(LocalDateTime.class, new LocalDateTimeAdapter())
                .create();
    }

    public static String formatDate(LocalDateTime date) {
        if (date == null) {
            return "-";
        }
        return date.format(DATE_FORMAT);
    }

    public static boolean isEmpty(String value) {
        return value == null || value.trim().isEmpty();
    }
}
