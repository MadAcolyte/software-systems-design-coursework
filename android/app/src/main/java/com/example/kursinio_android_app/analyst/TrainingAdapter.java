package com.example.kursinio_android_app.analyst;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.TextView;

import com.example.kursinio_android_app.R;
import com.example.kursinio_android_app.Utils;
import com.example.kursinio_android_app.model.Training;

import java.util.List;

public class TrainingAdapter extends ArrayAdapter<Training> {

    public TrainingAdapter(Context context, List<Training> trainings) {
        super(context, R.layout.training_unit_component, trainings);
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        if (convertView == null) {
            convertView = LayoutInflater.from(getContext())
                    .inflate(R.layout.training_unit_component, parent, false);
        }

        Training training = getItem(position);
        TextView title = convertView.findViewById(R.id.trainingTitle);
        TextView description = convertView.findViewById(R.id.trainingDescription);
        TextView createdAt = convertView.findViewById(R.id.trainingCreatedAt);

        title.setText(training.getTitle());
        setOptionalText(description, training.getDescription());
        createdAt.setText(getContext().getString(R.string.created_at_format,
                Utils.formatDate(training.getCreatedAt())));

        return convertView;
    }

    private void setOptionalText(TextView view, String text) {
        // Paslepiame neužpildytą lauką ir atkuriame matomumą kitam mokymui.
        view.setText(text);
        view.setVisibility(Utils.isEmpty(text) ? View.GONE : View.VISIBLE);
    }
}
