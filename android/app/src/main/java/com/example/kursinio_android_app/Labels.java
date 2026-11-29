package com.example.kursinio_android_app;

import android.content.Context;

/** Serverio reikšmes (pvz. "ACTIVE") paverčia vartotojui suprantamu tekstu iš strings.xml. */
public class Labels {

    public static String campaignStatus(Context context, String status) {
        if (status == null) {
            return "-";
        }
        switch (status) {
            case "DRAFT":
                return context.getString(R.string.status_draft);
            case "ACTIVE":
                return context.getString(R.string.status_active);
            case "PAUSED":
                return context.getString(R.string.status_paused);
            case "COMPLETED":
                return context.getString(R.string.status_completed);
            default:
                return status;
        }
    }

    public static String outcome(Context context, String outcome) {
        if (outcome == null) {
            return "-";
        }
        switch (outcome) {
            case "UNDETERMINED":
                return context.getString(R.string.outcome_undetermined);
            case "FAILED":
                return context.getString(R.string.outcome_failed);
            case "SUCCESSFUL_DETECTION":
                return context.getString(R.string.outcome_detected);
            default:
                return outcome;
        }
    }

    public static String delivery(Context context, String delivery) {
        if (delivery == null) {
            return context.getString(R.string.delivery_not_queued);
        }
        switch (delivery) {
            case "PENDING":
                return context.getString(R.string.delivery_pending);
            case "PROCESSING":
                return context.getString(R.string.delivery_processing);
            case "SENT":
                return context.getString(R.string.delivery_sent);
            case "FAILED":
                return context.getString(R.string.delivery_failed);
            case "UNKNOWN":
                return context.getString(R.string.delivery_unknown);
            default:
                return delivery;
        }
    }

    public static String assignmentStatus(Context context, String status) {
        if ("COMPLETED".equals(status)) {
            return context.getString(R.string.assignment_completed);
        }
        return context.getString(R.string.assignment_pending);
    }
}
