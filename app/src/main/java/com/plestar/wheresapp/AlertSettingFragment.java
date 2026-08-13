package com.plestar.wheresapp;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;

import android.util.Log;

import com.google.android.gms.maps.CameraUpdateFactory;
import com.google.android.gms.maps.model.CircleOptions;
import com.google.android.gms.maps.model.LatLng;
import com.google.android.gms.maps.model.MarkerOptions;
import com.google.android.libraries.places.api.Places;
import com.google.android.libraries.places.api.model.Place;
import com.google.android.libraries.places.widget.Autocomplete;
import com.google.android.libraries.places.widget.AutocompleteActivity;
import com.google.android.libraries.places.widget.model.AutocompleteActivityMode;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.chip.Chip;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;
import com.plestar.wheresapp.databinding.FragmentAlertSettingBinding;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

public class AlertSettingFragment extends Fragment {
    private FragmentAlertSettingBinding binding;
    private DatabaseReference alertRef;
    private String myId; // , targetUserId, targetName;
    private ContactAlert currentAlert = new ContactAlert();
    private boolean isDirty = false;
    private boolean ignoreChanges = false;
    private String pendingPresetName = null;
    private boolean isAutoEnabling = false;
    private TutorialHelper tutorialHelper;
    private boolean isTourPending = false;

