package com.plestar.wheresapp;

import android.content.Context;
import android.graphics.Typeface;
import android.text.format.DateUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.plestar.wheresapp.common.RoutePoint;
import com.plestar.wheresapp.databinding.ItemRouteTimelineBinding;

import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class TimelineAdapter extends RecyclerView.Adapter<TimelineAdapter.ViewHolder> {

    private final List<RoutePoint> routeList;
    private String targetId;
    private String targetName;
    private String targetPhone;
    private String targetPic;
    private Map<String, String> addressCache;
    private final java.util.Set<Integer> expandedPositions = new java.util.HashSet<>();

    public TimelineAdapter(List<RoutePoint> routeList, String targetId, String targetName, String targetPhone, String targetPic, Map<String, String> sharedCache) {
        this.routeList = routeList;
        this.targetId = targetId;
        this.targetName = targetName;
        this.targetPhone = targetPhone;
        this.targetPic = targetPic;
        this.addressCache = sharedCache != null ? sharedCache : new HashMap<>();
    }

    public void updateTargetInfo(String targetId, String targetName, String targetPhone, String targetPic) {
        this.targetId = targetId;
        this.targetName = targetName;
        this.targetPhone = targetPhone;
        this.targetPic = targetPic;
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemRouteTimelineBinding binding = ItemRouteTimelineBinding.inflate(
                LayoutInflater.from(parent.getContext()), parent, false);
        return new ViewHolder(binding);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        RoutePoint point = routeList.get(position);
        Context context = holder.itemView.getContext();

        if (point.lastUpdated <= 0) {
            holder.itemView.setVisibility(View.GONE);
            return;
        }
        holder.itemView.setVisibility(View.VISIBLE);

        if (position == 0 && !expandedPositions.contains(-1)) {
            expandedPositions.add(0);
            expandedPositions.add(-1);
        }

        long timeInMillis = point.lastUpdated;
        String timeDisplay;
        boolean showDate;

        if (position == 0) {
            showDate = true;
        } else {
            RoutePoint prevPoint = routeList.get(position - 1);
            showDate = !isSameDay(timeInMillis, prevPoint.lastUpdated);
        }

        String timeOnly = android.text.format.DateFormat.getTimeFormat(context).format(new Date(timeInMillis));
        if (showDate) {
            String dateStr = DateUtils.isToday(timeInMillis) ? "Today" :
                    DateUtils.formatDateTime(context, timeInMillis, DateUtils.FORMAT_SHOW_DATE);
            timeDisplay = dateStr + " | " + timeOnly;
        } else {
            timeDisplay = timeOnly;
        }

        if (position == 0 && point.stayEndTime == 0) {
            holder.binding.tvTime.setText("Live");
            holder.binding.tvTime.setTextColor(ContextCompat.getColor(context, R.color.primary_green));
            holder.binding.tvTime.setTextSize(16);
            holder.binding.tvPlaceName.setTypeface(null, Typeface.BOLD);
        } else {
            holder.binding.tvTime.setText(timeDisplay);
            holder.binding.tvTime.setTextColor(0xFF212121);
            holder.binding.tvTime.setTextSize(14);
            holder.binding.tvPlaceName.setTypeface(null, Typeface.NORMAL);
        }

        boolean isExpanded = expandedPositions.contains(position);
        setupAddress(holder, point, isExpanded);

        // Handle See In Map Link UI
        String place = holder.binding.tvPlaceName.getText().toString();
        String fullAddr = holder.binding.tvFullAddress.getText().toString();

        if (isExpanded && targetId != null && !targetId.isEmpty() && !place.isEmpty() && !place.contains("Loading") && !place.contains("unavailable")) {
            // Apply Underline Span and Green Color to look like a beautiful link
            android.text.SpannableString content = new android.text.SpannableString("Set Alert");
            content.setSpan(new android.text.style.UnderlineSpan(), 0, content.length(), 0);
            content.setSpan(new android.text.style.ForegroundColorSpan(ContextCompat.getColor(context, R.color.primary_green)), 0, content.length(), 0);
            holder.binding.tvSetAlert.setText(content);

            holder.binding.tvSetAlert.setOnClickListener(v -> {
                if (context instanceof HomeActivity) {
                    ((HomeActivity) context).replaceFragmentWithAlertConfig(targetId, targetName, point.latitude, point.longitude, place);
                }
            });

            android.text.SpannableString mapContent = new android.text.SpannableString("See on Map");
            mapContent.setSpan(new android.text.style.UnderlineSpan(), 0, mapContent.length(), 0);
            mapContent.setSpan(new android.text.style.ForegroundColorSpan(ContextCompat.getColor(context, R.color.primary_green)), 0, mapContent.length(), 0);
            holder.binding.tvSeeInMap.setText(mapContent);

            holder.binding.tvSeeInMap.setOnClickListener(v -> {
                if (context instanceof HomeActivity) {
                    ((HomeActivity) context).showSnapshotOnMap(
                            point.latitude, 
                            point.longitude, 
                            targetName, 
                            targetPhone, 
                            targetPic,
                            place,
                            fullAddr,
                            point.lastUpdated, 
                            point.stayEndTime);
                }
            });
        }

        holder.itemView.setOnClickListener(v -> {
            if (expandedPositions.contains(position)) {
                expandedPositions.remove(position);
            } else {
                expandedPositions.add(position);
            }
            notifyItemChanged(position);
        });
    }

    private void setupAddress(ViewHolder holder, RoutePoint point, boolean isExpanded) {
        String cacheKey = String.format(Locale.US, "%.4f,%.4f", point.latitude, point.longitude);
        String fullAddress = addressCache.get(cacheKey);
        
        if (fullAddress == null && point.tempAddress != null) {
            fullAddress = point.tempAddress;
        }

        if (fullAddress != null) {
            displayAddress(holder, fullAddress, isExpanded);
        } else {
            holder.binding.tvPlaceName.setText("Loading location...");
            holder.binding.layoutExpandable.setVisibility(isExpanded ? View.VISIBLE : View.GONE);
            fetchAddress(holder, point, cacheKey);
        }
    }

    private void displayAddress(ViewHolder holder, String fullAddress, boolean isExpanded) {
        // We use a pipe '|' to strictly separate Landmark (Title) from Full Address
        String[] parts = fullAddress.split("\\|", 2);
        holder.binding.tvPlaceName.setText(parts[0].trim());

        if (isExpanded) {
            holder.binding.layoutExpandable.setVisibility(View.VISIBLE);
            if (parts.length > 1) {
                holder.binding.tvFullAddress.setText(parts[1].trim());
                holder.binding.tvFullAddress.setVisibility(View.VISIBLE);
            } else {
                holder.binding.tvFullAddress.setVisibility(View.GONE);
            }
        } else {
            holder.binding.layoutExpandable.setVisibility(View.GONE);
        }
    }

    private void fetchAddress(ViewHolder holder, RoutePoint point, String cacheKey) {
        // User has set quota for Places API and wants exact landmark names in Timeline History.
        LocationUtils.getAddressFromCoords(holder.itemView.getContext(), point.latitude, point.longitude, true, resultToDisplay -> {
            point.tempAddress = resultToDisplay;
            addressCache.put(cacheKey, resultToDisplay);
            
            final int pos = holder.getBindingAdapterPosition();
            if (pos != RecyclerView.NO_POSITION) {
                notifyItemChanged(pos);
            }
        });
    }

    @Override
    public int getItemCount() {
        return routeList.size();
    }

    public static class ViewHolder extends RecyclerView.ViewHolder {
        ItemRouteTimelineBinding binding;

        public ViewHolder(ItemRouteTimelineBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }

    private boolean isSameDay(long t1, long t2) {
        Calendar cal1 = Calendar.getInstance();
        cal1.setTimeInMillis(t1);
        Calendar cal2 = Calendar.getInstance();
        cal2.setTimeInMillis(t2);
        return cal1.get(Calendar.YEAR) == cal2.get(Calendar.YEAR) &&
                cal1.get(Calendar.DAY_OF_YEAR) == cal2.get(Calendar.DAY_OF_YEAR);
    }
}
