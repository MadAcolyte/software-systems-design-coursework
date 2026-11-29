package com.example.kursinio_android_app.analyst;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.TextView;

import com.example.kursinio_android_app.Labels;
import com.example.kursinio_android_app.R;
import com.example.kursinio_android_app.model.Campaign;

import java.util.List;

public class CampaignAdapter extends ArrayAdapter<Campaign> {

    public CampaignAdapter(Context context, List<Campaign> campaigns) {
        super(context, R.layout.campaign_unit_component, campaigns);
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        // Pakartotinai panaudojame eilutę, kai vartotojas slenka per sąrašą.
        if (convertView == null) {
            convertView = LayoutInflater.from(getContext())
                    .inflate(R.layout.campaign_unit_component, parent, false);
        }

        Campaign campaign = getItem(position);
        TextView name = convertView.findViewById(R.id.campaignName);
        TextView status = convertView.findViewById(R.id.campaignStatus);
        TextView template = convertView.findViewById(R.id.campaignTemplate);
        TextView targets = convertView.findViewById(R.id.campaignTargets);

        name.setText(campaign.getName());
        status.setText(Labels.campaignStatus(getContext(), campaign.getStatus()));

        if (campaign.getTemplate() != null) {
            template.setText(getContext().getString(R.string.template_format,
                    campaign.getTemplate().getName(), campaign.getTemplate().getDifficulty()));
        } else {
            template.setText("");
        }

        int targetCount = campaign.getTargets() == null ? 0 : campaign.getTargets().size();
        targets.setText(getContext().getString(R.string.targets_format, targetCount));

        return convertView;
    }
}
