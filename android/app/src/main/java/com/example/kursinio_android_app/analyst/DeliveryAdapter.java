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
import com.example.kursinio_android_app.model.DeliveryRecord;

import java.util.List;

public class DeliveryAdapter extends ArrayAdapter<DeliveryRecord> {

    public DeliveryAdapter(Context context, List<DeliveryRecord> deliveries) {
        super(context, R.layout.delivery_unit_component, deliveries);
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        if (convertView == null) {
            convertView = LayoutInflater.from(getContext())
                    .inflate(R.layout.delivery_unit_component, parent, false);
        }

        DeliveryRecord delivery = getItem(position);
        TextView recipient = convertView.findViewById(R.id.deliveryRecipient);
        TextView status = convertView.findViewById(R.id.deliveryStatus);
        TextView sentAt = convertView.findViewById(R.id.deliverySentAt);

        recipient.setText(delivery.getRecipient());
        status.setText(Labels.delivery(getContext(), delivery.getStatus()));
        sentAt.setText(getContext().getString(R.string.sent_at_format, Utils.formatDate(delivery.getSentAt())));

        return convertView;
    }
}
