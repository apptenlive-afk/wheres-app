package com.plestar.wheresapp;

import android.content.Context;
import android.graphics.Color;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;

import com.plestar.wheresapp.databinding.ItemAlertBubbleBinding;
import com.plestar.wheresapp.databinding.ItemChatDateHeaderBinding;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class AlertDetailsAdapter extends BaseAdapter {
    private Context context;
    private List<Object> items = new ArrayList<>();

    private static final int TYPE_MESSAGE = 0;
    private static final int TYPE_DATE = 1;

    public AlertDetailsAdapter(Context context, List<AppNotification> notifications) {
        this.context = context;
        processNotifications(notifications);
    }

    public void updateData(List<AppNotification> notifications) {
        processNotifications(notifications);
        notifyDataSetChanged();
    }

    private void processNotifications(List<AppNotification> notifications) {
        items.clear();
        if (notifications == null || notifications.isEmpty()) return;

        String lastDate = "";
        for (AppNotification note : notifications) {
            String currentDate = getFormattedDate(note.timestamp);
            if (!currentDate.equals(lastDate)) {
                items.add(currentDate);
                lastDate = currentDate;
            }
            items.add(note);
        }
    }

    private String getFormattedDate(long timestamp) {
        Calendar smsTime = Calendar.getInstance();
        smsTime.setTimeInMillis(timestamp);
        Calendar now = Calendar.getInstance();

        if (now.get(Calendar.DATE) == smsTime.get(Calendar.DATE) &&
                now.get(Calendar.MONTH) == smsTime.get(Calendar.MONTH) &&
                now.get(Calendar.YEAR) == smsTime.get(Calendar.YEAR)) {
            return "Today";
        } else if (now.get(Calendar.DATE) - smsTime.get(Calendar.DATE) == 1) {
            return "Yesterday";
        } else {
            return new SimpleDateFormat("MMMM dd, yyyy", Locale.getDefault()).format(new Date(timestamp));
        }
    }

    @Override
    public int getViewTypeCount() { return 2; }

    @Override
    public int getItemViewType(int position) {
        return (items.get(position) instanceof String) ? TYPE_DATE : TYPE_MESSAGE;
    }

    @Override
    public int getCount() { return items.size(); }

    @Override
    public Object getItem(int position) { return items.get(position); }

    @Override
    public long getItemId(int position) { return position; }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        int type = getItemViewType(position);
        LayoutInflater inflater = LayoutInflater.from(context);

        if (type == TYPE_DATE) {
            ItemChatDateHeaderBinding dateBinding;
            if (convertView == null) {
                dateBinding = ItemChatDateHeaderBinding.inflate(inflater, parent, false);
                convertView = dateBinding.getRoot();
                convertView.setTag(dateBinding);
            } else {
                dateBinding = (ItemChatDateHeaderBinding) convertView.getTag();
            }
            dateBinding.dateHeaderText.setText((String) items.get(position));
        } else {
            ItemAlertBubbleBinding alertBinding;
            if (convertView == null) {
                alertBinding = ItemAlertBubbleBinding.inflate(inflater, parent, false);
                convertView = alertBinding.getRoot();
                convertView.setTag(alertBinding);
            } else {
                alertBinding = (ItemAlertBubbleBinding) convertView.getTag();
            }

            AppNotification alert = (AppNotification) items.get(position);
            String displayMsg = alert.message;
            if (alert.title != null && !alert.title.isEmpty() && !alert.message.contains(alert.title)) {
                displayMsg = alert.title + " " + alert.message;
            }
            alertBinding.tvAlertMessage.setText(displayMsg);
            alertBinding.tvAlertTime.setText(new SimpleDateFormat("hh:mm a", Locale.getDefault()).format(new Date(alert.timestamp)));

            if ("TIME_ALERT".equals(alert.type)) {
                alertBinding.tvStatus.setText("Time Alert");
            } else if ("GEOFENCING_ALERT".equals(alert.type)) {
                alertBinding.tvStatus.setText("Zone Alert");
            } else if ("DISTANCE_ALERT".equals(alert.type)) {
                alertBinding.tvStatus.setText("Distance Alert");
            } else if ("SPEED_ALERT".equals(alert.type)) {
                alertBinding.tvStatus.setText("Speed Alert");
            } else if ("BATTERY_ALERT".equals(alert.type)) {
                alertBinding.tvStatus.setText("Battery Alert");
            } else {
                alertBinding.tvStatus.setText("Alert");
            }

            int color;
            String msg = alert.message.toLowerCase();
            if (msg.contains("left") || msg.contains("low") || msg.contains("exit")) {
                color = Color.RED;
            } else {
                color = Color.parseColor("#1CA960");
            }

            alertBinding.dot.setBackgroundTintList(android.content.res.ColorStateList.valueOf(color));
            alertBinding.line.setBackgroundColor(color);
            alertBinding.tvAlertTime.setTextColor(color);
        }
        return convertView;
    }
}
