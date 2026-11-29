package com.example.kursinio_android_app.employee;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.TextView;

import com.example.kursinio_android_app.Labels;
import com.example.kursinio_android_app.R;
import com.example.kursinio_android_app.Utils;
import com.example.kursinio_android_app.model.EmployeeResult;

import java.util.List;

public class ResultAdapter extends ArrayAdapter<EmployeeResult> {

    public ResultAdapter(Context context, List<EmployeeResult> results) {
        super(context, R.layout.result_unit_component, results);
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        if (convertView == null) {
            convertView = LayoutInflater.from(getContext())
                    .inflate(R.layout.result_unit_component, parent, false);
        }

        EmployeeResult result = getItem(position);
        TextView campaign = convertView.findViewById(R.id.resultCampaign);
        TextView outcome = convertView.findViewById(R.id.resultOutcome);
        TextView dates = convertView.findViewById(R.id.resultDates);

        campaign.setText(result.getCampaignName());
        outcome.setText(Labels.outcome(getContext(), result.getOutcome()));

        String datesText = getContext().getString(R.string.sent_at_format, Utils.formatDate(result.getSentAt()));
        if (result.getDecidedAt() != null) {
            datesText = datesText + "\n"
                    + getContext().getString(R.string.decided_at_format, Utils.formatDate(result.getDecidedAt()));
        }
        dates.setText(datesText);

        return convertView;
    }
}
