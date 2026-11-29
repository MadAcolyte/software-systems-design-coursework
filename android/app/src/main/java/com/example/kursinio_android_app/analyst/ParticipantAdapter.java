package com.example.kursinio_android_app.analyst;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.TextView;

import com.example.kursinio_android_app.Labels;
import com.example.kursinio_android_app.R;
import com.example.kursinio_android_app.Utils;
import com.example.kursinio_android_app.model.Participant;

import java.util.List;

public class ParticipantAdapter extends ArrayAdapter<Participant> {

    public ParticipantAdapter(Context context, List<Participant> participants) {
        super(context, R.layout.participant_unit_component, participants);
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        if (convertView == null) {
            convertView = LayoutInflater.from(getContext())
                    .inflate(R.layout.participant_unit_component, parent, false);
        }

        Participant participant = getItem(position);
        TextView name = convertView.findViewById(R.id.participantName);
        TextView email = convertView.findViewById(R.id.participantEmail);
        TextView outcome = convertView.findViewById(R.id.participantOutcome);
        TextView delivery = convertView.findViewById(R.id.participantDelivery);

        name.setText(participant.getFullName());
        email.setText(participant.getEmail());
        outcome.setText(getContext().getString(R.string.outcome_format,
                Labels.outcome(getContext(), participant.getOutcome())));

        String deliveryText = Labels.delivery(getContext(), participant.getDelivery());
        if (participant.getSentAt() != null) {
            deliveryText = deliveryText + " · " + Utils.formatDate(participant.getSentAt());
        }
        delivery.setText(getContext().getString(R.string.delivery_format, deliveryText));

        return convertView;
    }
}
