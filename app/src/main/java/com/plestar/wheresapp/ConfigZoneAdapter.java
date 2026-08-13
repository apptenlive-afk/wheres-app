package com.plestar.wheresapp;

import android.content.res.ColorStateList;
import android.graphics.Color;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;
import com.plestar.wheresapp.databinding.ItemZoneConfigBinding;
import java.util.List;

public class ConfigZoneAdapter extends RecyclerView.Adapter<ConfigZoneAdapter.ViewHolder> {
    private final List<String> zones;
    private final OnZoneActionListener listener;

    public interface OnZoneActionListener {
        void onZoneClick(String fullData);
        void onZoneDelete(String fullData);
    }

    public ConfigZoneAdapter(List<String> zones, OnZoneActionListener listener) {
        this.zones = zones;
        this.listener = listener;
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemZoneConfigBinding binding = ItemZoneConfigBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false);
        return new ViewHolder(binding);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        String fullData = zones.get(position);
        String[] parts = fullData.split("\\|");
        String name = parts[0];
        
        holder.binding.tvZoneName.setText(name);
        
        // Icon logic based on name
        if (name.equalsIgnoreCase("home")) {
            holder.binding.ivZoneIcon.setImageResource(R.drawable.baseline_add_home_24);
            holder.binding.ivZoneIcon.setImageTintList(ColorStateList.valueOf(Color.parseColor("#E91E63")));
        } else if (name.equalsIgnoreCase("office")) {
            holder.binding.ivZoneIcon.setImageResource(R.drawable.baseline_work_24);
            holder.binding.ivZoneIcon.setImageTintList(ColorStateList.valueOf(Color.parseColor("#1976D2")));
        } else if (name.equalsIgnoreCase("school")) {
            holder.binding.ivZoneIcon.setImageResource(R.drawable.baseline_school_24);
            holder.binding.ivZoneIcon.setImageTintList(ColorStateList.valueOf(Color.parseColor("#263238")));
        } else if (name.equalsIgnoreCase("gym")) {
            holder.binding.ivZoneIcon.setImageResource(R.drawable.outline_fitness_center_24);
            holder.binding.ivZoneIcon.setImageTintList(ColorStateList.valueOf(Color.parseColor("#AD5473")));
        } else if (name.equalsIgnoreCase("bar")) {
            holder.binding.ivZoneIcon.setImageResource(R.drawable.baseline_wine_bar_24);
            holder.binding.ivZoneIcon.setImageTintList(ColorStateList.valueOf(Color.parseColor("#FF9800")));
        } else {
            holder.binding.ivZoneIcon.setImageResource(R.drawable.outline_globe_location_pin_24);
            holder.binding.ivZoneIcon.setImageTintList(ColorStateList.valueOf(Color.parseColor("#1CA960")));
        }

        holder.binding.getRoot().setOnClickListener(v -> listener.onZoneClick(fullData));
        holder.binding.btnDeleteZone.setOnClickListener(v -> listener.onZoneDelete(fullData));
    }

    @Override
    public int getItemCount() {
        return zones.size();
    }

    static class ViewHolder extends RecyclerView.ViewHolder {
        ItemZoneConfigBinding binding;
        ViewHolder(ItemZoneConfigBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}
