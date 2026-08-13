package com.plestar.wheresapp;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;
import androidx.viewpager2.adapter.FragmentStateAdapter;

import com.google.android.material.datepicker.CalendarConstraints;
import com.google.android.material.datepicker.CompositeDateValidator;
import com.google.android.material.datepicker.DateValidatorPointBackward;
import com.google.android.material.datepicker.DateValidatorPointForward;
import com.google.android.material.datepicker.MaterialDatePicker;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.tabs.TabLayoutMediator;
import com.plestar.wheresapp.databinding.FragmentUserHistoryBinding;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public class UserHistoryFragment extends Fragment {
    private FragmentUserHistoryBinding binding;
    private Boolean isPremiumUser = false;
    private BillingManager billingManager;
    private SharedHistoryViewModel sharedViewModel;
    private List<ContactModel> allContacts = new ArrayList<>();
    private String myId;
    private SimpleDateFormat dateFormat = new SimpleDateFormat("dd MMM yyyy", Locale.getDefault());
    private TutorialHelper tutorialHelper;

    public static class ContactModel {
        public String id, name;
        public ContactModel(String id, String name) { this.id = id; this.name = name; }
    }

    public static class SharedHistoryViewModel extends ViewModel {
        private final MutableLiveData<String> selectedUserId = new MutableLiveData<>();
        private final MutableLiveData<Long> selectedDate = new MutableLiveData<>(System.currentTimeMillis());
        private final java.util.Map<String, String> addressCache = new java.util.HashMap<>();

        public void selectUser(String userId) {
            if (userId != null && !userId.equals(selectedUserId.getValue())) {
                selectedUserId.setValue(userId);
            }
        }
        public LiveData<String> getSelectedUserId() { return selectedUserId; }

        public void selectDate(long timestamp) { selectedDate.setValue(timestamp); }
        public LiveData<Long> getSelectedDate() { return selectedDate; }

        public java.util.Map<String, String> getAddressCache() { return addressCache; }

        private final MutableLiveData<Boolean> mainTourFinished = new MutableLiveData<>(false);
        public void notifyMainTourFinished() { mainTourFinished.setValue(true); }
        public LiveData<Boolean> getMainTourFinished() { return mainTourFinished; }
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        binding = FragmentUserHistoryBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        
        myId = requireActivity().getSharedPreferences("app", Context.MODE_PRIVATE).getString("user_id", "");
        sharedViewModel = new ViewModelProvider(requireActivity()).get(SharedHistoryViewModel.class);

        // Handle incoming user from Activity List
        if (getArguments() != null && getArguments().containsKey("TARGET_ID")) {
            sharedViewModel.selectUser(getArguments().getString("TARGET_ID"));
        }

        loadContactsFromPrefs();

        if (getActivity() instanceof HomeActivity) {
            isPremiumUser = ((HomeActivity) getActivity()).isPremiumUser();
        }

        // --- GATING LOGIC ---
        binding.headerConfig.setVisibility(View.VISIBLE);
        binding.tabLayout.setVisibility(View.VISIBLE);

        binding.btnBack.setOnClickListener(v -> {
            if (isAdded()) {
                requireActivity().getOnBackPressedDispatcher().onBackPressed();
            }
        });

        checkHistoryTutorial();
        checkTrackingStatus();

        sharedViewModel.getSelectedDate().observe(getViewLifecycleOwner(), timestamp -> {
            if (timestamp != null) {
                binding.tvSelectedDate.setText(dateFormat.format(timestamp));
            }
        });

        sharedViewModel.getSelectedUserId().observe(getViewLifecycleOwner(), userId -> {
            if (userId == null) {
                if (myId != null && !myId.isEmpty()) {
                    sharedViewModel.selectUser(myId);
                }
                return;
            }

            boolean userExists = false;
            for (ContactModel c : allContacts) {
                if (c.id.equals(userId)) {
                    binding.tvSelectedUserName.setText(c.name);
                    userExists = true;
                    break;
                }
            }

            if (!userExists) {
                String targetName = getArguments() != null ? getArguments().getString("TARGET_NAME", "") : "";
                if (!targetName.isEmpty()) {
                    binding.tvSelectedUserName.setText(targetName);
                } else {
                    binding.tvSelectedUserName.setText("User");
                }
            }
        });

        if (sharedViewModel.getSelectedUserId().getValue() == null && myId != null) {
            sharedViewModel.selectUser(myId);
        }

        View.OnClickListener dateClickListener = v -> {
            if (getActivity() instanceof HomeActivity) {
                HomeActivity activity = (HomeActivity) getActivity();
                this.isPremiumUser = activity.isPremiumUser();
            }
            showDatePicker();
        };
        binding.btnDatePicker.setOnClickListener(dateClickListener);
        binding.datepickerConfig.setOnClickListener(dateClickListener);

        setupViewPager();
    }

    private void checkTrackingStatus() {
        boolean isTrackingEnabled = requireActivity().getSharedPreferences("app", Context.MODE_PRIVATE)
                .getBoolean("tracking_enabled_cache", true);
        if (!isTrackingEnabled) {
            Toast.makeText(getContext(), "Location tracking is currently OFF. No new history data is being recorded.", Toast.LENGTH_LONG).show();
        }
    }

    private void checkHistoryTutorial() {
        tutorialHelper = new TutorialHelper(requireActivity());
        
        // --- DIFFERENTIATED TUTORIALS FOR FREE VS PREMIUM ---
        if (isPremiumUser) {
            if (tutorialHelper.isTutorialDone("history_premium_v6_done")) return;
            showUserSwitchStep();
        } else {
            if (tutorialHelper.isTutorialDone("history_free_v6_done")) return;
            showEventsTimelineStep();
        }
    }

    private void showUserSwitchStep() {
        tutorialHelper.showStep(binding.tvSelectedUserName, "Contact History",
                "You are viewing movement logs and events for this connection.",
                false, new TutorialHelper.TutorialCallback() {
                    @Override public void onNextStep() { 
                        // FIX: If on Events tab (0), date picker is hidden. Skip calendar step.
                        if (binding.viewPager.getCurrentItem() != 0) {
                            showCalendarTutorial(); 
                        } else {
                            showThreeTabsStep();
                        }
                    }
                    @Override public void onTutorialFinished() {}
                    @Override public void onSkip() { tutorialHelper.markTutorialDone("history_premium_v6_done"); }
                });
    }

    private void showCalendarTutorial() {
        tutorialHelper.showStep(binding.btnDatePicker, "Travel Through Time",
                "Looking for a specific day? Premium users can pick any date from the last 30 days to view past movements instantly.",
                false, new TutorialHelper.TutorialCallback() {
                    @Override public void onNextStep() { showThreeTabsStep(); }
                    @Override public void onTutorialFinished() {}
                    @Override public void onSkip() { tutorialHelper.markTutorialDone("history_premium_v6_done"); }
                });
    }

    private void showThreeTabsStep() {
        tutorialHelper.showStep(binding.tabLayout, "Unified Dashboard",
                "Switch between Map Routes, Time breakdown, and a clean chronological list of safety Events all in one place.",
                true, new TutorialHelper.TutorialCallback() {
                    @Override public void onNextStep() {}
                    @Override public void onTutorialFinished() {
                        tutorialHelper.markTutorialDone("history_premium_v6_done");
                        sharedViewModel.notifyMainTourFinished();
                    }
                    @Override public void onSkip() {
                        tutorialHelper.markTutorialDone("history_premium_v6_done");
                        sharedViewModel.notifyMainTourFinished();
                    }
                });
    }

    private void showEventsTimelineStep() {
        tutorialHelper.showStep(binding.viewPager, "Daily Safety Events",
                "View a chronological log of today's safety activities, such as arriving at zones or exceeding speed limits, for this connection.",
                true, new TutorialHelper.TutorialCallback() {
                    @Override public void onNextStep() {}
                    @Override public void onTutorialFinished() {
                        tutorialHelper.markTutorialDone("history_free_v6_done");
                        sharedViewModel.notifyMainTourFinished();
                    }
                    @Override public void onSkip() {
                        tutorialHelper.markTutorialDone("history_free_v6_done");
                        sharedViewModel.notifyMainTourFinished();
                    }
                });
    }

    private void ensureBillingManager(Runnable onReady) {
        if (getActivity() instanceof HomeActivity) {
            HomeActivity activity = (HomeActivity) getActivity();
            this.billingManager = activity.getBillingManager();
            this.isPremiumUser = activity.isPremiumUser();
            if (this.billingManager != null && onReady != null) onReady.run();
        }
    }

    private void showDatePicker() {
        if (!isPremiumUser) {
            new MaterialAlertDialogBuilder(requireContext(), R.style.CustomMaterialAlertDialog)
                    .setTitle("Premium Feature")
                    .setMessage("Viewing history beyond today is a premium feature. Please upgrade to access 30-day history.")
                    .setPositiveButton("Upgrade", (dialog, which) -> {
                        ensureBillingManager(() -> {
                            if (billingManager != null) {
                                billingManager.launchPurchaseFlow(getActivity());
                            }
                        });
                    })
                    .setNegativeButton("Maybe Later", null)
                    .show();
            return;
        }

        long now = System.currentTimeMillis();
        CalendarConstraints constraints = new CalendarConstraints.Builder()
                .setValidator(CompositeDateValidator.allOf(Arrays.asList(
                        DateValidatorPointBackward.now(),
                        DateValidatorPointForward.from(now - (30L * 24 * 60 * 60 * 1000))
                )))
                .build();

        MaterialDatePicker<Long> picker = MaterialDatePicker.Builder.datePicker()
                .setTitleText("Select Date")
                .setSelection(sharedViewModel.getSelectedDate().getValue())
                .setCalendarConstraints(constraints)
                .setTheme(R.style.CustomMaterialCalendar)
                .build();

        picker.addOnPositiveButtonClickListener(selection -> {
            sharedViewModel.selectDate(selection);
        });
        picker.show(getChildFragmentManager(), "date_picker");
    }

    private void setupViewPager() {
        binding.viewPager.setUserInputEnabled(false); // Disable swiping to prevent map zoom conflicts
        binding.viewPager.setAdapter(new FragmentStateAdapter(this) {
            @NonNull @Override public Fragment createFragment(int position) {
                if (position == 0) return new UserEventsFragment();
                if (position == 1) return new RouteTimelineFragment();
                return new RouteMapFragment();
            }
            @Override public int getItemCount() { return 3; }
        });

        new TabLayoutMediator(binding.tabLayout, binding.viewPager, (tab, position) -> {
            if (position == 0) tab.setText("Zone");
            else if (position == 1) tab.setText(isPremiumUser ? "Timeline" : "Timeline 🔒");
            else tab.setText(isPremiumUser ? "Map View" : "Map View 🔒");
        }).attach();

        binding.viewPager.registerOnPageChangeCallback(new androidx.viewpager2.widget.ViewPager2.OnPageChangeCallback() {
            @Override
            public void onPageSelected(int position) {
                if (!isPremiumUser && position != 0) {
                    binding.viewPager.post(() -> binding.viewPager.setCurrentItem(0, false));
                    showPremiumFeatureDialog(position == 1 ? "Timeline" : "Map View");
                    return;
                }

                if (position == 0) {
                    // Events tab: Hide date picker and filter "You"
                    binding.datepickerConfig.setVisibility(View.GONE);
                    refreshUserDropdown(true); // Filter out "You"
                } else {
                    // Timeline/Map: Show date picker and include "You"
                    binding.datepickerConfig.setVisibility(View.VISIBLE);
                    refreshUserDropdown(false); // Include "You"
                }
            }
        });
    }

    private void showPremiumFeatureDialog(String featureName) {
        if (!isAdded()) return;
        new MaterialAlertDialogBuilder(requireContext(), R.style.CustomMaterialAlertDialog)
                .setTitle("Premium Feature")
                .setMessage(featureName + " history is a Premium feature. Upgrade to unlock 30-day map routes and detailed movement timelines.")
                .setPositiveButton("Upgrade", (dialog, which) -> {
                    if (getActivity() instanceof HomeActivity) {
                        HomeActivity home = (HomeActivity) getActivity();
                        ensureBillingManager(() -> {
                            if (billingManager != null) {
                                billingManager.launchPurchaseFlow(getActivity());
                            } else {
                                home.replaceFragment(new PremiumFragment(), true);
                            }
                        });
                    }
                })
                .setNegativeButton("Maybe Later", null)
                .show();
    }

    @Override
    public void onResume() {
        super.onResume();
        if (getActivity() instanceof HomeActivity) {
            boolean currentPremium = ((HomeActivity) getActivity()).isPremiumUser();
            if (currentPremium != isPremiumUser) {
                isPremiumUser = currentPremium;
                if (binding != null && binding.tabLayout != null) {
                    com.google.android.material.tabs.TabLayout.Tab tab1 = binding.tabLayout.getTabAt(1);
                    if (tab1 != null) tab1.setText(isPremiumUser ? "Timeline" : "Timeline 🔒");
                    com.google.android.material.tabs.TabLayout.Tab tab2 = binding.tabLayout.getTabAt(2);
                    if (tab2 != null) tab2.setText(isPremiumUser ? "Map View" : "Map View 🔒");
                }
            }
        }
    }

    private void refreshUserDropdown(boolean excludeMe) {
        List<ContactModel> filteredList = new ArrayList<>();
        for (ContactModel contact : allContacts) {
            if (excludeMe && contact.id.equals(myId)) continue;
            filteredList.add(contact);
        }

        // Auto-switch if "You" was selected but is now excluded
        if (excludeMe && myId.equals(sharedViewModel.getSelectedUserId().getValue())) {
            if (!filteredList.isEmpty()) {
                sharedViewModel.selectUser(filteredList.get(0).id);
            }
        }
    }

    private void loadContactsFromPrefs() {
        allContacts.clear();
        LinkedHashMap<String, ContactModel> uniqueContacts = new LinkedHashMap<>();
        uniqueContacts.put(myId, new ContactModel(myId, "You"));

        SharedPreferences localPrefs = requireActivity().getSharedPreferences("local_contacts", Context.MODE_PRIVATE);
        Set<String> savedSet = localPrefs.getStringSet("list", new HashSet<>());

        for (String entry : savedSet) {
            String[] parts = entry.split("\\|");
            if (parts.length >= 3) {
                String id = parts[0];
                String name = parts[2];
                if (name == null || name.isEmpty() || name.equalsIgnoreCase("null")) {
                    name = "Deleted User";
                }
                if (!id.equals(myId)) {
                    uniqueContacts.put(id, new ContactModel(id, name));
                }
            }
        }

        allContacts.addAll(uniqueContacts.values());
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        if (tutorialHelper != null) tutorialHelper.hide();
        binding = null;
    }
}
