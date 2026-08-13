package com.plestar.wheresapp;

import android.util.Log;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.location.Location;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.SearchView;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.chip.Chip;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;
import com.plestar.wheresapp.databinding.ContactRowBinding;
import com.plestar.wheresapp.databinding.FragmentContactsBinding;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class ContactsFragment extends Fragment {
    public enum Mode { NORMAL, DELETE, ALERT, HISTORY }
    private Mode currentMode = Mode.NORMAL;
    private FragmentContactsBinding binding;
    private final ArrayList<Contact> localContacts = new ArrayList<>();
    private final ArrayList<Contact> filteredContacts = new ArrayList<>();
    private ContactsAdapter adapter;
    private String myId;
    private DatabaseReference profilesRef;
    private DatabaseReference friendsRef;
    private DatabaseReference alertRef;
    private String currentTag = "All";
    private SharedPreferences localPrefs;
    private ContactHelper contactHelper;
    private final Handler notifyHandler = new Handler(Looper.getMainLooper());
    private final Runnable notifyRunnable = this::performSortAndFilter;
    private final HashMap<String, ValueEventListener> contactListeners = new HashMap<>();
    private ValueEventListener globalAlertListener;

    private String currentSelectedZoneName = null;
    private ContactAlert currentAlert = null;
    private List<AppNotification> allAlertsHistory = new ArrayList<>();

    private final ActivityResultLauncher<String> requestPermissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), isGranted -> {
                if (!isGranted) {
                    Context context = getContext();
                    if (context != null && isAdded()) {
                        Toast.makeText(context, "Notification permission is required for alerts", Toast.LENGTH_LONG).show();
                    }
                }
            });

    public static ContactsFragment newInstance(Mode mode) {
        ContactsFragment fragment = new ContactsFragment();
        Bundle args = new Bundle();
        args.putSerializable("MODE", mode);
        fragment.setArguments(args);
        return fragment;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater,
                             @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        if (getArguments() != null && getArguments().containsKey("MODE")) {
            currentMode = (Mode) getArguments().getSerializable("MODE");
        }
        
        // Default tag based on mode
        if (currentMode == Mode.NORMAL) currentTag = "Family";

        binding = FragmentContactsBinding.inflate(inflater, container, false);
        myId = requireActivity().getSharedPreferences("app", Context.MODE_PRIVATE).getString("user_id", "");

        localPrefs = requireActivity().getSharedPreferences("local_contacts", Context.MODE_PRIVATE);
        
        // Add listener to refresh list if background service deletes a contact
        localPrefs.registerOnSharedPreferenceChangeListener((prefs, key) -> {
            if ("list".equals(key) && isAdded() && getActivity() != null) {
                getActivity().runOnUiThread(this::loadLocalContacts);
            }
        });

        profilesRef = FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL).getReference("users");
        friendsRef = FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL).getReference("friends");
        alertRef = FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL).getReference("alerts").child(myId);

        // Load Alert Settings and Notifications for Zones badge counts
        NotificationViewModel viewModel = new androidx.lifecycle.ViewModelProvider(this).get(NotificationViewModel.class);
        viewModel.getAllAlerts().observe(getViewLifecycleOwner(), notifications -> {
            if (!isAdded() || binding == null) return;
            allAlertsHistory = notifications;
            if (currentTag != null && currentTag.trim().equalsIgnoreCase("Zones")) {
                filter(binding.searchView.getQuery().toString());
            }
        });

        globalAlertListener = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                if (!isAdded() || binding == null) return;
                if (snapshot.exists()) currentAlert = snapshot.getValue(ContactAlert.class);
                if (currentTag != null && currentTag.trim().equalsIgnoreCase("Zones")) {
                    filter(binding.searchView.getQuery().toString());
                }
            }
            @Override public void onCancelled(@NonNull DatabaseError error) {}
        };
        alertRef.child("global_settings").addValueEventListener(globalAlertListener);

        adapter = new ContactsAdapter(filteredContacts);
        binding.recyclerView.setLayoutManager(new LinearLayoutManager(getContext()));
        binding.recyclerView.setAdapter(adapter);

        binding.btnSearchAll.setVisibility(View.GONE);
        binding.btnSearchAll.setOnClickListener(v -> {
            Set<String> savedSet = localPrefs.getStringSet("list", new HashSet<>());
            ArrayList<String> idsInThisCategory = new ArrayList<>();

            for (String entry : savedSet) {
                String[] parts = entry.split("\\|");
                if (parts.length >= 1) {
                    if (currentTag.equals("All") || (parts.length >= 2 && parts[1].equals(currentTag))) {
                        idsInThisCategory.add(parts[0]);
                    }
                }
            }

            if (idsInThisCategory.isEmpty()) {
                Toast.makeText(getContext(), "No users in " + currentTag + " to show on map", Toast.LENGTH_SHORT).show();
                return;
            }

            ((HomeActivity) requireActivity()).showUsersOnMap(idsInThisCategory, currentTag);
        });

        contactHelper = new ContactHelper(requireContext(), new ContactHelper.ContactListener() {
            @Override
            public void onContactsUpdated() {
                if (isAdded() && getActivity() != null) {
                    loadLocalContacts();
                }
            }

            @Override
            public void onUpgradeRequired(String message) {
                showUpgradeDialog(message);
            }

            @Override
            public boolean isPremium() {
                if (getActivity() instanceof HomeActivity) {
                    return ((HomeActivity) getActivity()).isPremiumUser();
                }
                return false;
            }

            @Override
            public int getContactCount() {
                return localContacts.size();
            }

            @Override
            public int getContactCountByCategory(String category) {
                if (category == null || category.equalsIgnoreCase("All")) return localContacts.size();
                int count = 0;
                for (Contact c : localContacts) {
                    if (c.tag != null && c.tag.contains(category)) count++;
                }
                return count;
            }
        });

        setupListeners();
        loadLocalContacts();
        contactHelper.startFriendSync();
        checkNotificationPermissionAndSave();

        binding.getRoot().postDelayed(() -> {
            if (isAdded()) {
                TutorialHelper th = new TutorialHelper(requireActivity());
                if (th.isTutorialDone("home_topbar_v1_done")) {
                    checkContactsTutorial();
                }
            }
        }, 1500);

        return binding.getRoot();
    }

    private TutorialHelper tutorialHelper;
    public void checkContactsTutorial() {
        if (getActivity() == null || !isAdded()) return;
        tutorialHelper = new TutorialHelper(requireActivity());
        
        // Context-Aware Tutorial Selection
        if (currentMode == Mode.DELETE) {
            if (tutorialHelper.isTutorialDone("contacts_mgmt_v5_done")) return;
            showQuickAddStep();
        } else {
            if (tutorialHelper.isTutorialDone("contacts_main_v5_done")) return;
            showCategoryStep();
        }
    }

    private void showCategoryStep() {
        tutorialHelper.showStep(binding.topCategoryGroup, "Organize Your Circles",
                "Easily group your connections! Switch between Family, Friends, Work, or Auto to keep your safety feed organized.",
                false, new TutorialHelper.TutorialCallback() {
                    @Override public void onNextStep() {
                        showMapToggleStep();
                    }
                    @Override public void onTutorialFinished() {}
                    @Override public void onSkip() { tutorialHelper.markTutorialDone("contacts_main_v5_done"); }
                });
    }

    private void showQuickAddStep() {
        // Target the RecyclerView to show relationship templates
        tutorialHelper.showStep(binding.recyclerView, "Quick Connection Add",
                "Simply tap on templates like 'Dad' or 'Mom' to connect instantly with your family members. Free accounts can add up to 5 family members using these templates.",
                false, new TutorialHelper.TutorialCallback() {
                    @Override public void onNextStep() { showRelationBadgeStep(); }
                    @Override public void onTutorialFinished() {}
                    @Override public void onSkip() { tutorialHelper.markTutorialDone("contacts_mgmt_v5_done"); }
                });
    }

    private void showRelationBadgeStep() {
        tutorialHelper.showStep(binding.recyclerView, "Easy Identification",
                "Your family members now have colorful badges (e.g., Green for Spouse, Blue for Dad) to help you identify them at a glance on the map and list.",
                false, new TutorialHelper.TutorialCallback() {
                    @Override public void onNextStep() { 
                        boolean isPremium = getActivity() instanceof HomeActivity && ((HomeActivity) getActivity()).isPremiumUser();
                        if (isPremium || !"Family".equals(currentTag)) {
                            showAddStep();
                        } else {
                            // Finish MGMT tutorial
                            tutorialHelper.markTutorialDone("contacts_mgmt_v5_done");
                        }
                    }
                    @Override public void onTutorialFinished() {
                        tutorialHelper.markTutorialDone("contacts_mgmt_v5_done");
                    }
                    @Override public void onSkip() { tutorialHelper.markTutorialDone("contacts_mgmt_v5_done"); }
                });
    }

    private void showAddStep() {
        if (binding.fabAddContact.getVisibility() != View.VISIBLE) {
            tutorialHelper.markTutorialDone("contacts_mgmt_v5_done");
            return;
        }
        tutorialHelper.showStep(binding.fabAddContact, "Custom Connections",
                "Need to add custom roles or extra people? Premium users can search for any WheresApp user by ID or phone number here.",
                true, new TutorialHelper.TutorialCallback() {
                    @Override public void onNextStep() {}
                    @Override public void onTutorialFinished() {
                        tutorialHelper.markTutorialDone("contacts_mgmt_v5_done");
                    }
                    @Override public void onSkip() { tutorialHelper.markTutorialDone("contacts_mgmt_v5_done"); }
                });
    }

    private void showMapToggleStep() {
        if (currentMode != Mode.NORMAL) return;
        tutorialHelper.showStep(binding.fabMapView, "Live Map View",
                "Switch to the map anytime to see your connections' real-time movements on a beautiful, interactive interface.",
                true, new TutorialHelper.TutorialCallback() {
                    @Override public void onNextStep() {}
                    @Override public void onTutorialFinished() {
                        tutorialHelper.markTutorialDone("contacts_main_v5_done");
                    }
                    @Override public void onSkip() { tutorialHelper.markTutorialDone("contacts_main_v5_done"); }
                });
    }

    private void checkNotificationPermissionAndSave() {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            if (androidx.core.content.ContextCompat.checkSelfPermission(requireContext(),
                    android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                requestPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS);
            }
        }
    }

    private void setupListeners() {
        binding.searchView.setOnQueryTextListener(new SearchView.OnQueryTextListener() {
            @Override
            public boolean onQueryTextSubmit(String query) { return false; }
            @Override
            public boolean onQueryTextChange(String newText) {
                filter(newText);
                return true;
            }
        });

        binding.topCategoryGroup.setOnCheckedChangeListener((group, checkedId) -> {
            Chip chip = binding.getRoot().findViewById(checkedId);
            if (chip != null) {
                currentTag = chip.getText().toString();
                currentSelectedZoneName = null; // Reset zone selection when changing tags
                
                // Show/Hide Add Contact FAB based on category and mode
                boolean isPremium = getActivity() instanceof HomeActivity && ((HomeActivity) getActivity()).isPremiumUser();
                
                if (currentTag.equals("All")) {
                    binding.fabAddContact.setVisibility(View.GONE);
                } else if (currentTag.equals("Zones")) {
                    binding.fabAddContact.setVisibility(currentMode == Mode.NORMAL ? View.VISIBLE : View.GONE);
                } else if (currentTag.equals("Family")) {
                    // In Real-Time (Normal), show FAB so they can go to Management.
                    // In Connections Management (Delete), hide FAB for free users.
                    if (currentMode == Mode.NORMAL) {
                        binding.fabAddContact.setVisibility(View.VISIBLE);
                    } else {
                        binding.fabAddContact.setVisibility(isPremium ? View.VISIBLE : View.GONE);
                    }
                } else {
                    binding.fabAddContact.setVisibility(currentMode == Mode.NORMAL || currentMode == Mode.DELETE ? View.VISIBLE : View.GONE);
                }
                
                filter(binding.searchView.getQuery().toString());
            }
        });

        if (binding.topCategoryGroup.getCheckedChipId() == View.NO_ID) {
            if (currentMode == Mode.NORMAL) {
                binding.topCategoryGroup.check(R.id.chipFamily);
            } else {
                binding.topCategoryGroup.check(R.id.chipAll);
            }
        }

        binding.topCategoryGroup.setVisibility(currentMode == Mode.NORMAL || currentMode == Mode.DELETE ? View.VISIBLE : View.GONE);

        // UI Adjustments for "Real-Time" vs "Connections Management"
        if (currentMode == Mode.NORMAL) {
            binding.chipAll.setVisibility(View.GONE);
            binding.chipAuto.setVisibility(View.GONE);
            binding.chipZones.setVisibility(View.VISIBLE);
            binding.ContactsPageTitle.setVisibility(View.GONE);
            binding.fabMapView.setVisibility(View.VISIBLE);
            binding.fabMapView.setOnClickListener(v -> {
                if (getActivity() instanceof HomeActivity) {
                    ((HomeActivity) getActivity()).replaceFragment(new MapFragment());
                }
            });
        } else if (currentMode == Mode.DELETE) {
            binding.chipAll.setVisibility(View.GONE);
            binding.chipAuto.setVisibility(View.GONE);
            binding.chipZones.setVisibility(View.GONE); // ONLY show in NORMAL mode
            binding.chipFamily.setChecked(true);
            binding.ContactsPageTitle.setVisibility(View.VISIBLE);
            binding.fabMapView.setVisibility(View.GONE);
        } else {
            binding.chipZones.setVisibility(View.GONE);
            binding.ContactsPageTitle.setVisibility(View.GONE);
            binding.fabMapView.setVisibility(View.GONE);
        }

        binding.fabAddContact.setOnClickListener(v -> {
            if ("Zones".equals(currentTag)) {
                if (getActivity() instanceof HomeActivity) {
                    HomeActivity home = (HomeActivity) getActivity();
                    home.updateBottomNavSelection(R.id.navigation_alerts);
                    home.replaceFragment(new AlertSettingFragment());
                }
                return;
            }

            if (currentMode == Mode.NORMAL && "Family".equals(currentTag)) {
                // When in Real-Time (Family), clicking '+' takes you to Connections Management 
                if (getActivity() instanceof HomeActivity) {
                    ((HomeActivity) getActivity()).replaceFragment(ContactsFragment.newInstance(Mode.DELETE));
                    return;
                }
            }

            // GATING: Custom family roles are premium
            if ("Family".equals(currentTag) && getActivity() instanceof HomeActivity && !((HomeActivity) getActivity()).isPremiumUser()) {
                new MaterialAlertDialogBuilder(requireContext(), R.style.CustomMaterialAlertDialog)
                    .setTitle("Custom Family Roles")
                    .setMessage("Adding custom family members like 'Uncle' or 'Cousin' is a Premium feature. Unlock WheresApp Premium to add your entire family circle.")
                    .setPositiveButton("Upgrade Now", (dialog, which) -> {
                        ((HomeActivity) getActivity()).replaceFragment(new PremiumFragment(), true);
                    })
                    .setNegativeButton("Later", null)
                    .show();
                return;
            }
            
            contactHelper.showAddContactDialog(currentTag);
        });

        // Initial visibility
        boolean isPremium = getActivity() instanceof HomeActivity && ((HomeActivity) getActivity()).isPremiumUser();
        if (currentTag.equals("All")) {
            binding.fabAddContact.setVisibility(View.GONE);
        } else if (currentTag.equals("Zones")) {
            binding.fabAddContact.setVisibility(currentMode == Mode.NORMAL ? View.VISIBLE : View.GONE);
        } else if (currentTag.equals("Family")) {
            if (currentMode == Mode.NORMAL) {
                binding.fabAddContact.setVisibility(View.VISIBLE);
            } else {
                binding.fabAddContact.setVisibility(isPremium ? View.VISIBLE : View.GONE);
            }
        } else {
            binding.fabAddContact.setVisibility(currentMode == Mode.NORMAL || currentMode == Mode.DELETE ? View.VISIBLE : View.GONE);
        }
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

    private void loadLocalContacts() {
        localContacts.clear();
        Set<String> savedSet = localPrefs.getStringSet("list", new HashSet<>());
        HashMap<String, Contact> mergedMap = new HashMap<>();

        for (String entry : savedSet) {
            String[] parts = entry.split("\\|");
            if (parts.length >= 3) {
                String id = parts[0];
                String category = parts[1];
                String name = parts[2];
                if (name == null || name.isEmpty() || name.equalsIgnoreCase("null")) {
                    name = "Unknown User";
                }
                String phone = (parts.length > 3) ? parts[3] : "";
                String type = (parts.length > 4) ? parts[4] : "mobile";
                String relation = (parts.length > 5) ? parts[5] : "";
                
                if (!category.equals("Family") && !category.equals("Friends") && !category.equals("Work") && !category.equals("Auto")) {
                    category = "Others";
                }

                if (mergedMap.containsKey(id)) {
                    Contact existing = mergedMap.get(id);
                    if (existing != null && existing.tag != null && !existing.tag.contains(category)) {
                        existing.tag += ", " + category;
                    }
                } else {
                    Contact c = new Contact(name, id);
                    c.tag = category;
                    c.phone = phone;
                    c.type = type;
                    c.relation = relation;
                    mergedMap.put(id, c);
                }
            }
        }

        for (Contact c : mergedMap.values()) {
            fetchLiveStatus(c);
            localContacts.add(c);
        }
        sortAndNotify();
    }

    private void fetchLiveStatus(Contact c) {
        ValueEventListener oldListener = contactListeners.get(c.userId);
        if (oldListener != null) {
            profilesRef.child(c.userId).removeEventListener(oldListener);
        }
        ValueEventListener listener = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                // IMPORTANT: Only consider active if it exists AND has a name.
                // If account is deleted (node missing), the LocationService handles the removal.
                if (snapshot.exists() && snapshot.hasChild("name")) {
                    c.lastUpdated = snapshot.child("lastUpdated").getValue(Long.class);
                    c.city = snapshot.child("city").getValue(String.class);
                    c.state = snapshot.child("state").getValue(String.class);
                    c.lat = snapshot.child("latitude").getValue(Double.class) != null ? snapshot.child("latitude").getValue(Double.class) : 0;
                    c.lng = snapshot.child("longitude").getValue(Double.class) != null ? snapshot.child("longitude").getValue(Double.class) : 0;
                    String newName = snapshot.child("name").getValue(String.class);
                    if (newName != null && !newName.isEmpty() && !newName.equalsIgnoreCase("null")) {
                        c.name = newName;
                    }
                    c.profilePic = snapshot.child("profilePic").getValue(String.class);
                    c.vehicleNumber = snapshot.child("vehicleNumber").getValue(String.class);
                    c.type = snapshot.child("type").getValue(String.class);
                    
                    // Update local cache if name or type changed
                    updateLocalCache(c);
                    sortAndNotify();
                }
            }
            @Override public void onCancelled(@NonNull DatabaseError error) {}
        };
        profilesRef.child(c.userId).addValueEventListener(listener);
        contactListeners.put(c.userId, listener);
    }

    private void updateLocalCache(Contact c) {
        Set<String> currentSet = localPrefs.getStringSet("list", new HashSet<>());
        Set<String> updatedSet = new HashSet<>();
        boolean changed = false;
        for (String entry : currentSet) {
            if (entry.startsWith(c.userId + "|")) {
                String[] parts = entry.split("\\|");
                String relation = (parts.length > 5) ? parts[5] : (c.relation != null ? c.relation : "Friend");
                String newEntry = c.userId + "|" + (parts.length > 1 ? parts[1] : c.tag) + "|" + c.name + "|" + c.phone + "|" + c.type + "|" + relation;
                if (!newEntry.equals(entry)) {
                    updatedSet.add(newEntry);
                    changed = true;
                } else {
                    updatedSet.add(entry);
                }
            } else {
                updatedSet.add(entry);
            }
        }
        if (changed) {
            localPrefs.edit().putStringSet("list", updatedSet).apply();
        }
    }

    private void filter(String text) {
        Log.d("ContactsSearch", "Filter text: '" + text + "' | Current Tag: " + currentTag);
        filteredContacts.clear();
        String query = text.toLowerCase().trim();
        String currentTagClean = (currentTag != null) ? currentTag.trim() : "";
        
        // STRENGTHEN DETECTION: Ensure "Zones" is detected regardless of subtle string differences
        boolean isZonesMode = currentTagClean.equalsIgnoreCase("Zones") || currentTagClean.toLowerCase().contains("zone");
        Log.d("ContactsSearch", "isZonesMode: " + isZonesMode);

        if (isZonesMode) {
            if (currentSelectedZoneName == null) {
                Log.d("ContactsSearch", "Mode: Zones List");
                // Show list of Zones
                boolean hasZones = false;
                if (currentAlert != null && currentAlert.targetLocations != null) {
                    Log.d("ContactsSearch", "Target Locations Found: " + currentAlert.targetLocations.size());
                    for (String loc : currentAlert.targetLocations) {
                        try {
                            String[] parts = loc.split("\\|");
                            if (parts.length < 2) {
                                Log.w("ContactsSearch", "Invalid location format: " + loc);
                                continue;
                            }
                            
                            hasZones = true;
                            String label = parts[0].trim();
                            
                            if (!query.isEmpty() && !label.toLowerCase().contains(query)) {
                                continue; 
                            }
                            Log.d("ContactsSearch", "Adding Zone to filtered list: " + label);

                            Contact zoneContact = new Contact(label, "ZONE_" + label);
                            zoneContact.isZone = true;
                            zoneContact.tag = "Zones";
                            
                            // Handle both formats: Label|Lat,Lng|Radius AND Label|Lat|Lng|Radius
                            if (parts[1].contains(",")) {
                                String[] coords = parts[1].split(",");
                                zoneContact.lat = Double.parseDouble(coords[0].trim());
                                zoneContact.lng = Double.parseDouble(coords[1].trim());
                                if (parts.length >= 3) {
                                    zoneContact.radius = (int) Double.parseDouble(parts[2].trim());
                                }
                            } else if (parts.length >= 3) {
                                zoneContact.lat = Double.parseDouble(parts[1].trim());
                                zoneContact.lng = Double.parseDouble(parts[2].trim());
                                if (parts.length >= 4) {
                                    zoneContact.radius = (int) Double.parseDouble(parts[3].trim());
                                }
                            }

                            // Calculate unread count
                            int unread = 0;
                            String searchLabel = label.toLowerCase();
                            if (allAlertsHistory != null) {
                                for (AppNotification alert : allAlertsHistory) {
                                    if (!alert.isRead) {
                                        boolean mMsg = alert.message != null && alert.message.toLowerCase().contains(searchLabel);
                                        boolean mTitle = alert.title != null && alert.title.toLowerCase().contains(searchLabel);
                                        if (mMsg || mTitle) unread++;
                                    }
                                }
                            }
                            zoneContact.unreadCount = unread;
                            
                            if (query.isEmpty() || label.toLowerCase().contains(query)) {
                                filteredContacts.add(zoneContact);
                            }
                        } catch (Exception e) {
                            e.printStackTrace();
                        }
                    }
                }
            } else {
                // Show users in specific zone
                // Combined Header: Back Icon + "Users in [ZoneName]"
                Contact combinedHeader = new Contact("Users in " + currentSelectedZoneName, "ZONE_BACK");
                combinedHeader.isTemplate = true;
                combinedHeader.relation = "Zones"; 
                filteredContacts.add(combinedHeader);

                // Find the selected zone details
                double zLat = 0, zLng = 0;
                int zRadius = 0;
                if (currentAlert != null && currentAlert.targetLocations != null) {
                    for (String loc : currentAlert.targetLocations) {
                        if (loc.startsWith(currentSelectedZoneName + "|")) {
                            try {
                                String[] parts = loc.split("\\|");
                                if (parts.length >= 2) {
                                    if (parts[1].contains(",")) {
                                        String[] coords = parts[1].split(",");
                                        zLat = Double.parseDouble(coords[0].trim());
                                        zLng = Double.parseDouble(coords[1].trim());
                                        if (parts.length >= 3) zRadius = (int) Double.parseDouble(parts[2].trim());
                                    } else if (parts.length >= 3) {
                                        zLat = Double.parseDouble(parts[1].trim());
                                        zLng = Double.parseDouble(parts[2].trim());
                                        if (parts.length >= 4) zRadius = (int) Double.parseDouble(parts[3].trim());
                                    }
                                }
                            } catch (Exception ignored) {}
                            break;
                        }
                    }
                }

                // Filter contacts by proximity to this zone
                boolean foundAnyone = false;
                for (Contact c : localContacts) {
                    if (c.lat != 0 && c.lng != 0) {
                        float[] results = new float[1];
                        android.location.Location.distanceBetween(zLat, zLng, c.lat, c.lng, results);
                        if (results[0] <= zRadius) {
                            if (query.isEmpty() || c.name.toLowerCase().contains(query)) {
                                filteredContacts.add(c);
                                foundAnyone = true;
                            }
                        }
                    }
                }

                if (!foundAnyone && query.isEmpty()) {
                    Contact emptyMsg = new Contact("No added contacts in this zone", "EMPTY_STATE");
                    emptyMsg.isTemplate = true;
                    emptyMsg.relation = "Zones";
                    filteredContacts.add(emptyMsg);
                }
            }
        } else {
            // Original filtering logic
            for (Contact c : localContacts) {
                boolean matchesTag;
                if (currentTagClean.equalsIgnoreCase("All")) {
                    matchesTag = true;
                } else if (currentTagClean.equalsIgnoreCase("Family")) {
                    matchesTag = c.tag != null && c.tag.contains("Family");
                } else if (currentTagClean.equalsIgnoreCase("Friends")) {
                    matchesTag = c.tag != null && c.tag.contains("Friends");
                } else if (currentTagClean.equalsIgnoreCase("Work")) {
                    matchesTag = c.tag != null && c.tag.contains("Work");
                } else if (currentTagClean.equalsIgnoreCase("Auto")) {
                    matchesTag = c.tag != null && c.tag.contains("Auto");
                } else {
                    matchesTag = c.tag != null && c.tag.equalsIgnoreCase(currentTagClean);
                }
                if (matchesTag) {
                    if (query.isEmpty() || c.name.toLowerCase().contains(query) ||
                            c.userId.toLowerCase().contains(query) ||
                            c.phone.contains(query) ||
                            (c.vehicleNumber != null && c.vehicleNumber.toLowerCase().contains(query))) {
                        filteredContacts.add(c);
                    }
                }
            }
        }

        // 3. Add templates if appropriate
        if (query.isEmpty() && (currentTagClean.equalsIgnoreCase("All") || currentTagClean.equalsIgnoreCase("Family")) && currentMode == Mode.DELETE && currentSelectedZoneName == null) {
            boolean hasRealContacts = !filteredContacts.isEmpty();
            
            // Add a separator/header if there are already contacts
            if (hasRealContacts) {
                Contact suggestionHeader = new Contact("Suggested Connections", "SECTION_HEADER");
                suggestionHeader.isTemplate = true;
                filteredContacts.add(suggestionHeader);
            }
            
            addTemplatesToList();
        }

        // 4. Decide what to show
        if (filteredContacts.isEmpty()) {
            // Truly empty (no contacts, no templates)
            binding.recyclerView.setVisibility(View.GONE);
            binding.layoutEmpty.setVisibility(View.VISIBLE);
            
            if (text.isEmpty()) {
                if (currentTagClean.equalsIgnoreCase("All")) {
                    binding.tvEmptyMsg.setText("No connections added yet");
                    binding.tvEmptySubMsg.setText("Switch to a category to add new contacts");
                } else if (isZonesMode) {
                    if (currentSelectedZoneName == null) {
                        binding.tvEmptyMsg.setText("No Safety Zones added yet");
                        binding.tvEmptySubMsg.setText("Tap '+' at bottom to add safety zones");
                    } else {
                        binding.tvEmptyMsg.setText("No added contacts in this zone");
                        binding.tvEmptySubMsg.setText("Contacts near this zone will appear here");
                    }
                } else {
                    binding.tvEmptyMsg.setText("No " + currentTag + " contacts added");
                    binding.tvEmptySubMsg.setText("Tap '+' to add connections");
                }
            } else {
                binding.tvEmptyMsg.setText("No results found for '" + text + "'");
                binding.tvEmptySubMsg.setText("Try a different search term");
            }
        } else {
            // Has real contacts or templates
            binding.recyclerView.setVisibility(View.VISIBLE);
            binding.layoutEmpty.setVisibility(View.GONE);
            
            // If ONLY templates are present, add a clean setup header at the very top
            boolean hasRealContacts = false;
            for(Contact c : filteredContacts) if(!c.isTemplate) { hasRealContacts = true; break; }
            
            if (!hasRealContacts && query.isEmpty() && !isZonesMode && (currentTagClean.equalsIgnoreCase("Family") || currentTagClean.equalsIgnoreCase("All"))) {
                // Add a "Quickly Add Family" header at the top
                Contact quickHeader = new Contact("Quickly Add Family", "SECTION_HEADER");
                quickHeader.isTemplate = true;
                filteredContacts.add(0, quickHeader);
                
                // Add the "No connections" message as a footer at the bottom
                Contact emptyFooter = new Contact("No connections added yet", "EMPTY_STATE_FOOTER");
                emptyFooter.isTemplate = true;
                filteredContacts.add(emptyFooter);
            }
        }

        adapter.notifyDataSetChanged();
    }

    private void addTemplatesToList() {
        Set<String> used = new HashSet<>();
        for (Contact c : localContacts) {
            if (c.tag.contains("Family") && c.relation != null) {
                used.add(c.relation.toLowerCase());
            }
        }

        String[] relations = {"Dad", "Mom", "Brother", "Sister", "Spouse/Partner", "Children"};
        for (String rel : relations) {
            if (!used.contains(rel.toLowerCase())) {
                Contact t = new Contact(rel, "TEMPLATE_" + rel.toUpperCase());
                t.isTemplate = true;
                t.relation = rel;
                filteredContacts.add(t);
            }
        }
        
        // Always show "Others" template
        Contact others = new Contact("Others", "TEMPLATE_OTHERS");
        others.isTemplate = true;
        others.relation = "Others";
        filteredContacts.add(others);
    }

    public static class Contact {
        String name, userId, tag, city, state, phone, profilePic, vehicleNumber, type, relation;
        Long lastUpdated;
        boolean showRealName = false;
        boolean isTemplate = false;
        boolean isZone = false;
        double lat, lng;
        int radius;
        int unreadCount;

        Contact(String name, String userId) { this.name = name; this.userId = userId; }
        int getStatusPriority() {
            if (lastUpdated == null) return 2;
            long diff = System.currentTimeMillis() - lastUpdated;
            if (diff < 600000) return 0;
            if (diff < 86400000) return 1;
            return 2;
        }

        String getDisplayName() {
            if (relation != null && !relation.isEmpty()) {
                // Only show relation for family members (Dad, Mom, Brother, etc.)
                boolean isFamily = !relation.equalsIgnoreCase("Friend") 
                        && !relation.equalsIgnoreCase("Work") 
                        && !relation.equalsIgnoreCase("Other")
                        && !relation.equalsIgnoreCase("Colleague")
                        && !relation.equalsIgnoreCase("Auto")
                        && !relation.equalsIgnoreCase("Vehicle");
                
                if (isFamily) {
                    return relation;
                }
            }
            if (name == null || name.isEmpty() || name.equalsIgnoreCase("null")) {
                return "Unknown";
            }
            return name;
        }
    }

    private void sortAndNotify() {
        notifyHandler.removeCallbacks(notifyRunnable);
        notifyHandler.postDelayed(notifyRunnable, 200);
    }

    private void performSortAndFilter() {
        if (!isAdded() || getContext() == null) return;

        Collections.sort(localContacts, (c1, c2) -> {
            int p1 = c1.getStatusPriority();
            int p2 = c2.getStatusPriority();
            if (p1 != p2) return Integer.compare(p1, p2);
            return c1.name.compareToIgnoreCase(c2.name);
        });

        filter(binding.searchView.getQuery().toString());
    }

    class ContactsAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        private final List<Contact> contacts;

        private static final int TYPE_CONTACT = 0;
        private static final int TYPE_EMPTY = 2;

        public ContactsAdapter(List<Contact> contacts) {
            this.contacts = contacts;
        }

        @Override
        public int getItemViewType(int position) {
            Contact c = contacts.get(position);
            if ("EMPTY_STATE".equals(c.userId)) return TYPE_EMPTY;
            return TYPE_CONTACT;
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            if (viewType == TYPE_EMPTY) {
                View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_empty_state, parent, false);
                return new EmptyViewHolder(v);
            }
            ContactRowBinding itemBinding = ContactRowBinding.inflate(
                    LayoutInflater.from(parent.getContext()), parent, false);
            return new ViewHolder(itemBinding);
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            Contact user = contacts.get(position);
            if (holder instanceof ViewHolder) {
                ((ViewHolder) holder).bind(user);
            } else if (holder instanceof EmptyViewHolder) {
                ((EmptyViewHolder) holder).bind(user);
            }
        }

        @Override
        public int getItemCount() {
            return contacts.size();
        }

        class EmptyViewHolder extends RecyclerView.ViewHolder {
            TextView tvMsg, tvSubMsg;
            ImageView imgEmpty;
            public EmptyViewHolder(@NonNull View itemView) {
                super(itemView);
                tvMsg = itemView.findViewById(R.id.tvEmptyMsg);
                tvSubMsg = itemView.findViewById(R.id.tvEmptySubMsg);
                imgEmpty = itemView.findViewById(R.id.imgEmpty);
            }
            public void bind(Contact c) {
                float density = itemView.getContext().getResources().getDisplayMetrics().density;
                
                if ("EMPTY_STATE".equals(c.userId)) {
                    tvMsg.setText(c.name);
                    tvMsg.setTextSize(14); // Smaller for inline empty state
                    tvSubMsg.setVisibility(View.GONE);
                    imgEmpty.setVisibility(View.GONE);
                    itemView.setPadding(0, (int)(24 * density), 0, (int)(24 * density));
                    return;
                }

                tvMsg.setTextSize(17);
                tvSubMsg.setVisibility(View.VISIBLE);
                imgEmpty.setVisibility(View.VISIBLE);
                itemView.setPadding((int)(32 * density), (int)(48 * density), (int)(32 * density), (int)(48 * density));

                if (currentTag.equals("All")) {
                    tvMsg.setText("No connections added yet");
                    tvSubMsg.setText("Switch to a category to add new contacts");
                } else {
                    tvMsg.setText("No " + currentTag + " contacts added");
                    tvSubMsg.setText("Tap '+' to add connections");
                }
            }
        }

        class ViewHolder extends RecyclerView.ViewHolder {
            private final ContactRowBinding itemBinding;

            public ViewHolder(ContactRowBinding itemBinding) {
                super(itemBinding.getRoot());
                this.itemBinding = itemBinding;
            }

            public void bind(Contact user) {
                // Reset all shared view properties to default state before binding
                float density = itemView.getContext().getResources().getDisplayMetrics().density;
                itemBinding.getRoot().setCardElevation(2 * density);
                itemBinding.getRoot().setStrokeWidth((int) (1 * density));
                itemBinding.getRoot().setCardBackgroundColor(Color.WHITE);
                itemBinding.openMapClick.setBackgroundColor(Color.WHITE); // ENSURE WHITE BACKGROUND
                itemBinding.openMapClick.setClickable(true);
                itemBinding.openMapClick.setFocusable(true);
                itemBinding.openMapClick.setOnClickListener(null);
                itemBinding.namePhone.setOnClickListener(null);
                itemBinding.getRoot().setOnClickListener(null);

                itemBinding.imgProfile.setImageTintList(null);
                itemBinding.imgProfile.setPadding(0, 0, 0, 0);
                itemBinding.avatarFrame.setCardBackgroundColor(Color.parseColor("#F8F9FA"));
                itemBinding.avatarFrame.setVisibility(View.VISIBLE);
                itemBinding.openAlert.setImageResource(R.drawable.alerts);
                itemBinding.openAlert.setImageTintList(null);
                itemBinding.openAlert.setPadding(8, 8, 8, 8);
                
                // Reset margins (prevent header margins from sticking to normal rows)
                if (itemBinding.getRoot().getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
                    ViewGroup.MarginLayoutParams mlp = (ViewGroup.MarginLayoutParams) itemBinding.getRoot().getLayoutParams();
                    mlp.setMargins((int)(12 * density), (int)(6 * density), (int)(12 * density), (int)(6 * density));
                    itemBinding.getRoot().setLayoutParams(mlp);
                }
                
                // --- CRITICAL: FULL VISIBILITY RESET ---
                // This prevents "ghost" icons or separators from appearing due to view recycling
                itemBinding.statusLayout.setVisibility(View.VISIBLE);
                itemBinding.statusSeparator.setVisibility(View.GONE);
                itemBinding.deviceStatusContainer.setVisibility(View.GONE);
                itemBinding.lastSeen.setVisibility(View.GONE);
                itemBinding.location.setVisibility(View.GONE);
                itemBinding.tvRealName.setVisibility(View.GONE);
                itemBinding.deletedBadge.setVisibility(View.GONE);
                itemBinding.openRoute.setVisibility(View.GONE);
                itemBinding.openMap.setVisibility(View.GONE);
                itemBinding.deleteContact.setVisibility(View.GONE);

                itemBinding.lastSeen.setGravity(android.view.Gravity.START);

                // Reset internal padding of the content container (prevent sticky compact padding from headers)
                if (itemBinding.openMapClick.getChildCount() > 0 && itemBinding.openMapClick.getChildAt(0) instanceof ViewGroup) {
                    ViewGroup content = (ViewGroup) itemBinding.openMapClick.getChildAt(0);
                    content.setPadding((int)(16 * density), (int)(16 * density), (int)(16 * density), (int)(16 * density));
                }

                itemBinding.namePhone.setTypeface(androidx.core.content.res.ResourcesCompat.getFont(itemView.getContext(), R.font.poppins_medium));
                itemBinding.namePhone.setTextColor(Color.parseColor("#1A1A1A"));
                itemBinding.namePhone.setGravity(android.view.Gravity.START);
                itemBinding.namePhone.setTextSize(16);
                itemBinding.namePhone.setMaxWidth((int) (160 * itemView.getContext().getResources().getDisplayMetrics().density));
                itemBinding.namePhone.setSingleLine(true);
                itemBinding.namePhone.setEllipsize(android.text.TextUtils.TruncateAt.END);

                // Reset avatar size to default (54dp)
                ViewGroup.LayoutParams avatarParams = itemBinding.avatarFrame.getLayoutParams();
                avatarParams.width = (int) (54 * density);
                avatarParams.height = (int) (54 * density);
                itemBinding.avatarFrame.setLayoutParams(avatarParams);
                itemBinding.avatarFrame.setRadius(27 * density);

                if (user.isTemplate) {
                    bindTemplate(user);
                    return;
                }

                if (user.isZone) {
                    bindZone(user);
                    return;
                }
                
                // Reset visibility for contacts
                itemBinding.statusLayout.setVisibility(View.VISIBLE);
                itemBinding.statusSeparator.setVisibility(View.VISIBLE);
                itemBinding.deviceStatusContainer.setVisibility(View.VISIBLE);
                itemBinding.avatarFrame.setVisibility(View.VISIBLE);

                // --- DESIGN FIX: ONLY NAME ON TOP (BOLD) ---
                itemBinding.namePhone.setText(user.name);
                itemBinding.tvRealName.setVisibility(View.GONE); 

                String type = user.type != null ? user.type : "mobile";
                int iconRes;
                String pillLabel;
                int pillBgColor = Color.parseColor("#F1F3F4");
                int pillTextColor = Color.parseColor("#5F6368");
                boolean isFamily = user.tag != null && user.tag.contains("Family");

                // --- RELATION IN PILL (No device info for family) ---
                if (isFamily && user.relation != null && !user.relation.isEmpty()) {
                    pillLabel = user.relation;
                    iconRes = R.drawable.baseline_person_24;
                    String rel = user.relation.toLowerCase();
                    if (rel.equals("dad") || rel.equals("father")) {
                        pillBgColor = Color.parseColor("#E3F2FD");
                        pillTextColor = Color.parseColor("#1976D2");
                    } else if (rel.equals("mom") || rel.equals("mother")) {
                        pillBgColor = Color.parseColor("#FCE4EC");
                        pillTextColor = Color.parseColor("#C2185B");
                    } else if (rel.contains("spouse") || rel.contains("partner") || rel.equals("husband") || rel.equals("wife")) {
                        pillBgColor = Color.parseColor("#E8F5E9");
                        pillTextColor = Color.parseColor("#388E3C");
                    } else if (rel.equals("brother") || rel.equals("sister")) {
                        pillBgColor = Color.parseColor("#FFF3E0");
                        pillTextColor = Color.parseColor("#F57C00");
                    } else if (rel.contains("child")) {
                        pillBgColor = Color.parseColor("#F3E5F5");
                        pillTextColor = Color.parseColor("#8E24AA");
                    }
                } else {
                    iconRes = ("wear".equals(type)) ? R.drawable.ic_device_wear : (("car".equals(type)) ? R.drawable.ic_device_car : R.drawable.ic_device_mobile);
                    pillLabel = ("wear".equals(type)) ? "Watch" : (("car".equals(type)) ? "Car" : "Phone");
                }

                String timePart = formatLastSeen(user.lastUpdated);
                boolean isLive = "Live".equals(timePart);

                itemBinding.imgDeviceIcon.setImageResource(iconRes);
                itemBinding.imgDeviceIcon.setImageTintList(android.content.res.ColorStateList.valueOf(pillTextColor));
                itemBinding.tvDeviceType.setText(pillLabel);
                itemBinding.tvDeviceType.setTextColor(pillTextColor);
                itemBinding.tvDeviceType.setVisibility(View.VISIBLE);
                itemBinding.deviceStatusContainer.setBackgroundTintList(android.content.res.ColorStateList.valueOf(pillBgColor));
                itemBinding.deviceStatusContainer.setVisibility(View.VISIBLE);

                itemBinding.lastSeen.setText(timePart);
                itemBinding.lastSeen.setTextColor(isLive ? Color.parseColor("#1CA960") : Color.parseColor("#7F8C8D"));
                itemBinding.lastSeen.setVisibility(View.VISIBLE); // Ensure visibility after global reset
                
                if (user.city != null && !user.city.isEmpty()) {
                    itemBinding.location.setText(" - " + user.city);
                    itemBinding.location.setVisibility(View.VISIBLE);
                } else {
                    itemBinding.location.setVisibility(View.GONE);
                }

                if (user.profilePic != null && !user.profilePic.isEmpty()) {
                    com.bumptech.glide.Glide.with(itemView.getContext())
                            .load(user.profilePic)
                            .circleCrop()
                            .placeholder(R.drawable.user)
                            .into(itemBinding.imgProfile);
                } else {
                    itemBinding.imgProfile.setImageResource(R.drawable.user);
                }

                itemBinding.deleteContact.setVisibility(currentMode == Mode.DELETE ? View.VISIBLE : View.GONE);
                itemBinding.deleteContact.setOnClickListener(view -> showDeleteDialog(user));

                itemBinding.openMapClick.setOnClickListener(view -> handleMapClick(user));

                // Route History Button
                itemBinding.openRoute.setOnClickListener(v -> {
                    searchUserPrivacy(user.userId, user.name, "goHistory");
                });

                // Activity Logs Button (Renamed from openRoute in previous mode)
                itemBinding.openAlert.setVisibility(currentMode == Mode.ALERT ? View.VISIBLE : View.GONE);
                itemBinding.openAlert.setOnClickListener(v -> {
                    searchUserPrivacy(user.userId, user.name, "goAlert");
                });
            }

            private void bindTemplate(Contact t) {
                float density = itemView.getContext().getResources().getDisplayMetrics().density;
                
                // Reset all template-specific views (relying on global reset from bind() as well)
                itemBinding.statusSeparator.setVisibility(View.GONE);
                itemBinding.deviceStatusContainer.setVisibility(View.GONE);
                itemBinding.location.setVisibility(View.GONE);
                itemBinding.tvRealName.setVisibility(View.GONE);

                // --- DESIGN FIX: Clear constraints for all templates to prevent text truncation ---
                itemBinding.namePhone.setMaxWidth(Integer.MAX_VALUE);
                itemBinding.namePhone.setSingleLine(false);
                itemBinding.namePhone.setEllipsize(null);

                if ("SECTION_HEADER".equals(t.userId)) {
                    itemBinding.namePhone.setText(t.name);
                    itemBinding.namePhone.setTextColor(Color.parseColor("#636E72"));
                    itemBinding.namePhone.setTextSize(14);
                    itemBinding.namePhone.setTypeface(androidx.core.content.res.ResourcesCompat.getFont(itemView.getContext(), R.font.poppins_medium));
                    
                    itemBinding.avatarFrame.setVisibility(View.GONE);
                    itemBinding.lastSeen.setVisibility(View.GONE);
                    itemBinding.statusLayout.setVisibility(View.GONE); // Hide the entire status row
                    itemBinding.openAlert.setVisibility(View.GONE);
                    
                    // CLEAN DESIGN: Remove card background and extra spacing for headers
                    itemBinding.getRoot().setCardElevation(0);
                    itemBinding.getRoot().setStrokeWidth(0);
                    itemBinding.getRoot().setCardBackgroundColor(Color.TRANSPARENT);
                    itemBinding.openMapClick.setBackgroundColor(Color.TRANSPARENT);
                    itemBinding.getRoot().setPadding(0, 0, 0, 0); 
                    
                    // Reduce margins for section headers to close the gap
                    if (itemBinding.getRoot().getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
                        ViewGroup.MarginLayoutParams mlp = (ViewGroup.MarginLayoutParams) itemBinding.getRoot().getLayoutParams();
                        mlp.setMargins((int)(12 * density), (int)(12 * density), (int)(12 * density), 0);
                        itemBinding.getRoot().setLayoutParams(mlp);
                    }

                    itemBinding.openMapClick.setClickable(false);
                    itemBinding.openMapClick.setFocusable(false);
                    itemBinding.openMapClick.setOnClickListener(null);
                    itemBinding.getRoot().setOnClickListener(null);
                    
                    itemBinding.namePhone.setMaxWidth(Integer.MAX_VALUE);
                    itemBinding.namePhone.setSingleLine(false);
                    itemBinding.namePhone.setEllipsize(null);
                    return;
                }

                if ("EMPTY_STATE".equals(t.userId) || "EMPTY_STATE_FOOTER".equals(t.userId)) {
                    itemBinding.namePhone.setText(t.name);
                    itemBinding.namePhone.setTextColor(Color.parseColor("#9E9E9E"));
                    itemBinding.namePhone.setGravity(android.view.Gravity.CENTER);
                    itemBinding.namePhone.setMaxWidth(Integer.MAX_VALUE);
                    itemBinding.namePhone.setSingleLine(false);
                    itemBinding.namePhone.setEllipsize(null);
                    itemBinding.namePhone.setMaxLines(3);
                    
                    itemBinding.avatarFrame.setVisibility(View.GONE);
                    itemBinding.statusLayout.setVisibility(View.VISIBLE); // Use for subtext
                    itemBinding.statusSeparator.setVisibility(View.GONE);
                    itemBinding.deviceStatusContainer.setVisibility(View.GONE);
                    itemBinding.lastSeen.setVisibility(View.VISIBLE);
                    itemBinding.lastSeen.setText("Tap '+' to add other connections");
                    itemBinding.lastSeen.setTextColor(Color.parseColor("#BDBDBD"));
                    itemBinding.lastSeen.setGravity(android.view.Gravity.CENTER);
                    itemBinding.openAlert.setVisibility(View.GONE);
                    itemBinding.actionLayout.setVisibility(View.GONE);
                    
                    itemBinding.getRoot().setCardBackgroundColor(Color.TRANSPARENT);
                    itemBinding.openMapClick.setBackgroundColor(Color.TRANSPARENT);
                    itemBinding.getRoot().setCardElevation(0);
                    itemBinding.getRoot().setStrokeWidth(0);
                    itemBinding.namePhone.setPadding(0, 32, 0, 0);
                    
                    // FORCE FULL WIDTH: Ensure the text container and its parent allow full screen width
                    if (itemBinding.namePhone.getParent() instanceof android.view.ViewGroup) {
                        android.view.ViewGroup textContainer = (android.view.ViewGroup) itemBinding.namePhone.getParent();
                        textContainer.getLayoutParams().width = android.view.ViewGroup.LayoutParams.MATCH_PARENT;
                        
                        if (textContainer.getParent() instanceof android.view.ViewGroup) {
                            android.view.ViewGroup mainContent = (android.view.ViewGroup) textContainer.getParent();
                            android.view.ViewGroup.LayoutParams mainLp = mainContent.getLayoutParams();
                            mainLp.width = android.view.ViewGroup.LayoutParams.MATCH_PARENT;
                            if (mainLp instanceof android.widget.RelativeLayout.LayoutParams) {
                                ((android.widget.RelativeLayout.LayoutParams) mainLp).addRule(android.widget.RelativeLayout.START_OF, 0);
                                ((android.widget.RelativeLayout.LayoutParams) mainLp).addRule(android.widget.RelativeLayout.END_OF, 0);
                            }
                            mainContent.setLayoutParams(mainLp);
                            mainContent.setPadding(0, 0, 0, 0);
                        }
                    }
                    return;
                }

                // Default Template UI (Add Zones, Back to Zones, Dads/Moms etc)
                itemBinding.namePhone.setText(t.name); // RESTORE: Ensure name is visible for templates
                itemBinding.avatarFrame.setVisibility(View.VISIBLE);
                itemBinding.getRoot().setCardBackgroundColor(Color.WHITE);
                itemBinding.openMapClick.setBackgroundColor(Color.WHITE);
                itemBinding.getRoot().setCardElevation(2 * density);
                itemBinding.namePhone.setTextSize(16f);
                itemBinding.namePhone.setTextColor(Color.parseColor("#1A1A1A"));
                itemBinding.namePhone.setGravity(android.view.Gravity.START | android.view.Gravity.CENTER_VERTICAL);
                itemBinding.namePhone.setPadding(0, 0, 0, 0);
                itemBinding.statusLayout.setVisibility(View.VISIBLE);
                itemBinding.lastSeen.setVisibility(View.VISIBLE);

                if ("ADD_ZONES_PROMPT".equals(t.userId)) {
                    itemBinding.namePhone.setText(t.name);
                    itemBinding.namePhone.setTextColor(Color.parseColor("#1CA960"));
                    itemBinding.imgProfile.setImageResource(R.drawable.alerts);
                    itemBinding.imgProfile.setImageTintList(android.content.res.ColorStateList.valueOf(Color.parseColor("#1CA960")));
                    itemBinding.avatarFrame.setCardBackgroundColor(Color.parseColor("#F1F8F6"));
                    itemBinding.lastSeen.setText("Tap '+' to add new safety zones");
                    itemBinding.openAlert.setVisibility(View.VISIBLE);
                    itemBinding.openAlert.setImageResource(android.R.drawable.ic_input_add);

                    ViewGroup.LayoutParams params = itemBinding.avatarFrame.getLayoutParams();
                    params.width = (int) (42 * density);
                    params.height = (int) (42 * density);
                    itemBinding.avatarFrame.setLayoutParams(params);
                    itemBinding.avatarFrame.setRadius(21 * density);
                    itemBinding.imgProfile.setPadding((int) (10 * density), (int) (10 * density), (int) (10 * density), (int) (10 * density));

                    itemBinding.openMapClick.setOnClickListener(v -> {
                        if (getActivity() instanceof HomeActivity) {
                            HomeActivity home = (HomeActivity) getActivity();
                            home.updateBottomNavSelection(R.id.navigation_alerts);
                            home.replaceFragment(new AlertSettingFragment());
                        }
                    });
                } else if ("Zones".equals(t.relation) && "ZONE_BACK".equals(t.userId)) {
                    itemBinding.namePhone.setText(t.name);
                    itemBinding.namePhone.setTextColor(Color.parseColor("#1CA960"));
                    // REDUCED: Standard weight instead of bold, and smaller font
                    itemBinding.namePhone.setTypeface(androidx.core.content.res.ResourcesCompat.getFont(itemView.getContext(), R.font.poppins_medium));
                    itemBinding.namePhone.setTextSize(14f); 
                    
                    itemBinding.imgProfile.setImageResource(R.drawable.ic_back_arrow);
                    itemBinding.imgProfile.setImageTintList(android.content.res.ColorStateList.valueOf(Color.parseColor("#1CA960")));
                    itemBinding.avatarFrame.setCardBackgroundColor(Color.parseColor("#F1F8F6"));
                    
                    itemBinding.statusLayout.setVisibility(View.GONE);
                    itemBinding.lastSeen.setVisibility(View.GONE);
                    itemBinding.openAlert.setVisibility(View.GONE);

                    // REDUCE BOX SIZE: Even more compact padding for the header
                    if (itemBinding.openMapClick.getChildCount() > 0 && itemBinding.openMapClick.getChildAt(0) instanceof ViewGroup) {
                        ViewGroup content = (ViewGroup) itemBinding.openMapClick.getChildAt(0);
                        content.setPadding((int)(16 * density), (int)(8 * density), (int)(16 * density), (int)(8 * density));
                    }

                    // Small Back Icon
                    ViewGroup.LayoutParams params = itemBinding.avatarFrame.getLayoutParams();
                    params.width = (int) (22 * density);
                    params.height = (int) (22 * density);
                    itemBinding.avatarFrame.setLayoutParams(params);
                    itemBinding.avatarFrame.setRadius(11 * density);
                    itemBinding.imgProfile.setPadding((int) (4 * density), (int) (4 * density), (int) (4 * density), (int) (4 * density));
                    
                    itemBinding.openMapClick.setOnClickListener(v -> {
                        currentSelectedZoneName = null;
                        filter(binding.searchView.getQuery().toString());
                    });
                } else {
                    // Other standard templates (Mom, Dad etc)
                    itemBinding.imgProfile.setImageResource(R.drawable.baseline_person_24);
                    itemBinding.imgProfile.setImageTintList(android.content.res.ColorStateList.valueOf(Color.parseColor("#1CA960")));
                    itemBinding.avatarFrame.setCardBackgroundColor(Color.parseColor("#F1F8F6"));
                    itemBinding.imgProfile.setPadding(14, 14, 14, 14);
                    itemBinding.openAlert.setVisibility(View.VISIBLE);
                    itemBinding.openAlert.setImageResource(android.R.drawable.ic_input_add);
                    
                    itemBinding.statusLayout.setVisibility(View.VISIBLE);
                    itemBinding.lastSeen.setVisibility(View.VISIBLE);
                    itemBinding.lastSeen.setText("Tap to connect");
                    itemBinding.lastSeen.setTextColor(Color.parseColor("#7F8C8D"));
                    
                    if ("Others".equalsIgnoreCase(t.relation)) {
                        itemBinding.imgProfile.setImageResource(android.R.drawable.ic_input_add);
                    }

                    itemBinding.openMapClick.setOnClickListener(v -> {
                        if ("Others".equalsIgnoreCase(t.relation) && getActivity() instanceof HomeActivity && !((HomeActivity) getActivity()).isPremiumUser()) {
                            new MaterialAlertDialogBuilder(requireContext(), R.style.CustomMaterialAlertDialog)
                                .setTitle("Custom Family Roles")
                                .setMessage("Adding custom family members like 'Uncle' or 'Cousin' is a Premium feature.")
                                .setPositiveButton("Upgrade Now", (dialog, which) -> {
                                    ((HomeActivity) getActivity()).replaceFragment(new PremiumFragment());
                                })
                                .setNegativeButton("Later", null)
                                .show();
                        } else {
                            contactHelper.showAddContactDialog("Family", t.relation);
                        }
                    });
                }
            }

            private void bindZone(Contact z) {
                itemBinding.getRoot().setCardBackgroundColor(Color.WHITE);
                itemBinding.openMapClick.setBackgroundColor(Color.WHITE);
                itemBinding.statusLayout.setVisibility(View.VISIBLE); // FIX: Ensure the row containing the location is visible
                itemBinding.namePhone.setText(z.name);
                itemBinding.tvRealName.setVisibility(View.GONE);
                itemBinding.deletedBadge.setVisibility(View.GONE);

                // Professional Icon Logic matching Alert Manager
                String name = z.name.toLowerCase().trim();
                if (name.contains("home")) {
                    itemBinding.imgProfile.setImageResource(R.drawable.baseline_add_home_24);
                    itemBinding.imgProfile.setImageTintList(android.content.res.ColorStateList.valueOf(Color.parseColor("#E91E63")));
                    itemBinding.avatarFrame.setCardBackgroundColor(Color.parseColor("#FCE4EC"));
                } else if (name.contains("office") || name.contains("work")) {
                    itemBinding.imgProfile.setImageResource(R.drawable.baseline_work_24);
                    itemBinding.imgProfile.setImageTintList(android.content.res.ColorStateList.valueOf(Color.parseColor("#1976D2")));
                    itemBinding.avatarFrame.setCardBackgroundColor(Color.parseColor("#E3F2FD"));
                } else if (name.contains("school") || name.contains("college") || name.contains("university")) {
                    itemBinding.imgProfile.setImageResource(R.drawable.baseline_school_24);
                    itemBinding.imgProfile.setImageTintList(android.content.res.ColorStateList.valueOf(Color.parseColor("#263238")));
                    itemBinding.avatarFrame.setCardBackgroundColor(Color.parseColor("#ECEFF1"));
                } else if (name.contains("gym") || name.contains("fitness") || name.contains("workout")) {
                    itemBinding.imgProfile.setImageResource(R.drawable.outline_fitness_center_24);
                    itemBinding.imgProfile.setImageTintList(android.content.res.ColorStateList.valueOf(Color.parseColor("#AD5473")));
                    itemBinding.avatarFrame.setCardBackgroundColor(Color.parseColor("#F8E8EC"));
                } else if (name.contains("bar") || name.contains("club") || name.contains("pub") || name.contains("drink")) {
                    itemBinding.imgProfile.setImageResource(R.drawable.baseline_wine_bar_24);
                    itemBinding.imgProfile.setImageTintList(android.content.res.ColorStateList.valueOf(Color.parseColor("#FF9800")));
                    itemBinding.avatarFrame.setCardBackgroundColor(Color.parseColor("#FFF3E0"));
                } else {
                    itemBinding.imgProfile.setImageResource(R.drawable.outline_globe_location_pin_24);
                    itemBinding.imgProfile.setImageTintList(android.content.res.ColorStateList.valueOf(Color.parseColor("#1CA960")));
                    itemBinding.avatarFrame.setCardBackgroundColor(Color.parseColor("#F1F8F6"));
                }
                
                // REDUCE SIZE for Zone Icons (42dp)
                float density = itemView.getContext().getResources().getDisplayMetrics().density;
                ViewGroup.LayoutParams params = itemBinding.avatarFrame.getLayoutParams();
                params.width = (int) (42 * density);
                params.height = (int) (42 * density);
                itemBinding.avatarFrame.setLayoutParams(params);
                itemBinding.avatarFrame.setRadius(21 * density);
                itemBinding.imgProfile.setPadding((int) (10 * density), (int) (10 * density), (int) (10 * density), (int) (10 * density));

                // CLEAN DESIGN: Removed "Safety Zone" pill and radius info per request
                itemBinding.deviceStatusContainer.setVisibility(View.GONE);
                itemBinding.statusSeparator.setVisibility(View.GONE);

                if (z.lat != 0 && z.lng != 0) {
                    itemBinding.lastSeen.setVisibility(View.VISIBLE);
                    LocationUtils.getCityFromCoords(itemView.getContext(), z.lat, z.lng, city -> {
                        itemBinding.lastSeen.setText(city);
                        itemBinding.lastSeen.setTextColor(Color.parseColor("#7F8C8D"));
                    });
                } else {
                    itemBinding.lastSeen.setVisibility(View.GONE);
                }

                itemBinding.location.setVisibility(View.GONE);
                itemBinding.openRoute.setVisibility(View.GONE);
                itemBinding.deleteContact.setVisibility(View.GONE);

                // Badge for unread alerts in this zone
                if (z.unreadCount > 0) {
                    itemBinding.openAlert.setImageResource(R.drawable.ic_search_custom); // Use a badge-like icon or just show count
                    itemBinding.openAlert.setVisibility(View.VISIBLE);
                    itemBinding.openAlert.setImageTintList(android.content.res.ColorStateList.valueOf(Color.RED));
                } else {
                    itemBinding.openAlert.setVisibility(View.GONE);
                }

                itemBinding.openMapClick.setOnClickListener(v -> {
                    currentSelectedZoneName = z.name;
                    filter(binding.searchView.getQuery().toString());
                });
            }
        }
    }

    private void showDeleteDialog(Contact user) {
        new MaterialAlertDialogBuilder(requireContext(), R.style.CustomMaterialAlertDialog)
                .setTitle("Delete Connection")
                .setMessage("Are you sure you want to remove " + user.name + " from all categories?")
                .setPositiveButton("Delete", (dialog, which) -> deleteContactLocally(user.userId))
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void handleMapClick(Contact user) {
        if (currentMode == Mode.NORMAL || currentMode == Mode.DELETE) {
            if (getActivity() instanceof HomeActivity) {
                HomeActivity home = (HomeActivity) getActivity();
                SearchHelper.pendingSearchPhone = user.userId;
                home.replaceFragment(new MapFragment());
            }
        } else if (currentMode == Mode.HISTORY) {
            searchUserPrivacy(user.userId, user.name, "goHistory");
        } else if (currentMode == Mode.ALERT) {
            searchUserPrivacy(user.userId, user.name, "goAlert");
        }
    }

    private void deleteContactLocally(String userId) {
        Set<String> savedSet = localPrefs.getStringSet("list", new HashSet<>());
        Set<String> newSet = new HashSet<>();

        for (String entry : savedSet) {
            if (!entry.startsWith(userId + "|")) {
                newSet.add(entry);
            }
        }
        localPrefs.edit().putStringSet("list", newSet).apply();
        friendsRef.child(myId).child(userId).removeValue();
        // alertRef.child(userId).removeValue();
        new Thread(() -> {
            AppDatabase.getInstance(getContext())
                    .notificationDao()
                    .deleteNotificationsByUserId(userId);
        }).start();
        Toast.makeText(getContext(), "Contact removed", Toast.LENGTH_SHORT).show();

        loadLocalContacts();
    }

    private void searchUserPrivacy(String input, String name, String where) {
        if (input.equals(myId)) {
            if (where.equals("goAlert")) goAlert(myId, name);
            else goHistory(myId, name);
            return;
        }
        if (getActivity() instanceof HomeActivity) ((HomeActivity) getActivity()).setGlobalLoading(true);
        profilesRef.child(input).get().addOnCompleteListener(task -> {
            if (task.isSuccessful() && task.getResult() != null && task.getResult().exists()) {
                checkPrivacyAndGO(task.getResult(), name, where);
            } else {
                if (isAdded()) Toast.makeText(getContext(), "Account not found", Toast.LENGTH_SHORT).show();
                new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
                    if (getActivity() instanceof HomeActivity) ((HomeActivity) getActivity()).setGlobalLoading(false);
                }, 2000);
            }
        });
    }

    private void checkPrivacyAndGO(DataSnapshot userSnapshot, String name, String where) {
        String targetId = userSnapshot.getKey();
        if (targetId == null) return;
        
        if (getActivity() instanceof HomeActivity) ((HomeActivity) getActivity()).setGlobalLoading(true);

        DatabaseReference hpRef = FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL)
                .getReference("history_privacy").child(targetId).child(myId);

        // PATIENT PRIVACY CHECK: Give it 3 seconds to sync from server before failing.
        // This solves the "first time Restricted, second time works" bug.
        ValueEventListener patientListener = new ValueEventListener() {
            private boolean finished = false;
            private final Handler timeoutHandler = new Handler(Looper.getMainLooper());
            private final Runnable timeoutRunnable = () -> finish(false);

            { timeoutHandler.postDelayed(timeoutRunnable, 3000); }

            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                if (Boolean.TRUE.equals(snapshot.getValue(Boolean.class))) {
                    finish(true);
                } else {
                    // Node is false or doesn't exist -> Fail immediately
                    finish(false);
                }
            }

            @Override public void onCancelled(@NonNull DatabaseError error) { finish(false); }

            private void finish(boolean success) {
                if (finished) return;
                finished = true;
                timeoutHandler.removeCallbacks(timeoutRunnable);
                hpRef.removeEventListener(this);

                if (isAdded()) {
                    if (success) {
                        if (getActivity() instanceof HomeActivity) ((HomeActivity) getActivity()).setGlobalLoading(false);
                        if (where.equals("goAlert")) goAlert(targetId, name);
                        else goHistory(targetId, name);
                    } else {
                        Toast.makeText(getContext(), "Privacy Restricted", Toast.LENGTH_LONG).show();
                        // Delay hiding loader longer to ensure user sees the toast
                        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
                            if (getActivity() instanceof HomeActivity) ((HomeActivity) getActivity()).setGlobalLoading(false);
                        }, 3000);
                    }
                }
            }
        };
        hpRef.addValueEventListener(patientListener);
    }

    private void goAlert(String userId, String name) {
        Fragment alertFrag = AlertsFragment.newInstance(userId, name);
        getParentFragmentManager().beginTransaction()
                .replace(R.id.fragment_container, alertFrag)
                .addToBackStack(null)
                .commit();
    }

    private void goHistory(String userId, String name) {
        UserHistoryFragment fragment = new UserHistoryFragment();
        Bundle bundle = new Bundle();
        bundle.putString("TARGET_ID", userId);
        bundle.putString("TARGET_NAME", name);
        fragment.setArguments(bundle);
        getParentFragmentManager().beginTransaction()
                .replace(R.id.fragment_container, fragment)
                .addToBackStack(null)
                .commit();
    }

    private String formatLastSeen(Long time) {
        if (time == null || time == 0L) return "Offline";
        long diff = System.currentTimeMillis() - time;
        long seconds = diff / 1000;

        if (seconds < 600) return "Live";

        long minutes = seconds / 60;
        if (minutes < 60) {
            return "Offline";
        }

        long hours = minutes / 60;
        if (hours < 24) {
            return "Offline";
        }

        long days = hours / 24;
        return "Offline";
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        if (contactHelper != null) {
            contactHelper.stopFriendSync();
        }
        if (alertRef != null && globalAlertListener != null) {
            alertRef.child("global_settings").removeEventListener(globalAlertListener);
        }
        for (Map.Entry<String, ValueEventListener> entry : contactListeners.entrySet()) {
            profilesRef.child(entry.getKey()).removeEventListener(entry.getValue());
        }
        contactListeners.clear();
        notifyHandler.removeCallbacks(notifyRunnable);
        binding = null;
    }
}
