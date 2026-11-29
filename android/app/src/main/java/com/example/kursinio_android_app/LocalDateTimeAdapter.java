package com.example.kursinio_android_app;

import com.google.gson.TypeAdapter;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.google.gson.stream.JsonWriter;

import java.io.IOException;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;

/**
 * Gson pats nemoka skaityti LocalDateTime, todėl šis adapteris verčia datą į tekstą ir atgal.
 * Serveris datas siunčia su laiko juosta (pvz. "2026-11-27T10:15:30Z") - jas paverčiame įrenginio laiku.
 */
public class LocalDateTimeAdapter extends TypeAdapter<LocalDateTime> {

    @Override
    public void write(JsonWriter out, LocalDateTime value) throws IOException {
        if (value == null) {
            out.nullValue();
        } else {
            out.value(value.toString());
        }
    }

    @Override
    public LocalDateTime read(JsonReader in) throws IOException {
        if (in.peek() == JsonToken.NULL) {
            in.nextNull();
            return null;
        }
        String text = in.nextString();
        // Data su "Z" arba "+02:00" gale ateina iš serverio, be jos - iš mūsų išsaugotos sesijos.
        if (text.endsWith("Z") || text.matches(".*[+-]\\d{2}:\\d{2}$")) {
            return OffsetDateTime.parse(text).atZoneSameInstant(ZoneId.systemDefault()).toLocalDateTime();
        }
        return LocalDateTime.parse(text);
    }
}
