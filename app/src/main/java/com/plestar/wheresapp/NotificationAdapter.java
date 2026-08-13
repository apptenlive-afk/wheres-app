package com.plestar.wheresapp;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.text.format.DateUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.plestar.wheresapp.databinding.ItemFriendRequestBinding;
import com.plestar.wheresapp.databinding.ItemNotificationBinding;

import java.util.HashMap;
import java.util.List;
import java.util.Set;

public class NotificationAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
    private static final int TYPE_DEFAULT = 0;
    private static final int TYPE_FRIEND_REQUEST = 1;
    private List<AppNotification> notifications;
    private final Set<Integer> unreadIdsAtStart;

    public NotificationAdapter(List<AppNotification> notifications, Set<Integer> unreadIdsAtStart) {
        this.notifications = notifications;
        this.unreadIdsAtStart = unreadIdsAtStart;
    }

    @Override
    public int getItemViewType(int position) {
        if ("friend_request".equals(notifications.get(position).type)) {
            return TYPE_FRIEND_REQUEST;
        }
        return TYPE_DEFAULT;
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        LayoutInflater inflater = LayoutInflater.from(parent.getContext());
        if (viewType == TYPE_FRIEND_REQUEST) {
            ItemFriendRequestBinding binding = ItemFriendRequestBinding.inflate(inflater, parent, false);
            return new FriendRequestViewHolder(binding);
        } else {
            ItemNotificationBinding binding = ItemNotificationBinding.inflate(inflater, parent, false);
            return new DefaultViewHolder(binding);
        }
    }

    public void updateData(List<AppNotification> newList) {
        this.notifications = newList;
        notifyDataSetChanged();
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
        Context context = holder.itemView.getContext();
        AppNotification item = notifications.get(position);
        if (holder instanceof FriendRequestViewHolder) {
            bindFriendRequest((FriendRequestViewHolder) holder, item, context);
        } else {
            bindDefaultNotification((DefaultViewHolder) holder, item, context);
        }
    }

    private void bindFriendRequest(FriendRequestViewHolder holder, AppNotification item, Context context) {
        holder.binding.tvRequesterName.setText(item.message);

        // Set device type icon
        if (item.deviceType != null) {
            holder.binding.ivDeviceType.setVisibility(View.VISIBLE);
            switch (item.deviceType) {
                case "wear":
                    holder.binding.ivDeviceType.setImageResource(R.drawable.ic_device_wear);
                    break;
                case "car":
                    holder.binding.ivDeviceType.setImageResource(R.drawable.ic_device_car);
                    break;
                default:
                    holder.binding.ivDeviceType.setImageResource(R.drawable.ic_device_mobile);
                    break;
            }
        } else {
            holder.binding.ivDeviceType.setVisibility(View.GONE);
        }

        boolean shouldShowAsUnread = !item.isRead || (unreadIdsAtStart != null && unreadIdsAtStart.contains(item.id));
        if (shouldShowAsUnread) {
            holder.binding.cardNotification.setBackgroundColor(Color.parseColor("#E1FFE4"));
            holder.binding.unreadIndicator.setVisibility(View.VISIBLE);
            holder.binding.tvRequesterName.setTypeface(null, Typeface.BOLD);
            holder.binding.tvRequesterName.setTextSize(18);
        } else {
            holder.binding.cardNotification.setBackgroundColor(Color.WHITE);
            holder.binding.unreadIndicator.setVisibility(View.GONE);
            holder.binding.tvRequesterName.setTypeface(null, Typeface.NORMAL);
            holder.binding.tvRequesterName.setTextSize(16);
        }

        if ("pending".equals(item.requestStatus)) {
            holder.binding.btnAccept.setVisibility(View.VISIBLE);
            holder.binding.btnDecline.setVisibility(View.VISIBLE);
            holder.binding.tvStatus.setVisibility(View.GONE);
        } else {
            holder.binding.btnAccept.setVisibility(View.GONE);
            holder.binding.btnDecline.setVisibility(View.GONE);
            holder.binding.tvStatus.setVisibility(View.VISIBLE);
            holder.binding.tvStatus.setText(item.requestStatus.toUpperCase());
            holder.binding.tvStatus.setTextColor("accepted".equals(item.requestStatus) ? Color.parseColor("#27AE60") : Color.RED);
        }

        holder.binding.btnAccept.setOnClickListener(v -> handleRequest(context, item, "accepted", holder));
        holder.binding.btnDecline.setOnClickListener(v -> handleRequest(context, item, "declined", holder));
    }

    private void bindDefaultNotification(DefaultViewHolder holder, AppNotification item, Context context) {
        if (item.message == null || item.message.isEmpty()) {
            holder.binding.tvNotificationMessage.setVisibility(View.GONE);
        } else {
            holder.binding.tvNotificationMessage.setVisibility(View.VISIBLE);
        }

        if (item.type != null && item.type.contains("ALERT")) {
            holder.binding.tvNotificationMessage.setText(item.title + " " + item.message);
        } else {
            holder.binding.tvNotificationMessage.setText(item.message);
        }

        holder.binding.tvNotificationTime.setText(android.text.format.DateUtils.getRelativeTimeSpanString(item.timestamp));

        boolean shouldShowAsUnread = !item.isRead || (unreadIdsAtStart != null && unreadIdsAtStart.contains(item.id));
        if (shouldShowAsUnread) {
            holder.binding.cardNotification.setCardBackgroundColor(Color.parseColor("#E1FFE4"));
            holder.binding.unreadIndicator.setVisibility(View.VISIBLE);
            holder.binding.tvNotificationTitle.setTypeface(null, Typeface.BOLD);
            holder.binding.tvNotificationTitle.setTextSize(18);
            holder.binding.tvNotificationMessage.setTextSize(16);
            holder.binding.tvNotificationTime.setTextSize(14);
            holder.binding.ivNotificationIcon.setImageTintList(ColorStateList.valueOf(ContextCompat.getColor(context, R.color.primary_green)));
        } else {
            holder.binding.cardNotification.setCardBackgroundColor(Color.WHITE);
            holder.binding.unreadIndicator.setVisibility(View.GONE);
            holder.binding.tvNotificationTitle.setTypeface(null, Typeface.NORMAL);
            holder.binding.tvNotificationTitle.setTextSize(16);
            holder.binding.tvNotificationMessage.setTextSize(14);
            holder.binding.tvNotificationTime.setTextSize(12);
            holder.binding.ivNotificationIcon.setImageTintList(ColorStateList.valueOf(Color.parseColor("#424242")));
        }
        holder.binding.iconBackground.setBackgroundTintList(ColorStateList.valueOf(Color.parseColor("#F0F0F0")));
        if ("friend_request_status".equals(item.type)) {
            boolean isAccepted = item.title != null && item.title.toLowerCase().contains("accepted");
            if (isAccepted) {
                holder.binding.ivNotificationIcon.setImageResource(R.drawable.baseline_check_circle_24);
                holder.binding.ivNotificationIcon.setImageTintList(ColorStateList.valueOf(ContextCompat.getColor(context, R.color.primary_green)));
            } else {
                // Declined
                holder.binding.ivNotificationIcon.setImageResource(R.drawable.close);
                holder.binding.ivNotificationIcon.setImageTintList(ColorStateList.valueOf(Color.parseColor("#E74C3C"))); // Soft Red
            }
        } else {
            holder.binding.ivNotificationIcon.setImageResource(R.drawable.megaphone);
            holder.binding.ivNotificationIcon.setImageTintList(ColorStateList.valueOf(ContextCompat.getColor(context, R.color.primary_green)));
        }
        if (item.type != null) {
            switch (item.type) {
                case "TIME_ALERT": holder.binding.tvNotificationTitle.setText("Time Interval Alert"); break;
                case "GEOFENCING_ALERT": holder.binding.tvNotificationTitle.setText("Zone Alert"); break;
                case "DISTANCE_ALERT": holder.binding.tvNotificationTitle.setText("Distance Interval Alert"); break;
                case "SPEED_ALERT": holder.binding.tvNotificationTitle.setText("Speed Alert"); break;
                case "BATTERY_ALERT": holder.binding.tvNotificationTitle.setText("Battery Low Alert"); break;
                default: holder.binding.tvNotificationTitle.setText(item.title); break;
            }
        }
    }

    private void handleRequest(Context context, AppNotification item, String status, FriendRequestViewHolder holder) {
        String action = "accepted".equals(status) ? "Accept" : "Decline";
        String message = action + " friend request from " + item.title + "?";

        new com.google.android.material.dialog.MaterialAlertDialogBuilder(context, R.style.CustomMaterialAlertDialog)
                .setTitle(action + " Request")
                .setMessage(message)
                .setPositiveButton(action, (dialog, which) -> {
                    performRequestAction(context, item, status, holder);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void performRequestAction(Context context, AppNotification item, String status, FriendRequestViewHolder holder) {
        if (context instanceof HomeActivity) {
            ((HomeActivity) context).setGlobalLoading(true);
        }
        holder.binding.btnAccept.setEnabled(false);
        holder.binding.btnDecline.setEnabled(false);
        String myId = context.getSharedPreferences("app", Context.MODE_PRIVATE).getString("user_id", "");
        DatabaseReference root = FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL).getReference();
        String requesterId = item.userId;
        HashMap<String, Object> updates = new HashMap<>();
        String requestPath = "friend_requests/" + myId + "/" + requesterId;

        updates.put(requestPath + "/status", status);
        updates.put(requestPath + "/notified", false);
        if ("accepted".equals(status)) {
            updates.put("friends/" + myId + "/" + requesterId, "Friends");
            updates.put("friends/" + requesterId + "/" + myId, "Friends");
            // Set history privacy to true for both when accepted
            updates.put("history_privacy/" + myId + "/" + requesterId, true);
            updates.put("history_privacy/" + requesterId + "/" + myId, true);
        }

        root.updateChildren(updates).addOnSuccessListener(aVoid -> {
            new Thread(() -> AppDatabase.getInstance(context).notificationDao().updateRequestStatusById(item.id, status)).start();

            item.requestStatus = status;
            holder.binding.btnAccept.setVisibility(View.GONE);
            holder.binding.btnDecline.setVisibility(View.GONE);
            holder.binding.tvStatus.setVisibility(View.VISIBLE);
            holder.binding.tvStatus.setText(status.toUpperCase());
            holder.binding.tvStatus.setTextColor("accepted".equals(status) ? Color.parseColor("#27AE60") : Color.RED);

            if ("accepted".equals(status)) {
                ContactHelper helper = new ContactHelper(context, null);
                helper.startFriendSync();
            }

            Toast.makeText(context, "Request " + status, Toast.LENGTH_SHORT).show();
            if (context instanceof HomeActivity) {
                ((HomeActivity) context).setGlobalLoading(false);
            }
        }).addOnFailureListener(e -> {
            if (context instanceof HomeActivity) {
                ((HomeActivity) context).setGlobalLoading(false);
            }
            holder.binding.btnAccept.setEnabled(true);
            holder.binding.btnDecline.setEnabled(true);
            Toast.makeText(context, "Error: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        });
    }

    @Override
    public int getItemCount() {
        return notifications.size();
    }

    public static class DefaultViewHolder extends RecyclerView.ViewHolder {
        final ItemNotificationBinding binding;
        public DefaultViewHolder(ItemNotificationBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }

    public static class FriendRequestViewHolder extends RecyclerView.ViewHolder {
        final ItemFriendRequestBinding binding;
        public FriendRequestViewHolder(ItemFriendRequestBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}
