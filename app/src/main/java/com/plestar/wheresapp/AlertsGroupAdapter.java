package com.plestar.wheresapp;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.google.android.material.card.MaterialCardView;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class AlertsGroupAdapter extends ArrayAdapter<NotificationGroup> {
    private String level;
    DatabaseReference profilesRef;
    public AlertsGroupAdapter(Context context, List<NotificationGroup> groups, String level) {
        super(context, 0, groups);
        this.level = level;
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        if (convertView == null) {
            convertView = LayoutInflater.from(getContext()).inflate(R.layout.item_alert_group, parent, false);
        }
        profilesRef = FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL).getReference("users");
        NotificationGroup group = getItem(position);

        TextView name = convertView.findViewById(R.id.contactName);
        TextView msg = convertView.findViewById(R.id.lastAlertMessage);
        TextView time = convertView.findViewById(R.id.alertTime);
        TextView badge = convertView.findViewById(R.id.unreadBadge);
        ImageView icon = convertView.findViewById(R.id.avatorIcon);
        name.setText(group.title); // User Name
        msg.setText(group.message); // Last Alert (e.g. "Distance > 5km")
        msg.setVisibility(View.GONE);
        SimpleDateFormat sdf = new SimpleDateFormat("hh:mm a", Locale.getDefault());
        time.setText(sdf.format(new Date(group.timestamp)));
        if (level.equals("CATEGORIES")) {
            int color = ContextCompat.getColor(getContext(), R.color.switchOnColor);
            int iconRes;
            switch (group.type) {
                case "TIME_ALERT":
                    iconRes = R.drawable.time_alert;// Google Blue
                    break;
                case "GEOFENCING_ALERT":
                    iconRes = R.drawable.location; // Google Red
                    break;
                case "DISTANCE_ALERT":
                    iconRes = R.drawable.route; // Google Green
                    break;
                case "SPEED_ALERT":
                    iconRes = R.drawable.speed_alert; // Google Yellow
                    break;
                case "BATTERY_ALERT":
                    iconRes = R.drawable.battery_alert; // Deep Purple
                    break;
                default:
                    iconRes = R.drawable.alerts;// Blue Grey
                    break;
            }
            icon.setImageResource(iconRes);
            icon.setColorFilter(color);
            icon.setBackgroundResource(R.drawable.circle_background);
            if (icon.getBackground() != null) {
                //icon.getBackground().setTint(color);
                icon.getBackground().setAlpha(40); // 40/255 is roughly 15% opacity (very soft)
            }

            int padding = (int) (4 * getContext().getResources().getDisplayMetrics().density);
            icon.setPadding(padding, padding, padding, padding);
            name.setText(group.title);
            msg.setText(group.message);
            msg.setVisibility(View.GONE);
            time.setVisibility(View.GONE); // No time for categories
        } else {
            icon.setImageResource(R.drawable.user); // Use your user icon
            name.setText(group.title);
            msg.setVisibility(View.GONE);
            time.setVisibility(View.VISIBLE);
            time.setText(sdf.format(new Date(group.timestamp)));
            if (group.userId != null) {
                profilesRef.child(group.userId).child("profilePic").addListenerForSingleValueEvent(new ValueEventListener() {
                    @Override
                    public void onDataChange(@NonNull DataSnapshot snapshot) {
                        String imageUrl = snapshot.getValue(String.class);
                        if (imageUrl != null && !imageUrl.isEmpty()) {
                            // Use Glide with caching to prevent lag
                            Glide.with(getContext())
                                    .load(imageUrl)
                                    .circleCrop()
                                    .diskCacheStrategy(DiskCacheStrategy.ALL) // Cache for speed
                                    .placeholder(R.drawable.user)
                                    .into(icon);
                        }
                    }
                    @Override
                    public void onCancelled(@NonNull DatabaseError error) {}
                });
            }
        }
        if (group.unreadCount > 0) {
            name.setTypeface(null, Typeface.BOLD);
            badge.setText(String.valueOf(group.unreadCount));
            badge.setVisibility(View.VISIBLE);
            time.setTextColor(ContextCompat.getColor(getContext(), R.color.primary_green));
        } else {
            name.setTypeface(null, Typeface.NORMAL);
            badge.setVisibility(View.GONE);
            time.setTextColor(Color.parseColor("#9E9E9E"));
        }
        return convertView;
    }
    public void updateData(List<NotificationGroup> newGroups) {
        this.clear(); // Clear the internal list of the adapter
        if (newGroups != null) {
            this.addAll(newGroups); // Add the new data
        }
        notifyDataSetChanged(); // Trigger the UI refresh
    }
}