package com.plestar.wheresapp;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.plestar.wheresapp.common.CountryHelper;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class CountryAdapter extends RecyclerView.Adapter<CountryAdapter.ViewHolder> {

    public interface OnCountryClickListener {
        void onCountrySelected(CountryHelper.CountryItem country);
    }

    private final List<CountryHelper.CountryItem> originalList;
    private final List<CountryHelper.CountryItem> filteredList;
    private final OnCountryClickListener listener;

    public CountryAdapter(List<CountryHelper.CountryItem> countries, OnCountryClickListener listener) {
        this.originalList = countries != null ? countries : new ArrayList<>();
        this.filteredList = new ArrayList<>(this.originalList);
        this.listener = listener;
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_country, parent, false);
        return new ViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        CountryHelper.CountryItem item = filteredList.get(position);
        holder.tvFlag.setText(item.getFlag());
        holder.tvName.setText(item.getName());
        holder.tvCode.setText(item.getCode());

        holder.itemView.setOnClickListener(v -> {
            if (listener != null) {
                listener.onCountrySelected(item);
            }
        });
    }

    @Override
    public int getItemCount() {
        return filteredList.size();
    }

    public void filter(String query) {
        filteredList.clear();
        if (query == null || query.trim().isEmpty()) {
            filteredList.addAll(originalList);
        } else {
            String lower = query.trim().toLowerCase(Locale.getDefault());
            String cleanDigits = lower.replaceAll("[^0-9]", "");
            for (CountryHelper.CountryItem item : originalList) {
                boolean nameMatch = item.getName().toLowerCase(Locale.getDefault()).contains(lower);
                boolean isoMatch = item.getIso().toLowerCase(Locale.getDefault()).contains(lower);
                boolean codeMatch = item.getCode().toLowerCase(Locale.getDefault()).contains(lower);
                boolean digitMatch = !cleanDigits.isEmpty() && item.getCode().replaceAll("[^0-9]", "").contains(cleanDigits);

                if (nameMatch || isoMatch || codeMatch || digitMatch) {
                    filteredList.add(item);
                }
            }
        }
        notifyDataSetChanged();
    }

    public class ViewHolder extends RecyclerView.ViewHolder {
        TextView tvFlag, tvName, tvCode;

        public ViewHolder(@NonNull View itemView) {
            super(itemView);
            tvFlag = itemView.findViewById(R.id.tvCountryFlag);
            tvName = itemView.findViewById(R.id.tvCountryName);
            tvCode = itemView.findViewById(R.id.tvCountryCode);
        }
    }
}
