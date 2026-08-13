package com.plestar.wheresapp;

import android.content.Context;
import android.graphics.Color;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;
import com.plestar.wheresapp.databinding.FragmentActiveAlertsBinding;

public class ActiveAlertsFragment extends Fragment {
    private FragmentActiveAlertsBinding binding;
    private DatabaseReference alertRef;
    private String myId; // , targetUserId;
    private TutorialHelper tutorialHelper;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        binding = FragmentActiveAlertsBinding.inflate(inflater, container, false);
        myId = requireActivity().getSharedPreferences("app", Context.MODE_PRIVATE).getString("user_id", "");
        
        initAlertRef();
        
        return binding.getRoot();
    }

    private void initAlertRef() {
        alertRef = FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL)
                .getReference("alerts")
                .child(myId)
                .child("global_settings");

        checkStatus();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        /*
        if (getParentFragment() instanceof AlertsFragment) {
            AlertsFragment parent = (AlertsFragment) getParentFragment();
            UserHistoryFragment.ContactModel user = parent.getSelectedUser();
            if (user != null) {
                updateTargetUser(user.id);
            }
        }
        */
        checkActiveAlertsTutorial();
    }

    private void checkActiveAlertsTutorial() {
        tutorialHelper = new TutorialHelper(requireActivity());
        if (tutorialHelper.isTutorialDone("active_alerts_v2_done")) return;

        binding.cardStatusHeader.postDelayed(() -> {
            if (binding == null) return;
            tutorialHelper.showStep(binding.cardStatusHeader, "Global Monitoring Status",
                    "This dashboard shows if your safety rules are currently active. When 'Active', all your connections are being monitored based on your global settings.",
                    true, new TutorialHelper.TutorialCallback() {
                        @Override public void onNextStep() {}
                        @Override public void onTutorialFinished() {
                            tutorialHelper.markTutorialDone("active_alerts_v2_done");
                        }
                        @Override public void onSkip() {
                            tutorialHelper.markTutorialDone("active_alerts_v2_done");
                        }
                    });
        }, 1000);
    }

    /*
    public void updateTargetUser(String id) {
        this.targetUserId = id;
        if (binding != null) {
            binding.tvStatusMessage.setText("Checking Global Alert status...");
        }
        alertRef = FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL)
                .getReference("alerts")
                .child(myId)
                .child("global_settings");

        checkStatus();
    }
    */

    private void checkStatus() {
        if (alertRef == null) return;
        alertRef.addValueEventListener(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                if (binding == null) return;
                binding.layoutActiveFeatures.removeAllViews();
                boolean any = false;
                
                if (snapshot.exists()) {
                    ContactAlert alert = snapshot.getValue(ContactAlert.class);
                    if (alert != null) {
                        if (alert.locationEnabled) { 
                            addFeatureItem("Zone Monitoring", "Alerts when connections enter or leave specific areas.", R.drawable.outline_globe_location_pin_24); 
                            any = true; 
                        }
                        if (alert.speedEnabled) { 
                            addFeatureItem("Speed Monitoring", "Notifies if driving speed exceeds the set limit (" + (int)alert.speedLimit + " km/h).", R.drawable.speed_alert); 
                            any = true; 
                        }
                        if (alert.timeEnabled) { 
                            addFeatureItem("Time Updates", "Periodic location updates based on time interval.", R.drawable.time_alert); 
                            any = true; 
                        }
                        if (alert.batteryEnabled) { 
                            addFeatureItem("Battery Alerts", "Notifies when battery level drops below " + alert.batteryThreshold + "%.", R.drawable.battery_alert); 
                            any = true; 
                        }
                        if (alert.distanceEnabled) { 
                            addFeatureItem("Movement Alerts", "Alerts when significant movement is detected.", R.drawable.route); 
                            any = true; 
                        }
                    }
                }
                
                if (any) {
                    binding.ivStatusIcon.setImageResource(R.drawable.baseline_add_task_24);
                    binding.ivStatusIcon.setImageTintList(android.content.res.ColorStateList.valueOf(androidx.core.content.ContextCompat.getColor(requireContext(), R.color.primary_green)));
                    binding.tvStatusTitle.setText("System Active");
                    binding.tvStatusMessage.setText("Global Monitoring is ACTIVE for all connections.");
                    binding.emptyFeaturesLayout.setVisibility(View.GONE);
                } else {
                    binding.ivStatusIcon.setImageResource(android.R.drawable.ic_dialog_info);
                    binding.ivStatusIcon.setImageTintList(android.content.res.ColorStateList.valueOf(Color.GRAY));
                    binding.tvStatusTitle.setText("System Idle");
                    binding.tvStatusMessage.setText("No global alerts are currently configured.");
                    binding.emptyFeaturesLayout.setVisibility(View.VISIBLE);
                }
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {}
        });
    }

    private void addFeatureItem(String title, String desc, int iconRes) {
        View view = LayoutInflater.from(requireContext()).inflate(R.layout.item_active_feature, binding.layoutActiveFeatures, false);
        android.widget.ImageView ivIcon = view.findViewById(R.id.ivFeatureIcon);
        android.widget.TextView tvTitle = view.findViewById(R.id.tvFeatureTitle);
        android.widget.TextView tvDesc = view.findViewById(R.id.tvFeatureDesc);
        
        ivIcon.setImageResource(iconRes);
        tvTitle.setText(title);
        tvDesc.setText(desc);
        
        binding.layoutActiveFeatures.addView(view);
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        if (tutorialHelper != null) tutorialHelper.hide();
        binding = null;
    }
}
