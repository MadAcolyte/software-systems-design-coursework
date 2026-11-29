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
import com.example.kursinio_android_app.model.TrainingAssignment;

import java.util.List;

public class AssignmentAdapter extends ArrayAdapter<TrainingAssignment> {

    public AssignmentAdapter(Context context, List<TrainingAssignment> assignments) {
        super(context, R.layout.assignment_unit_component, assignments);
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        if (convertView == null) {
            convertView = LayoutInflater.from(getContext())
                    .inflate(R.layout.assignment_unit_component, parent, false);
        }

        TrainingAssignment assignment = getItem(position);
        TextView title = convertView.findViewById(R.id.assignmentTitle);
        TextView status = convertView.findViewById(R.id.assignmentStatus);
        TextView description = convertView.findViewById(R.id.assignmentDescription);
        TextView date = convertView.findViewById(R.id.assignmentDate);

        title.setText(assignment.getTraining().getTitle());
        status.setText(Labels.assignmentStatus(getContext(), assignment.getStatus()));
        setOptionalText(description, assignment.getTraining().getDescription());
        date.setText(getContext().getString(R.string.assigned_at_format, Utils.formatDate(assignment.getAssignedAt())));

        return convertView;
    }

    private void setOptionalText(TextView view, String text) {
        view.setText(text);
        view.setVisibility(Utils.isEmpty(text) ? View.GONE : View.VISIBLE);
    }
}
