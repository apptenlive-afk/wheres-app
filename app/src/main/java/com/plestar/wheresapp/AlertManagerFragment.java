package com.plestar.wheresapp;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;
import com.plestar.wheresapp.databinding.FragmentAlertManagerBinding;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class AlertManagerFragment extends Fragment {
    private FragmentAlertManagerBinding binding;
    private AlertManagerAdapter historyAdapter;
    private ZoneListAdapter zoneAdapter;
    private NotificationViewModel viewModel;
    private String myId;
    private DatabaseReference alertRef;
    private ContactAlert currentAlert = new ContactAlert();
    private List<AppNotification> allAlertsHistory = new ArrayList<>();
    private TutorialHelper tutorialHelper;

    private enum Mode { ZONES_LIST, ZONE_HISTORY }
    private Mode currentMode = Mode.ZONES_LIST;
    private String currentSelectedZone = "";

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        binding = FragmentAlertManagerBinding.inflate(inflater, container, false);
        myId = requireActivity().getSharedPreferences("app", Context.MODE_PRIVATE).getString("user_id", "");
        
        viewModel = new ViewModelProvider(this).get(NotificationViewModel.class);
        
        /* 
        // Mark all alerts as read globally when entering the zones manager
        new Thread(() -> {
            AppDatabase.getInstance(requireContext()).notificationDao().markAllAlertsAsRead();
        }).start();
        */

        setupRecyclerViews();
        setupClickListeners();
        setupAlertObserver();
        
        initAlertRef();
        updateUIMode();
        checkZonesTutorial();

        return binding.getRoot();
    }

    private void checkZonesTutorial() {
        tutorialHelper = new TutorialHelper(requireActivity());
        if (tutorialHelper.isTutorialDone("zones_manager_v4_done")) return;

        binding.alertsRecyclerView.postDelayed(() -> {
            if (binding == null) return;
            showActiveZonesStep();
        }, 1000);
    }

    private void showActiveZonesStep() {
        tutorialHelper.showStep(binding.alertsRecyclerView, "Unified Zone History",
                "Your safety areas appear here. Tap any zone to see the combined history log (Arrivals/Departures) for all your family members in that location.",
                true, new TutorialHelper.TutorialCallback() {
                    @Override public void onNextStep() {}
                    @Override public void onTutorialFinished() {
                        tutorialHelper.markTutorialDone("zones_manager_v4_done");
                    }
                    @Override public void onSkip() { tutorialHelper.markTutorialDone("zones_manager_v4_done"); }
                });
    }

    private void setupAlertObserver() {
        viewModel.getAllAlerts().observe(getViewLifecycleOwner(), alerts -> {
            this.allAlertsHistory = alerts;
            if (currentMode == Mode.ZONE_HISTORY) {
                filterAndDisplayHistory(alerts);
            } else {
                updateZonesUI();
            }
        });
    }

    private void filterAndDisplayHistory(List<AppNotification> alerts) {
        if (binding == null) return;
        
        if (currentMode != Mode.ZONE_HISTORY) {
            binding.emptyStateLayout.setVisibility(View.GONE);
            return;
        }
        
        // Fetch active contacts to filter out deleted ones
        Set<String> activeIds = getActiveContactIds();
        
        List<AppNotification> filtered = new ArrayList<>();
        String searchZone = currentSelectedZone.trim().toLowerCase();
        
        if (alerts != null) {
            for (AppNotification alert : alerts) {
                // SECURITY: Only show if the user is currently in our contact list
                if (alert.userId != null && !activeIds.contains(alert.userId) && !alert.userId.equals(myId)) {
                    continue; 
                }

                // Check for zone-related types
                boolean isZoneAlert = alert.type != null && (alert.type.equals("GEOFENCING_ALERT") || alert.type.toLowerCase().contains("zone"));
                
                // Check if message or title contains the zone name (case-insensitive)
                boolean matchesMessage = alert.message != null && alert.message.toLowerCase().contains(searchZone);
                boolean matchesTitle = alert.title != null && alert.title.toLowerCase().contains(searchZone);
                
                if (matchesMessage || matchesTitle) {
                    filtered.add(alert);
                }
            }
        }
        
        historyAdapter.updateList(filtered);
        binding.emptyStateLayout.setVisibility(filtered.isEmpty() ? View.VISIBLE : View.GONE);
        if (filtered.isEmpty()) {
            binding.noDataText.setText("No activity found for " + currentSelectedZone + " yet.");
        }
    }

    private Set<String> getActiveContactIds() {
        SharedPreferences localPrefs = requireActivity().getSharedPreferences("local_contacts", Context.MODE_PRIVATE);
        Set<String> savedSet = localPrefs.getStringSet("list", new HashSet<>());
        Set<String> activeIds = new HashSet<>();
        for (String entry : savedSet) {
            String[] parts = entry.split("\\|");
            if (parts.length > 0) activeIds.add(parts[0]);
        }
        return activeIds;
    }

    private void setupRecyclerViews() {
        // History Adapter
        historyAdapter = new AlertManagerAdapter(new ArrayList<>());
        
        // Zone Adapter
        zoneAdapter = new ZoneListAdapter(new ArrayList<>(), this::onZoneClicked);
        
        binding.alertsRecyclerView.setLayoutManager(new LinearLayoutManager(getContext()));
        binding.alertsRecyclerView.setAdapter(zoneAdapter);
    }

    private void setupClickListeners() {
        binding.fabAddZone.setOnClickListener(v -> {
            if (getActivity() instanceof HomeActivity) {
                ((HomeActivity) getActivity()).clearBottomNavSelection();
            }
            
            requireActivity()
                    .getSupportFragmentManager().beginTransaction()
                    .replace(R.id.fragment_container, new AlertsFragment())
                    .addToBackStack(null)
                    .commit();
        });

        binding.btnBackIcon.setOnClickListener(v -> {
            currentMode = Mode.ZONES_LIST;
            updateUIMode();
        });
        
        binding.btnGoToSettings.setOnClickListener(v -> {
            if (getActivity() instanceof HomeActivity) {
                ((HomeActivity) getActivity()).clearBottomNavSelection();
            }
            requireActivity()
                    .getSupportFragmentManager().beginTransaction()
                    .replace(R.id.fragment_container, new AlertsFragment())
                    .addToBackStack(null)
                    .commit();
        });
    }

    private void onZoneClicked(String zoneName) {
        currentSelectedZone = zoneName;
        currentMode = Mode.ZONE_HISTORY;
        
        // Mark alerts for this zone as read
        new Thread(() -> {
            AppDatabase.getInstance(requireContext()).notificationDao().markAlertsAsReadByZone(zoneName);
        }).start();
        
        updateUIMode();
    }

    private void updateUIMode() {
        if (binding == null) return;
        
        if (currentMode == Mode.ZONES_LIST) {
            binding.tvTitle.setVisibility(View.VISIBLE);
            binding.tvBreadcrumb.setVisibility(View.GONE);
            binding.btnBackIcon.setVisibility(View.GONE);
            binding.headerCard.setVisibility(View.GONE);
            binding.fabAddZone.setVisibility(View.VISIBLE);
            binding.tvListHeader.setText("Added Zones");
            binding.alertsRecyclerView.setAdapter(zoneAdapter);
            binding.emptyStateLayout.setVisibility(View.GONE);
            loadExistingZones();
        } else {
            binding.tvTitle.setVisibility(View.GONE);
            binding.tvBreadcrumb.setVisibility(View.VISIBLE);
            binding.tvBreadcrumb.setText("Zones / " + currentSelectedZone);
            binding.btnBackIcon.setVisibility(View.VISIBLE);
            binding.headerCard.setVisibility(View.VISIBLE);
            binding.fabAddZone.setVisibility(View.GONE);
            binding.tvListHeader.setVisibility(View.VISIBLE);
            binding.tvListHeader.setText("Recent History");
            binding.alertsRecyclerView.setAdapter(historyAdapter);
            
            // Show empty state by default while loading
            binding.emptyStateLayout.setVisibility(View.VISIBLE);
            binding.noDataText.setText("No History Found");
            binding.noDataSubText.setText("Detailed history for " + currentSelectedZone + " will appear here as your connections move.");

            // Trigger immediate filter with current data
            if (allAlertsHistory != null) {
                filterAndDisplayHistory(allAlertsHistory);
            }
        }
    }

    private void initAlertRef() {
        alertRef = FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL)
                .getReference("alerts")
                .child(myId)
                .child("global_settings");
        
        alertRef.addValueEventListener(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                if (snapshot.exists()) {
                    currentAlert = snapshot.getValue(ContactAlert.class);
                } else {
                    currentAlert = new ContactAlert();
                }
                if (isAdded()) {
                    if (currentMode == Mode.ZONES_LIST) {
                        updateZonesUI();
                    } else if (currentMode == Mode.ZONE_HISTORY) {
                        // Refresh history
                        filterAndDisplayHistory(allAlertsHistory);
                    }
                }
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {}
        });
    }

    private void loadExistingZones() {
        updateZonesUI();
    }

    private void updateZonesUI() {
        List<ZoneListAdapter.ZoneModel> zoneModels = new ArrayList<>();
        if (currentAlert.targetLocations != null) {
            for (String loc : currentAlert.targetLocations) {
                String[] parts = loc.split("\\|");
                String label = parts[0].trim();
                
                // Calculate unread count for this label
                int unreadCount = 0;
                String searchLabel = label.toLowerCase();
                if (allAlertsHistory != null) {
                    for (AppNotification alert : allAlertsHistory) {
                        if (!alert.isRead) {
                            boolean matchesMessage = alert.message != null && alert.message.toLowerCase().contains(searchLabel);
                            boolean matchesTitle = alert.title != null && alert.title.toLowerCase().contains(searchLabel);
                            if (matchesMessage || matchesTitle) {
                                unreadCount++;
                            }
                        }
                    }
                }
                
                // Initial placeholder model
                ZoneListAdapter.ZoneModel model = new ZoneListAdapter.ZoneModel(label, "Checking city...", unreadCount);
                zoneModels.add(model);

                // Fetch city name asynchronously
                if (parts.length >= 2) {
                    try {
                        String[] coords = parts[1].split(",");
                        double lat = Double.parseDouble(coords[0]);
                        double lng = Double.parseDouble(coords[1]);
                        
                        LocationUtils.getCityFromCoords(requireContext(), lat, lng, city -> {
                            if (isAdded()) {
                                model.subtitle = city;
                                zoneAdapter.notifyDataSetChanged();
                            }
                        });
                    } catch (Exception ignored) {}
                }
            }
        }
        zoneAdapter.updateList(zoneModels);
        
        if (currentMode == Mode.ZONES_LIST) {
            binding.emptyStateLayout.setVisibility(zoneModels.isEmpty() ? View.VISIBLE : View.GONE);
            if (zoneModels.isEmpty()) {
                binding.noDataText.setText("No zones added yet");
                binding.noDataSubText.setText("Tap '+' to add zones and set alerts for your connections.");
            }
        }
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        if (tutorialHelper != null) tutorialHelper.hide();
        binding = null;
    }
}
