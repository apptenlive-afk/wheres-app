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

import com.plestar.wheresapp.databinding.FragmentContactAlertsBinding;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class ContactAlertsFragment extends Fragment {
    private FragmentContactAlertsBinding binding;
    private AlertManagerAdapter activityAdapter;
    private ContactActivityAdapter contactAdapter;
    private NotificationViewModel viewModel;
    
    private enum Mode { CONTACTS_LIST, CONTACT_ACTIVITY }
    private Mode currentMode = Mode.CONTACTS_LIST;
    private String currentSelectedUserId = "";
    private String currentSelectedUserName = "";

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        binding = FragmentContactAlertsBinding.inflate(inflater, container, false);
        
        viewModel = new ViewModelProvider(this).get(NotificationViewModel.class);

        setupRecyclerViews();
        setupClickListeners();
        setupObservers();

        // Listen for contact list changes (Add/Delete)
        requireActivity().getSharedPreferences("local_contacts", Context.MODE_PRIVATE)
                .registerOnSharedPreferenceChangeListener(contactListListener);
        
        updateUIMode();

        return binding.getRoot();
    }

    private final SharedPreferences.OnSharedPreferenceChangeListener contactListListener = (prefs, key) -> {
        if ("list".equals(key) && isAdded()) {
            // Trigger a refresh of the list
            viewModel.getGroupedAlerts().getValue(); // This won't work, need to trigger the observer
            refreshContactList(viewModel.getGroupedAlerts().getValue());
        }
    };

    private void setupObservers() {
        // Observe grouped alerts for the unread counts
        viewModel.getGroupedAlerts().observe(getViewLifecycleOwner(), this::refreshContactList);
    }

    private void refreshContactList(List<NotificationGroup> alertGroups) {
        if (currentMode != Mode.CONTACTS_LIST) return;

        // 1. Get all active contacts from SharedPreferences
        List<NotificationGroup> allContacts = getActiveContactsFromPrefs();
        
        // 2. Merge with alertGroups to get unread counts
        java.util.Map<String, Integer> unreadMap = new java.util.HashMap<>();
        if (alertGroups != null) {
            for (NotificationGroup g : alertGroups) {
                if (g.userId != null) unreadMap.put(g.userId, g.unreadCount);
            }
        }
        
        for (NotificationGroup contact : allContacts) {
            Integer unread = unreadMap.get(contact.userId);
            if (unread != null) {
                contact.unreadCount = unread;
            }
        }
        
        contactAdapter.updateList(allContacts);
        binding.emptyStateLayout.setVisibility(allContacts.isEmpty() ? View.VISIBLE : View.GONE);
        if (allContacts.isEmpty()) {
            binding.noDataText.setText("No History Found");
            binding.noDataSubText.setText("Add family members to see their movement logs here.");
            binding.btnAddConnections.setVisibility(View.VISIBLE);
        }
    }

    private List<NotificationGroup> getActiveContactsFromPrefs() {
        SharedPreferences localPrefs = requireActivity().getSharedPreferences("local_contacts", Context.MODE_PRIVATE);
        Set<String> savedSet = localPrefs.getStringSet("list", new HashSet<>());
        List<NotificationGroup> contacts = new java.util.ArrayList<>();
        
        for (String entry : savedSet) {
            String[] parts = entry.split("\\|");
            if (parts.length >= 3) {
                String id = parts[0];
                String name = parts[2];
                // Create a placeholder NotificationGroup
                contacts.add(new NotificationGroup(id, name, "No logs recorded", 0));
            }
        }
        return contacts;
    }

    private void setupRecyclerViews() {
        activityAdapter = new AlertManagerAdapter(new ArrayList<>());
        contactAdapter = new ContactActivityAdapter(new ArrayList<>(), this::onContactClicked);
        
        binding.alertsRecyclerView.setLayoutManager(new LinearLayoutManager(getContext()));
        binding.alertsRecyclerView.setAdapter(contactAdapter);
    }

    private void setupClickListeners() {
        binding.btnBackIcon.setOnClickListener(v -> {
            currentMode = Mode.CONTACTS_LIST;
            updateUIMode();
        });

        binding.btnAddConnections.setOnClickListener(v -> {
            if (getActivity() instanceof HomeActivity) {
                ((HomeActivity) getActivity()).replaceFragment(ContactsFragment.newInstance(ContactsFragment.Mode.DELETE));
            }
        });

        binding.btnViewMapRoute.setOnClickListener(v -> {
            if (getActivity() instanceof HomeActivity) {
                UserHistoryFragment fragment = new UserHistoryFragment();
                Bundle bundle = new Bundle();
                bundle.putString("TARGET_ID", currentSelectedUserId);
                bundle.putString("TARGET_NAME", currentSelectedUserName);
                fragment.setArguments(bundle);
                getParentFragmentManager().beginTransaction()
                        .replace(R.id.fragment_container, fragment)
                        .addToBackStack(null)
                        .commit();
            }
        });
    }

    private void onContactClicked(String userId, String contactName) {
        if (getActivity() instanceof HomeActivity) {
            UserHistoryFragment fragment = new UserHistoryFragment();
            Bundle bundle = new Bundle();
            bundle.putString("TARGET_ID", userId);
            bundle.putString("TARGET_NAME", contactName);
            fragment.setArguments(bundle);
            
            ((HomeActivity) getActivity()).replaceFragment(fragment, true);
        }
    }

    private void loadUserActivity(String userId) {
        viewModel.getAllAlertsByUserId(userId).observe(getViewLifecycleOwner(), alerts -> {
            if (currentMode == Mode.CONTACT_ACTIVITY) {
                activityAdapter.updateList(alerts);
                binding.emptyStateLayout.setVisibility(alerts.isEmpty() ? View.VISIBLE : View.GONE);
                if (alerts.isEmpty()) {
                    binding.noDataText.setText("No recent history");
                    binding.noDataSubText.setText("There are no recorded alerts for " + currentSelectedUserName + " in the last 7 days.");
                    binding.btnAddConnections.setVisibility(View.GONE);
                }
            }
        });
    }

    private void updateUIMode() {
        if (binding == null) return;
        
        if (currentMode == Mode.CONTACTS_LIST) {
            // MATCH ZONES TAB: Hide the green header card entirely in list mode
            binding.headerCard.setVisibility(View.GONE);
            binding.tvTitle.setVisibility(View.GONE);
            binding.tvBreadcrumb.setVisibility(View.GONE);
            binding.btnBackIcon.setVisibility(View.GONE);
            
            binding.tvListHeader.setText("Recent Activity by Contact");
            binding.btnViewMapRoute.setVisibility(View.GONE);
            binding.alertsRecyclerView.setAdapter(contactAdapter);
        } else {
            // Show header only when viewing specific user history
            binding.headerCard.setVisibility(View.VISIBLE);
            binding.tvTitle.setVisibility(View.GONE);
            binding.tvBreadcrumb.setVisibility(View.VISIBLE);
            binding.tvBreadcrumb.setText("Activity / " + currentSelectedUserName);
            binding.btnBackIcon.setVisibility(View.VISIBLE);
            
            binding.tvListHeader.setText("Activity Logs");
            //binding.btnViewMapRoute.setVisibility(View.VISIBLE);
            binding.alertsRecyclerView.setAdapter(activityAdapter);
        }
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }
}