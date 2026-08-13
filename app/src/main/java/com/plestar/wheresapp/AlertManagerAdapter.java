package com.plestar.wheresapp;

import android.graphics.Color;
import android.text.format.DateFormat;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;
import com.plestar.wheresapp.databinding.ItemAlertBubbleBinding;
import com.plestar.wheresapp.databinding.ItemChatDateHeaderBinding;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class AlertManagerAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
    private static final int TYPE_DATE = 0;
    private static final int TYPE_ALERT = 1;

    // This is the main list that holds both Strings (Dates) and AppNotifications
    private final List<Object> items = new ArrayList<>();

    public AlertManagerAdapter(List<AppNotification> alerts) {
        processAlerts(alerts);
    }

    public void updateList(List<AppNotification> newList) {
        processAlerts(newList);
        notifyDataSetChanged();
    }

    private void processAlerts(List<AppNotification> alerts) {
        items.clear();
        if (alerts == null || alerts.isEmpty()) return;

        String lastDate = "";
        for (AppNotification alert : alerts) {
            String currentDate = getFormattedDate(alert.timestamp);
            if (!currentDate.equals(lastDate)) {
                items.add(currentDate); // Add Date Header string (e.g. "Today")
                lastDate = currentDate;
            }
            items.add(alert); // Add the actual Alert object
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
    public int getItemViewType(int position) {
        // Check the 'items' list, not the 'alerts' list
        return (items.get(position) instanceof String) ? TYPE_DATE : TYPE_ALERT;
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        if (viewType == TYPE_DATE) {
            ItemChatDateHeaderBinding binding = ItemChatDateHeaderBinding.inflate(
                    LayoutInflater.from(parent.getContext()), parent, false);
            return new DateViewHolder(binding);
        } else {
            ItemAlertBubbleBinding binding = ItemAlertBubbleBinding.inflate(
                    LayoutInflater.from(parent.getContext()), parent, false);
            return new AlertViewHolder(binding);
        }
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
        if (getItemViewType(position) == TYPE_DATE) {
            ((DateViewHolder) holder).bind((String) items.get(position));
        } else {
            ((AlertViewHolder) holder).bind((AppNotification) items.get(position));
        }
    }

    @Override
    public int getItemCount() {
        // FIX: Must return the size of the 'items' list which contains headers + alerts
        return items.size();
    }

    public static class DateViewHolder extends RecyclerView.ViewHolder {
        private final ItemChatDateHeaderBinding binding;
        public DateViewHolder(ItemChatDateHeaderBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
        public void bind(String dateText) {
            binding.dateHeaderText.setText(dateText);
        }
    }

    public static class AlertViewHolder extends RecyclerView.ViewHolder {
        private final ItemAlertBubbleBinding binding;
        public AlertViewHolder(ItemAlertBubbleBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }

        public void bind(AppNotification alert) {
            // Time
            long diff = System.currentTimeMillis() - alert.timestamp;
            if (diff < 60000) {
                binding.tvAlertTime.setText("Now");
            } else {
                Calendar cal = Calendar.getInstance(Locale.ENGLISH);
                cal.setTimeInMillis(alert.timestamp);
                binding.tvAlertTime.setText(DateFormat.format("hh:mm a", cal).toString());
            }

            // Message logic: Prepend title if it contains relationship and name
            String displayMsg = alert.message;
            if (alert.title != null && !alert.title.isEmpty() && !alert.message.contains(alert.title)) {
                displayMsg = alert.title + " " + alert.message;
            }
            binding.tvAlertMessage.setText(displayMsg);
            binding.line.setVisibility(View.VISIBLE);

            // Subtitle logic
            if (alert.type != null) {
                switch (alert.type) {
                    case "TIME_ALERT": binding.tvStatus.setText("Time Alert"); break;
                    case "GEOFENCING_ALERT": binding.tvStatus.setText("Zone Alert"); break;
                    case "DISTANCE_ALERT": binding.tvStatus.setText("Distance Alert"); break;
                    case "SPEED_ALERT": binding.tvStatus.setText("Speed Alert"); break;
                    case "BATTERY_ALERT": binding.tvStatus.setText("Battery Alert"); break;
                    default: binding.tvStatus.setText("General Alert"); break;
                }
            }

            // Color Logic - Green for reached, Red for left/dropped/exit/low
            int color;
            String msg = alert.message.toLowerCase();
            if (msg.contains("left") || msg.contains("dropped") || msg.contains("exit") || msg.contains("low")) {
                color = Color.RED;
            } else {
                color = Color.parseColor("#1CA960");
            }

            binding.dot.setBackgroundTintList(android.content.res.ColorStateList.valueOf(color));
            binding.line.setBackgroundColor(color);
            binding.tvAlertTime.setTextColor(color);
        }
    }
}