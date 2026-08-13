package com.plestar.wheresapp;

import android.view.LayoutInflater;
import android.view.ViewGroup;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;
import com.plestar.wheresapp.databinding.ItemZoneBinding;
import java.util.List;

public class ZoneListAdapter extends RecyclerView.Adapter<ZoneListAdapter.ZoneViewHolder> {
    private final List<ZoneModel> zones;
    private final OnZoneClickListener listener;

    public interface OnZoneClickListener {
        void onZoneClick(String zoneName);
    }

    public static class ZoneModel {
        public String name;
        public String subtitle;
        public int unreadCount;
        public ZoneModel(String name, String subtitle, int unreadCount) {
            this.name = name;
            this.subtitle = subtitle;
            this.unreadCount = unreadCount;
        }
    }

    public ZoneListAdapter(List<ZoneModel> zones, OnZoneClickListener listener) {
        this.zones = zones;
        this.listener = listener;
    }

    public void updateList(List<ZoneModel> newList) {
        zones.clear();
        zones.addAll(newList);
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public ZoneViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemZoneBinding binding = ItemZoneBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false);
        return new ZoneViewHolder(binding);
    }

    @Override
    public void onBindViewHolder(@NonNull ZoneViewHolder holder, int position) {
        ZoneModel zone = zones.get(position);
        holder.binding.tvZoneName.setText(zone.name);
        
        if (zone.subtitle != null && !zone.subtitle.isEmpty()) {
            holder.binding.tvZoneSubtitle.setVisibility(android.view.View.VISIBLE);
            holder.binding.tvZoneSubtitle.setText(zone.subtitle);
        } else {
            holder.binding.tvZoneSubtitle.setVisibility(android.view.View.GONE);
        }
        
        // Show/Hide unread count
        if (zone.unreadCount > 0) {
            holder.binding.tvUnreadCount.setVisibility(android.view.View.VISIBLE);
            holder.binding.tvUnreadCount.setText(String.valueOf(zone.unreadCount));
        } else {
            holder.binding.tvUnreadCount.setVisibility(android.view.View.GONE);
        }

        // Ensure card background is white
        holder.binding.getRoot().setCardBackgroundColor(android.graphics.Color.WHITE);
        
        // Icon logic based on name
        String name = zone.name.toLowerCase().trim();
        if (name.contains("home")) {
            holder.binding.ivZoneIcon.setImageResource(R.drawable.baseline_add_home_24);
            holder.binding.ivZoneIcon.setImageTintList(android.content.res.ColorStateList.valueOf(android.graphics.Color.parseColor("#E91E63")));
        } else if (name.contains("office") || name.contains("work")) {
            holder.binding.ivZoneIcon.setImageResource(R.drawable.baseline_work_24);
            holder.binding.ivZoneIcon.setImageTintList(android.content.res.ColorStateList.valueOf(android.graphics.Color.parseColor("#1976D2")));
        } else if (name.contains("school") || name.contains("college") || name.contains("university")) {
            holder.binding.ivZoneIcon.setImageResource(R.drawable.baseline_school_24);
            holder.binding.ivZoneIcon.setImageTintList(android.content.res.ColorStateList.valueOf(android.graphics.Color.parseColor("#263238")));
        } else if (name.contains("gym") || name.contains("fitness") || name.contains("workout")) {
            holder.binding.ivZoneIcon.setImageResource(R.drawable.outline_fitness_center_24);
            holder.binding.ivZoneIcon.setImageTintList(android.content.res.ColorStateList.valueOf(android.graphics.Color.parseColor("#AD5473")));
        } else if (name.contains("bar") || name.contains("club") || name.contains("pub") || name.contains("drink")) {
            holder.binding.ivZoneIcon.setImageResource(R.drawable.baseline_wine_bar_24);
            holder.binding.ivZoneIcon.setImageTintList(android.content.res.ColorStateList.valueOf(android.graphics.Color.parseColor("#FF9800")));
        } else {
            holder.binding.ivZoneIcon.setImageResource(R.drawable.outline_globe_location_pin_24);
            holder.binding.ivZoneIcon.setImageTintList(android.content.res.ColorStateList.valueOf(android.graphics.Color.parseColor("#1CA960")));
        }

        holder.binding.zoneItemContainer.setOnClickListener(v -> listener.onZoneClick(zone.name));
    }

    @Override
    public int getItemCount() {
        return zones.size();
    }

    static class ZoneViewHolder extends RecyclerView.ViewHolder {
        ItemZoneBinding binding;
        ZoneViewHolder(ItemZoneBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}