    private final ActivityResultLauncher<Intent> autocompleteLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                Log.d("AlertSetting", "Autocomplete Result Code: " + result.getResultCode());
                if (result.getResultCode() == Activity.RESULT_OK && result.getData() != null) {
                    Place place = Autocomplete.getPlaceFromIntent(result.getData());
                    Log.d("AlertSetting", "Place Selected: " + place.getDisplayName() + ", " + place.getLocation());
                    
                    String name = place.getDisplayName();
                    if (name == null) name = "Selected Location";
                    LatLng latLng = place.getLocation();

                    if (latLng != null) {
                        if (isDuplicateLocation(latLng.latitude, latLng.longitude)) {
                            Log.d("AlertSetting", "Duplicate location detected, skipping.");
                            pendingPresetName = null;
                            return;
                        }
                        String finalName = (pendingPresetName != null) ? pendingPresetName : name;
                        pendingPresetName = null;
                        Log.d("AlertSetting", "Opening Radius Picker for: " + finalName);
                        openMapRadiusPicker(finalName, latLng.latitude, latLng.longitude);
                    }
                } else if (result.getResultCode() == AutocompleteActivity.RESULT_ERROR) {
                    if (result.getData() != null) {
                        com.google.android.gms.common.api.Status status = Autocomplete.getStatusFromIntent(result.getData());
                        String errorMsg = status.getStatusMessage() != null ? status.getStatusMessage() : "Unknown Search Error";
                        Log.e("AlertSetting", "Autocomplete Error: " + errorMsg);
                        Toast.makeText(requireContext(), "Search Error: " + errorMsg, Toast.LENGTH_LONG).show();
                    } else {
                        Toast.makeText(requireContext(), "Place search failed. Please try again later.", Toast.LENGTH_SHORT).show();
                    }
                } else if (result.getResultCode() == Activity.RESULT_CANCELED) {
                    Log.d("AlertSetting", "Autocomplete Canceled by User");
                }
                pendingPresetName = null;
            }
    );

    private final ActivityResultLauncher<String> requestPermissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), isGranted -> {
                if (!isGranted) {
                    Context context = getContext();
                    if (context != null && isAdded()) {
                        Toast.makeText(context, "Location permission is required for alerts", Toast.LENGTH_LONG).show();
                    }
                }
            });

    public static AlertSettingFragment newInstance(String id, String name) {
        AlertSettingFragment fragment = new AlertSettingFragment();
        Bundle args = new Bundle();
        args.putString("id", id);
        args.putString("name", name);
        fragment.setArguments(args);
        return fragment;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        binding = FragmentAlertSettingBinding.inflate(inflater, container, false);
        myId = requireActivity().getSharedPreferences("app", Context.MODE_PRIVATE).getString("user_id", "");

        /*
        if (getArguments() != null) {
            targetUserId = getArguments().getString("id");
            targetName = getArguments().getString("name");
        }
        */

        if (!Places.isInitialized()) {
            Places.initialize(requireContext(), BuildConfig.GOOGLE_API_KEY);
        }

        setupUI();

        binding.getRoot().postDelayed(() -> {
            if (isAdded()) checkAlertsTutorial();
        }, 1000);

        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        
        /*
        if (getParentFragment() instanceof AlertsFragment) {
            AlertsFragment parent = (AlertsFragment) getParentFragment();
            UserHistoryFragment.ContactModel user = parent.getSelectedUser();
            if (user != null) {
                updateTargetUser(user.id, user.name);
            }
        }
        */
        initAlertRef();
    }

    private void setupUI() {
        String[] timeUnits = {"Mins", "Hours", "Days"};
        binding.unitTime.setAdapter(new ArrayAdapter<>(requireContext(), android.R.layout.simple_list_item_1, timeUnits));

        String[] distUnits = {"Meters", "KM"};
        binding.unitDistance.setAdapter(new ArrayAdapter<>(requireContext(), android.R.layout.simple_list_item_1, distUnits));

        setupDropdowns();

        View.OnClickListener categoryClickListener = v -> {
            int id = v.getId();
            updateCategorySelection(id);
        };

        binding.chipZone.setOnClickListener(categoryClickListener);
        binding.chipSpeed.setOnClickListener(categoryClickListener);
        binding.chipTime.setOnClickListener(categoryClickListener);
        
        // Hide Distance and Battery as requested
        binding.chipDistance.setVisibility(View.GONE);
        binding.chipBattery.setVisibility(View.GONE);

        // Initial state
        updateCategorySelection(R.id.chipZone);

        binding.switchTime.setOnCheckedChangeListener((b, isChecked) -> {
            binding.layoutTimeConfig.setVisibility(isChecked ? View.VISIBLE : View.GONE);
            markDirty();
        });
        binding.switchLocation.setOnCheckedChangeListener((b, isChecked) -> {
            binding.layoutLocationConfig.setVisibility(isChecked ? View.VISIBLE : View.GONE);
            if (isChecked && !isAutoEnabling) {
                showQuickZonesTutorial();
            }
            markDirty();
        });
        binding.switchDistance.setOnCheckedChangeListener((b, isChecked) -> {
            binding.layoutDistanceConfig.setVisibility(isChecked ? View.VISIBLE : View.GONE);
            markDirty();
        });
        binding.switchSpeed.setOnCheckedChangeListener((b, isChecked) -> {
            binding.layoutSpeedConfig.setVisibility(isChecked ? View.VISIBLE : View.GONE);
            markDirty();
        });
        binding.switchBattery.setOnCheckedChangeListener((b, isChecked) -> {
            binding.layoutBatteryConfig.setVisibility(isChecked ? View.VISIBLE : View.GONE);
            markDirty();
        });
        
        binding.etSpeedLimit.addTextChangedListener(new SimpleTextWatcher() {
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { markDirty(); }
        });
        binding.etBatteryThreshold.addTextChangedListener(new SimpleTextWatcher() {
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { markDirty(); }
        });
        binding.etCustomTime.addTextChangedListener(new SimpleTextWatcher() {
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { markDirty(); }
        });
        binding.etCustomDistance.addTextChangedListener(new SimpleTextWatcher() {
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { markDirty(); }
        });

        binding.btnSaveAlerts.setOnClickListener(view -> saveToFirebase());

        binding.btnAddHome.setOnClickListener(v -> triggerQuickAdd("Home"));
        binding.btnAddOffice.setOnClickListener(v -> triggerQuickAdd("Office"));
        binding.btnAddSchool.setOnClickListener(v -> triggerQuickAdd("School"));
        binding.btnAddGym.setOnClickListener(v -> triggerQuickAdd("Gym"));
        binding.btnAddBar.setOnClickListener(v -> triggerQuickAdd("Bar"));
        binding.btnAddCustom.setOnClickListener(v -> triggerQuickAdd(null));
    }

    private boolean isPremium() {
        if (getActivity() instanceof HomeActivity) {
            return ((HomeActivity) getActivity()).isPremiumUser();
        }
        return false;
    }

    private void updateCategorySelection(int selectedId) {
        // Fix: Explicitly uncheck all first to avoid "two icons at once" blunder
        binding.chipZone.setChecked(false);
        binding.chipSpeed.setChecked(false);
        binding.chipTime.setChecked(false);
        binding.chipDistance.setChecked(false);
        binding.chipBattery.setChecked(false);

        // Now check ONLY the selected one
        if (selectedId == R.id.chipZone) binding.chipZone.setChecked(true);
        else if (selectedId == R.id.chipSpeed) binding.chipSpeed.setChecked(true);
        else if (selectedId == R.id.chipTime) binding.chipTime.setChecked(true);
        else if (selectedId == R.id.chipDistance) binding.chipDistance.setChecked(true);
        else if (selectedId == R.id.chipBattery) binding.chipBattery.setChecked(true);

        // --- PREMIUM CHECK: Speed and Time Only (Battery is FREE) ---
        if (!isPremium()) {
            if (selectedId == R.id.chipSpeed || selectedId == R.id.chipTime) {
                String explanation = (selectedId == R.id.chipSpeed) ? 
                        "Universal Speed Safety is a premium feature. It continuously monitors the driving speed of all your connections in the background. If any family member exceeds your set speed limit, you'll receive an instant emergency notification to ensure they are driving responsibly. Upgrade to unlock this safety monitor for everyone." : 
                        "Universal Time Updates are a premium feature. It provides guaranteed location check-ins for everyone at your chosen intervals (e.g., every 1 hour). This keeps you updated on your family's whereabouts automatically, even if they haven't moved or entered a new zone. Upgrade for consistent peace of mind without manual checking.";
                
                showUpgradeDialog(explanation);
                
                // Safety Revert: Force back to Zone visually
                binding.chipZone.setChecked(true);
                if (selectedId == R.id.chipSpeed) binding.chipSpeed.setChecked(false);
                if (selectedId == R.id.chipTime) binding.chipTime.setChecked(false);
                return;
            }
        }

        binding.cardZone.setVisibility(selectedId == R.id.chipZone ? View.VISIBLE : View.GONE);
        binding.cardSpeed.setVisibility(selectedId == R.id.chipSpeed ? View.VISIBLE : View.GONE);
        binding.cardTime.setVisibility(selectedId == R.id.chipTime ? View.VISIBLE : View.GONE);
        binding.cardDistance.setVisibility(selectedId == R.id.chipDistance ? View.VISIBLE : View.GONE);
        binding.cardBattery.setVisibility(selectedId == R.id.chipBattery ? View.VISIBLE : View.GONE);
    }

    private abstract static class SimpleTextWatcher implements android.text.TextWatcher {
        @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
        @Override public void afterTextChanged(android.text.Editable s) {}
    }

    private void setupDropdowns() {
        String[] timeOptions = {"Every 1 Hour", "Every 2 Hours", "Custom Input"};
        binding.spinnerTime.setAdapter(new ArrayAdapter<>(requireContext(), android.R.layout.simple_list_item_1, timeOptions));
        binding.spinnerTime.setOnItemClickListener((parent, view, position, id) -> {
            binding.tilCustomTime.setVisibility(position == 2 ? View.VISIBLE : View.GONE);
            markDirty();
        });

        String[] distOptions = {"Every 1 KM", "Every 2 KM", "Every 5 KM", "Every 10 KM", "Custom Input"};
        binding.spinnerDistance.setAdapter(new ArrayAdapter<>(requireContext(), android.R.layout.simple_list_item_1, distOptions));
        binding.spinnerDistance.setOnItemClickListener((parent, view, position, id) -> {
            binding.tilCustomDistance.setVisibility(position == 4 ? View.VISIBLE : View.GONE);
            markDirty();
        });
        
        binding.unitTime.setOnItemClickListener((p, v, pos, id) -> markDirty());
        binding.unitDistance.setOnItemClickListener((p, v, pos, id) -> markDirty());
    }

    /*
    public void updateTargetUser(String id, String name) {
        // Global alerts: No longer specific to a target user
        if (binding == null) return;

        binding.btnSaveAlerts.setText("Save Alert Settings");
        
        if (isDirty) {
            showUnsavedChangesDialog(() -> {
                initAlertRef();
            });
        } else {
            initAlertRef();
        }
    }
    */

    private void initAlertRef() {
        if (binding == null) return;
        alertRef = FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL)
                .getReference("alerts")
                .child(myId)
                .child("global_settings");

        loadExistingSettings();
    }

    private void loadExistingSettings() {
        alertRef.addListenerForSingleValueEvent(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                if (snapshot.exists()) {
                    currentAlert = snapshot.getValue(ContactAlert.class);
                } else {
                    currentAlert = new ContactAlert();
                }
                if (isAdded()) updateUI();
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {}
        });
    }

    private void updateUI() {
        if (binding == null) return;

        checkTriggerFlags();

        ignoreChanges = true;
        binding.switchTime.setChecked(currentAlert.timeEnabled);
        binding.switchLocation.setChecked(currentAlert.locationEnabled);
        binding.switchDistance.setChecked(currentAlert.distanceEnabled);
        binding.switchSpeed.setChecked(currentAlert.speedEnabled);
        binding.switchBattery.setChecked(currentAlert.batteryEnabled);

        binding.layoutTimeConfig.setVisibility(currentAlert.timeEnabled ? View.VISIBLE : View.GONE);
        binding.layoutLocationConfig.setVisibility(currentAlert.locationEnabled ? View.VISIBLE : View.GONE);
        binding.layoutDistanceConfig.setVisibility(currentAlert.distanceEnabled ? View.VISIBLE : View.GONE);
        binding.layoutSpeedConfig.setVisibility(currentAlert.speedEnabled ? View.VISIBLE : View.GONE);
        binding.layoutBatteryConfig.setVisibility(currentAlert.batteryEnabled ? View.VISIBLE : View.GONE);

        if (currentAlert.timeEnabled) {
            int mins = currentAlert.timeInterval;
            if (mins == 60) binding.spinnerTime.setText("Every 1 Hour", false);
            else if (mins == 120) binding.spinnerTime.setText("Every 2 Hours", false);
            else {
                binding.spinnerTime.setText("Custom Input", false);
                binding.tilCustomTime.setVisibility(View.VISIBLE);
                if (mins >= 1440 && mins % 1440 == 0) {
                    binding.etCustomTime.setText(String.valueOf(mins / 1440));
                    binding.unitTime.setText("Days", false);
                } else if (mins >= 60 && mins % 60 == 0) {
                    binding.etCustomTime.setText(String.valueOf(mins / 60));
                    binding.unitTime.setText("Hours", false);
                } else {
                    binding.etCustomTime.setText(String.valueOf(mins));
                    binding.unitTime.setText("Mins", false);
                }
            }
        }

        if (currentAlert.distanceEnabled) {
            int meters = currentAlert.distanceInterval;
            if (meters == 1000) binding.spinnerDistance.setText("Every 1 KM", false);
            else if (meters == 2000) binding.spinnerDistance.setText("Every 2 KM", false);
            else if (meters == 5000) binding.spinnerDistance.setText("Every 5 KM", false);
            else if (meters == 10000) binding.spinnerDistance.setText("Every 10 KM", false);
            else {
                binding.spinnerDistance.setText("Custom Input", false);
                binding.tilCustomDistance.setVisibility(View.VISIBLE);
                if (meters >= 1000 && meters % 1000 == 0) {
                    binding.etCustomDistance.setText(String.valueOf(meters / 1000));
                    binding.unitDistance.setText("KM", false);
                } else {
                    binding.etCustomDistance.setText(String.valueOf(meters));
                    binding.unitDistance.setText("Meters", false);
                }
            }
        }

        updateZonesList();
        binding.etSpeedLimit.setText(currentAlert.speedLimit > 0 ? String.valueOf((int)currentAlert.speedLimit) : "80");
        binding.etBatteryThreshold.setText(currentAlert.batteryThreshold > 0 ? String.valueOf(currentAlert.batteryThreshold) : "15");
        updateQuickZonesVisibility();
        ignoreChanges = false;
        isDirty = false;
        
        handlePendingLocation();
        handleTriggerAddZone();
    }

    private void checkTriggerFlags() {
        if (getParentFragment() instanceof AlertsFragment) {
            Bundle args = ((AlertsFragment) getParentFragment()).getArguments();
            if (args != null && (args.getBoolean("trigger_add_zone", false) || args.containsKey("pending_lat"))) {
                currentAlert.locationEnabled = true;
                isDirty = true; // Mark dirty so user is prompted to save the auto-enabled alert
            }
        }
    }

    private void handlePendingLocation() {
        if (getParentFragment() instanceof AlertsFragment) {
            AlertsFragment parent = (AlertsFragment) getParentFragment();
            Bundle pArgs = parent.getArguments();
            if (pArgs != null && pArgs.containsKey("pending_lat")) {
                double lat = pArgs.getDouble("pending_lat");
                double lng = pArgs.getDouble("pending_lng");
                String place = pArgs.getString("pending_place", "Timeline Location");
                if (lat != 0 && lng != 0) {
                    if (!isDuplicateLocation(lat, lng)) {
                        isAutoEnabling = true;
                        currentAlert.locationEnabled = true;
                        binding.switchLocation.setChecked(true);
                        binding.layoutLocationConfig.setVisibility(View.VISIBLE);
                        openMapRadiusPicker(place, lat, lng);
                        isAutoEnabling = false;
                    }
                    // Consume once
                    pArgs.remove("pending_lat");
                    pArgs.remove("pending_lng");
                    pArgs.remove("pending_place");
                }
            }
        }
    }

    private void handleTriggerAddZone() {
        if (getParentFragment() instanceof AlertsFragment) {
            Bundle args = ((AlertsFragment) getParentFragment()).getArguments();
            if (args != null && args.getBoolean("trigger_add_zone", false)) {
                args.remove("trigger_add_zone");
                
                // Switch to Zone category
                updateCategorySelection(R.id.chipZone);
                
                // Auto-enable Zone Alert if off
                if (!binding.switchLocation.isChecked()) {
                    isAutoEnabling = true;
                    currentAlert.locationEnabled = true;
                    binding.switchLocation.setChecked(true);
                    binding.layoutLocationConfig.setVisibility(View.VISIBLE);
                    isAutoEnabling = false;
                }
                
                // Trigger quick add
                triggerQuickAdd(null);
            }
        }
    }

    private void updateZonesList() {
        if (binding.rvAddedZones == null) return;
        List<String> displayNames = new ArrayList<>();
        if (currentAlert.targetLocations != null) {
            for (String loc : currentAlert.targetLocations) {
                displayNames.add(loc);
            }
        }
        
        ConfigZoneAdapter adapter = new ConfigZoneAdapter(displayNames, new ConfigZoneAdapter.OnZoneActionListener() {
            @Override
            public void onZoneClick(String fullData) {
                showLocationDetailPopup(fullData);
            }

            @Override
            public void onZoneDelete(String fullData) {
                currentAlert.targetLocations.remove(fullData);
                updateUI();
                markDirty();
            }
        });
        binding.rvAddedZones.setLayoutManager(new androidx.recyclerview.widget.LinearLayoutManager(getContext()));
        binding.rvAddedZones.setAdapter(adapter);
    }

    private void markDirty() {
        if (!ignoreChanges && !isAutoEnabling) isDirty = true;
    }

    private void saveToFirebase() {
        saveToFirebase(null);
    }

    private void saveToFirebase(Runnable onComplete) {
        if (getActivity() instanceof HomeActivity) ((HomeActivity) getActivity()).setGlobalLoading(true);

        currentAlert.timeEnabled = binding.switchTime.isChecked();
        currentAlert.locationEnabled = binding.switchLocation.isChecked();
        currentAlert.distanceEnabled = binding.switchDistance.isChecked();
        currentAlert.speedEnabled = binding.switchSpeed.isChecked();
        String speedStr = binding.etSpeedLimit.getText().toString();
        currentAlert.speedLimit = speedStr.isEmpty() ? 80.0f : Float.parseFloat(speedStr);
        currentAlert.batteryEnabled = binding.switchBattery.isChecked();
        String battStr = binding.etBatteryThreshold.getText().toString();
        currentAlert.batteryThreshold = battStr.isEmpty() ? 15 : Integer.parseInt(battStr);

        if (currentAlert.timeEnabled) {
            String selected = binding.spinnerTime.getText().toString();
            if (selected.equals("Every 1 Hour")) currentAlert.timeInterval = 60;
            else if (selected.equals("Every 2 Hours")) currentAlert.timeInterval = 120;
            else if (selected.equals("Custom Input")) {
                String valStr = binding.etCustomTime.getText().toString();
                int val = valStr.isEmpty() ? 0 : Integer.parseInt(valStr);
                String unit = binding.unitTime.getText().toString();
                if (unit.equals("Mins")) currentAlert.timeInterval = val;
                else if (unit.equals("Hours")) currentAlert.timeInterval = val * 60;
                else if (unit.equals("Days")) currentAlert.timeInterval = val * 1440;
            }
        }

        if (currentAlert.distanceEnabled) {
            String selected = binding.spinnerDistance.getText().toString();
            if (selected.equals("Every 1 KM")) currentAlert.distanceInterval = 1000;
            else if (selected.equals("Every 2 KM")) currentAlert.distanceInterval = 2000;
            else if (selected.equals("Every 5 KM")) currentAlert.distanceInterval = 5000;
            else if (selected.equals("Every 10 KM")) currentAlert.distanceInterval = 10000;
            else if (selected.equals("Custom Input")) {
                String valStr = binding.etCustomDistance.getText().toString();
                int val = valStr.isEmpty() ? 0 : Integer.parseInt(valStr);
                String unit = binding.unitDistance.getText().toString();
                if (unit.equals("Meters")) currentAlert.distanceInterval = val;
                else if (unit.equals("KM")) currentAlert.distanceInterval = val * 1000;
            }
        }

        alertRef.setValue(currentAlert).addOnCompleteListener(task -> {
            if (getActivity() instanceof HomeActivity) ((HomeActivity) getActivity()).setGlobalLoading(false);
            if (task.isSuccessful()) {
                Toast.makeText(getContext(), "Alerts saved", Toast.LENGTH_SHORT).show();
                isDirty = false;
                if (onComplete != null) onComplete.run();
            }
        });
    }

    public void checkUnsavedChanges(Runnable onReadyToNavigate) {
        if (isDirty) {
            showUnsavedChangesDialog(onReadyToNavigate);
        } else {
            onReadyToNavigate.run();
        }
    }

    private void showUnsavedChangesDialog(Runnable onConfirm) {
        new MaterialAlertDialogBuilder(requireContext(), R.style.CustomMaterialAlertDialog)
                .setTitle("Unsaved Changes")
                .setMessage("You have unsaved changes. Do you want to save them before leaving?")
                .setPositiveButton("Save", (dialog, which) -> saveToFirebase(onConfirm))
                .setNegativeButton("Discard", (dialog, which) -> {
                    isDirty = false;
                    onConfirm.run();
                })
                .setNeutralButton("Cancel", null)
                .show();
    }

    private void triggerQuickAdd(String presetName) {
        Log.d("AlertSetting", "TriggerQuickAdd called for: " + presetName);
        if (!isPremium() && currentAlert.targetLocations != null && currentAlert.targetLocations.size() >= 5) {
            Log.d("AlertSetting", "Limit reached for free user.");
            showUpgradeDialog("Free users can add up to 5 zones. Upgrade to Premium for unlimited safety zones.");
            return;
        }

        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Add Location")
                .setItems(new String[]{"Search Place", "Use Current Location"}, (dialog, which) -> {
                    pendingPresetName = presetName;
                    if (which == 0) {
                        Log.d("AlertSetting", "Starting Autocomplete Search...");
                        List<Place.Field> fields = Arrays.asList(Place.Field.ID, Place.Field.DISPLAY_NAME, Place.Field.LOCATION);
                        Intent intent = new Autocomplete.IntentBuilder(AutocompleteActivityMode.OVERLAY, fields).build(requireContext());
                        autocompleteLauncher.launch(intent);
                    } else {
                        Log.d("AlertSetting", "Using current location...");
                        useCurrentLocation();
                    }
                }).show();
    }

    private void useCurrentLocation() {
        if (!isPremium() && currentAlert.targetLocations != null && currentAlert.targetLocations.size() >= 5) {
            showUpgradeDialog("Free users can add up to 5 zones. Upgrade to Silver for 15 zones, or Gold for unlimited safety zones.");
            return;
        }

        if (androidx.core.app.ActivityCompat.checkSelfPermission(requireContext(), android.Manifest.permission.ACCESS_FINE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissionLauncher.launch(android.Manifest.permission.ACCESS_FINE_LOCATION);
            return;
        }

        com.google.android.gms.location.LocationServices.getFusedLocationProviderClient(requireActivity())
                .getLastLocation()
                .addOnSuccessListener(location -> {
                    if (location != null) {
                        if (isDuplicateLocation(location.getLatitude(), location.getLongitude())) {
                            pendingPresetName = null;
                            return;
                        }
                        String name = (pendingPresetName != null) ? pendingPresetName : "Current Location";
                        openMapRadiusPicker(name, location.getLatitude(), location.getLongitude());
                    } else {
                        Toast.makeText(getContext(), "Could not get current location", Toast.LENGTH_SHORT).show();
                    }
                    pendingPresetName = null;
                });
    }

    private boolean addLocationZone(String label, double lat, double lng, double radius) {
        if (currentAlert.targetLocations == null) currentAlert.targetLocations = new ArrayList<>();
        
        if (!isPremium() && currentAlert.targetLocations.size() >= 5) {
            showUpgradeDialog("Free users can add up to 5 zones. Upgrade to Premium for unlimited safety zones.");
            return false;
        }

        if (isDuplicateLocation(lat, lng)) {
            return false;
        }

        String data = label + "|" + lat + "," + lng + "|" + radius;
        if (!currentAlert.targetLocations.contains(data)) {
            currentAlert.targetLocations.add(data);
            updateUI();
            markDirty();
            return true;
        }
        return false;
    }

    private void showUpgradeDialog(String message) {
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext(), R.style.CustomMaterialAlertDialog)
                .setTitle("Premium Feature")
                .setMessage(message)
                .setPositiveButton("Upgrade Now", (dialog, which) -> {
                    if (getActivity() instanceof HomeActivity) {
                        BillingManager bm = ((HomeActivity) getActivity()).getBillingManager();
                        if (bm != null) bm.launchPurchaseFlow(getActivity());
                    }
                })
                .setNegativeButton("Maybe Later", null)
                .show();
    }

    private void showLocationDetailPopup(String fullDataValue) {
        String[] parts = fullDataValue.split("\\|");
        String label = parts[0];
        String[] latLngArr = parts[1].split(",");
        double lat = Double.parseDouble(latLngArr[0]);
        double lng = Double.parseDouble(latLngArr[1]);
        double radiusMeters = -1;
        if (parts.length >= 3) {
            try { radiusMeters = Double.parseDouble(parts[2]); } catch (Exception ignored) {}
        }
        final double finalRadius = radiusMeters;

        BottomSheetDialog bottomSheet = new BottomSheetDialog(requireContext());
        LinearLayout root = new LinearLayout(requireContext());
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(60, 20, 60, 80);
        root.setBackgroundResource(R.drawable.search_bg);

        View handle = new View(requireContext());
        LinearLayout.LayoutParams handleParams = new LinearLayout.LayoutParams(100, 10);
        handleParams.gravity = Gravity.CENTER_HORIZONTAL;
        handleParams.setMargins(0, 10, 0, 40);
        handle.setLayoutParams(handleParams);
        handle.setBackgroundColor(Color.parseColor("#D1D1D1"));
        root.addView(handle);

        TextView tvLabel = new TextView(requireContext());
        tvLabel.setText(label);
        tvLabel.setTextSize(22);
        tvLabel.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tvLabel.setTextColor(Color.BLACK);
        root.addView(tvLabel);

        TextView tvAddress = new TextView(requireContext());
        tvAddress.setText("Loading address...");
        new Thread(() -> {
            String addr = getAddressFromLatLng(lat, lng);
            if (isAdded() && getActivity() != null) {
                getActivity().runOnUiThread(() -> tvAddress.setText(addr));
            }
        }).start();
        tvAddress.setTextSize(15);
        tvAddress.setTextColor(Color.parseColor("#616161"));
        tvAddress.setPadding(0, 10, 0, 40);
        root.addView(tvAddress);

        if (finalRadius > 0) {
            LinearLayout radiusRow = new LinearLayout(requireContext());
            radiusRow.setOrientation(LinearLayout.HORIZONTAL);
            radiusRow.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rowLp.setMargins(0, 0, 0, 40);
            radiusRow.setLayoutParams(rowLp);

            TextView radiusIcon = new TextView(requireContext());
            radiusIcon.setText("⭕");
            radiusIcon.setTextSize(16);
            radiusIcon.setPadding(0, 0, 12, 0);
            radiusRow.addView(radiusIcon);

            TextView tvRadius = new TextView(requireContext());
            String radiusText = finalRadius >= 1000
                    ? String.format(Locale.getDefault(), "Geofence radius: %.2f km", finalRadius / 1000.0)
                    : String.format(Locale.getDefault(), "Geofence radius: %.0f m", finalRadius);
            tvRadius.setText(radiusText);
            tvRadius.setTextSize(14);
            tvRadius.setTextColor(Color.parseColor("#2563EB"));
            tvRadius.setTypeface(null, Typeface.BOLD);
            radiusRow.addView(tvRadius);
            root.addView(radiusRow);
        }

        com.google.android.gms.maps.MapView mapView = new com.google.android.gms.maps.MapView(requireContext());
        LinearLayout.LayoutParams mapParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 700);
        mapView.setLayoutParams(mapParams);
        mapView.onCreate(null);
        mapView.onResume();

        mapView.getMapAsync(googleMap -> {
            googleMap.getUiSettings().setMapToolbarEnabled(true);
            googleMap.getUiSettings().setAllGesturesEnabled(true);
            LatLng position = new LatLng(lat, lng);
            googleMap.addMarker(new MarkerOptions().position(position).title(label));
            if (finalRadius > 0) {
                googleMap.addCircle(new CircleOptions().center(position).radius(finalRadius).strokeColor(0xFF2563EB).strokeWidth(3f).fillColor(0x282563EB));
                double deg = finalRadius / 111_320.0 * 2.5;
                LatLng sw = new LatLng(lat - deg, lng - deg);
                LatLng ne = new LatLng(lat + deg, lng + deg);
                googleMap.moveCamera(CameraUpdateFactory.newLatLngBounds(new com.google.android.gms.maps.model.LatLngBounds(sw, ne), 80));
            } else {
                googleMap.moveCamera(CameraUpdateFactory.newLatLngZoom(position, 16f));
            }
        });

        com.google.android.material.card.MaterialCardView cardView = new com.google.android.material.card.MaterialCardView(requireContext());
        cardView.setRadius(32f);
        cardView.setCardElevation(4f);
        cardView.addView(mapView);
        root.addView(cardView);

        MaterialButton btnEdit = new MaterialButton(requireContext());
        LinearLayout.LayoutParams editParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        editParams.setMargins(0, 30, 0, 0);
        btnEdit.setLayoutParams(editParams);
        btnEdit.setText("Edit Location & Radius");
        btnEdit.setCornerRadius(24);
        btnEdit.setBackgroundTintList(ColorStateList.valueOf(ContextCompat.getColor(requireContext(), R.color.primary_green)));
        btnEdit.setOnClickListener(v -> {
            bottomSheet.dismiss();
            openMapRadiusPickerForEdit(label, lat, lng, finalRadius, fullDataValue);
        });
        root.addView(btnEdit);

        MaterialButton btnClose = new MaterialButton(requireContext());
        LinearLayout.LayoutParams btnParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        btnParams.setMargins(0, 20, 0, 0);
        btnClose.setLayoutParams(btnParams);
        btnClose.setText("Close");
        btnClose.setCornerRadius(24);
        btnClose.setBackgroundTintList(ColorStateList.valueOf(ContextCompat.getColor(requireContext(), R.color.primary_green)));
        btnClose.setOnClickListener(v -> bottomSheet.dismiss());
        root.addView(btnClose);

        bottomSheet.setContentView(root);
        bottomSheet.show();
    }

    private String getAddressFromLatLng(double lat, double lng) {
        android.location.Geocoder geocoder = new android.location.Geocoder(requireContext(), Locale.getDefault());
        try {
            List<android.location.Address> addresses = geocoder.getFromLocation(lat, lng, 1);
            if (addresses != null && !addresses.isEmpty()) {
                return addresses.get(0).getAddressLine(0);
            }
        } catch (Exception ignored) {}
        return "Address details unavailable";
    }

    private String getCityFromLatLng(double lat, double lng) {
        android.location.Geocoder geocoder = new android.location.Geocoder(requireContext(), Locale.getDefault());
        try {
            List<android.location.Address> addresses = geocoder.getFromLocation(lat, lng, 1);
            if (addresses != null && !addresses.isEmpty()) {
                String city = addresses.get(0).getLocality();
                if (city == null) city = addresses.get(0).getSubAdminArea();
                if (city == null) city = addresses.get(0).getAdminArea();
                return city;
            }
        } catch (Exception ignored) {}
        return null;
    }

    private void openMapRadiusPicker(String name, double lat, double lng) {
        MapRadiusPickerDialog dialog = MapRadiusPickerDialog.newInstance(name, lat, lng);
        dialog.setListener((pickedName, pickedLat, pickedLng, radiusMeters) -> {
            showNameInputDialog(pickedName, pickedLat, pickedLng, radiusMeters, null);
        });
        dialog.show(getChildFragmentManager(), "map_radius_picker");
    }

    private void openMapRadiusPickerForEdit(String name, double lat, double lng, double radius, String oldData) {
        MapRadiusPickerDialog dialog = MapRadiusPickerDialog.newInstance(name, lat, lng, radius);
        dialog.setListener((pickedName, pickedLat, pickedLng, radiusMeters) -> {
            showNameInputDialog(pickedName, pickedLat, pickedLng, radiusMeters, oldData);
        });
        dialog.show(getChildFragmentManager(), "map_radius_picker_edit");
    }

    private void showNameInputDialog(String label, double lat, double lng, double radiusMeters, String oldDataToRemove) {
        LinearLayout container = new LinearLayout(getContext());
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(0, 10, 0, 0);

        com.google.android.material.textfield.TextInputLayout til = new com.google.android.material.textfield.TextInputLayout(requireContext());
        til.setHint("Location Name");
        til.setBoxBackgroundMode(com.google.android.material.textfield.TextInputLayout.BOX_BACKGROUND_OUTLINE);
        til.setBoxCornerRadii(24f, 24f, 24f, 24f);
        til.setBoxStrokeColor(Color.parseColor("#1CA960"));
        til.setHintTextColor(ColorStateList.valueOf(Color.parseColor("#1CA960")));

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(60, 16, 60, 0);

        com.google.android.material.textfield.TextInputEditText input = new com.google.android.material.textfield.TextInputEditText(til.getContext());
        input.setHint("e.g. Home, Office, Gym");
        input.setText(label);
        input.setTypeface(androidx.core.content.res.ResourcesCompat.getFont(requireContext(), R.font.poppins_medium));
        input.setTextSize(16);
        input.setTextColor(Color.parseColor("#1A1A1A"));

        til.addView(input);
        container.addView(til, lp);

        new MaterialAlertDialogBuilder(requireContext(), R.style.CustomMaterialAlertDialog)
                .setTitle("Name this Location")
                .setView(container)
                .setPositiveButton("Save", (dialog, which) -> {
                    String tag = input.getText().toString().trim();
                    if (tag.isEmpty()) tag = "Location";
                    
                    if (oldDataToRemove != null) {
                        currentAlert.targetLocations.remove(oldDataToRemove);
                        if (!addLocationZone(tag, lat, lng, radiusMeters)) {
                            // If it was a duplicate of another existing location, restore the old one
                            currentAlert.targetLocations.add(oldDataToRemove);
                        }
                        updateUI(); // Refresh UI to show correct state
                    } else {
                        addLocationZone(tag, lat, lng, radiusMeters);
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private boolean isDuplicateLocation(double lat, double lng) {
        if (currentAlert.targetLocations == null) return false;
        for (String storedData : currentAlert.targetLocations) {
            try {
                String[] parts = storedData.split("\\|");
                if (parts.length < 2) continue;
                
                // The structure is Name|Lat,Lng|Radius
                String coordsPart = parts[1];
                String[] latLng = coordsPart.split(",");
                if (latLng.length >= 2) {
                    double existingLat = Double.parseDouble(latLng[0].trim());
                    double existingLng = Double.parseDouble(latLng[1].trim());
                    
                    // Use a tolerance of ~11 meters (0.0001 degrees)
                    if (Math.abs(existingLat - lat) < 0.0001 && Math.abs(existingLng - lng) < 0.0001) {
                        if (getContext() != null) {
                            Toast.makeText(getContext(), "This location is already added", Toast.LENGTH_SHORT).show();
                        }
                        return true;
                    }
                }
            } catch (Exception ignored) {}
        }
        return false;
    }

    private void updateQuickZonesVisibility() {
        if (binding == null || currentAlert.targetLocations == null) return;
        boolean hasHome = false, hasOffice = false, hasSchool = false, hasGym = false, hasBar = false;
        for (String loc : currentAlert.targetLocations) {
            String name = loc.split("\\|")[0].toLowerCase();
            if (name.equals("home")) hasHome = true;
            if (name.equals("office")) hasOffice = true;
            if (name.equals("school")) hasSchool = true;
            if (name.equals("gym")) hasGym = true;
            if (name.equals("bar")) hasBar = true;
        }
        binding.btnAddHome.setVisibility(hasHome ? View.GONE : View.VISIBLE);
        binding.dividerHome.setVisibility(hasHome ? View.GONE : View.VISIBLE);
        binding.btnAddOffice.setVisibility(hasOffice ? View.GONE : View.VISIBLE);
        binding.dividerOffice.setVisibility(hasOffice ? View.GONE : View.VISIBLE);
        binding.btnAddSchool.setVisibility(hasSchool ? View.GONE : View.VISIBLE);
        binding.dividerSchool.setVisibility(hasSchool ? View.GONE : View.VISIBLE);
        binding.btnAddGym.setVisibility(hasGym ? View.GONE : View.VISIBLE);
        binding.dividerGym.setVisibility(hasGym ? View.GONE : View.VISIBLE);
        binding.btnAddBar.setVisibility(hasBar ? View.GONE : View.VISIBLE);
        binding.dividerBar.setVisibility(hasBar ? View.GONE : View.VISIBLE);
    }

    private void checkAlertsTutorial() {
        if (isTourPending) return;
        if (getArguments() != null && getArguments().containsKey("pending_lat")) return;

        tutorialHelper = new TutorialHelper(requireActivity());
        if (tutorialHelper.isTutorialDone("alerts_global_v5_done")) return;

        isTourPending = true;
        binding.getRoot().postDelayed(() -> {
            isTourPending = false;
            if (isAdded()) {
                updateCategorySelection(R.id.chipZone);
                showZoneAlertStep();
            }
        }, 500);
    }

    private void showZoneAlertStep() {
        tutorialHelper.showStep(binding.switchLocation, "Universal Zone Alerts",
                "Setup zones once and get notified whenever ANY family member arrives or leaves. Note: Alerts trigger after a 2-minute stay to prevent false notifications.",
                false, new TutorialHelper.TutorialCallback() {
                    @Override public void onNextStep() {
                        updateCategorySelection(R.id.chipSpeed);
                        showSpeedAlertStep();
                    }
                    @Override public void onTutorialFinished() {}
                    @Override public void onSkip() { tutorialHelper.markTutorialDone("alerts_global_v5_done"); }
                });
    }

    private void showSpeedAlertStep() {
        tutorialHelper.showStep(binding.switchSpeed, "Universal Speed Safety",
                "Monitor the driving safety of ALL your connections. Get instant alerts if anyone exceeds your set limit.",
                false, new TutorialHelper.TutorialCallback() {
                    @Override public void onNextStep() {
                        updateCategorySelection(R.id.chipTime);
                        showTimeAlertStep();
                    }
                    @Override public void onTutorialFinished() {}
                    @Override public void onSkip() { tutorialHelper.markTutorialDone("alerts_global_v5_done"); }
                });
    }

    private void showTimeAlertStep() {
        tutorialHelper.showStep(binding.switchTime, "Universal Time Updates",
                "Receive periodic location updates for EVERYONE at your chosen intervals, keeping you updated without opening the app.",
                true, new TutorialHelper.TutorialCallback() {
                    @Override public void onNextStep() { showSaveStep(); }
                    @Override public void onTutorialFinished() { showSaveStep(); }
                    @Override public void onSkip() { tutorialHelper.markTutorialDone("alerts_global_v5_done"); }
                });
    }

    private void showSaveStep() {
        tutorialHelper.showStep(binding.btnSaveAlerts, "Apply to All",
                "Tap here to save and apply these safety rules to ALL your connections instantly.",
                true, new TutorialHelper.TutorialCallback() {
                    @Override public void onNextStep() {}
                    @Override public void onTutorialFinished() {
                        tutorialHelper.markTutorialDone("alerts_global_v5_done");
                    }
                    @Override public void onSkip() { tutorialHelper.markTutorialDone("alerts_global_v5_done"); }
                });
    }

    private void showQuickZonesTutorial() {
        if (tutorialHelper == null) tutorialHelper = new TutorialHelper(requireActivity());
        if (tutorialHelper.isTutorialDone("quick_zones_tour_done")) return;

        tutorialHelper.showStep(binding.cardQuickZones, "Quick Add Zones",
                "You can now instantly add Home, Office, or School locations. Once added, the option disappears from this list to keep things clean!",
                true, new TutorialHelper.TutorialCallback() {
                    @Override public void onNextStep() {}
                    @Override public void onTutorialFinished() {
                        tutorialHelper.markTutorialDone("quick_zones_tour_done");
                    }
                    @Override public void onSkip() {
                        tutorialHelper.markTutorialDone("quick_zones_tour_done");
                    }
                });
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        if (tutorialHelper != null) tutorialHelper.hide();
        binding = null;
    }
}
