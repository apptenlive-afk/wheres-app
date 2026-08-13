package com.plestar.wheresapp;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.viewpager2.widget.ViewPager2;

import com.google.android.material.tabs.TabLayoutMediator;
import com.plestar.wheresapp.databinding.FragmentAlertsBinding;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class AlertsFragment extends Fragment {
    private FragmentAlertsBinding binding;
    private String myId;
    // private List<UserHistoryFragment.ContactModel> allContacts = new ArrayList<>();
    // private UserHistoryFragment.ContactModel currentSelectedUser;

    public static AlertsFragment newInstance(String id, String name) {
        AlertsFragment fragment = new AlertsFragment();
        Bundle args = new Bundle();
        args.putString("id", id);
        args.putString("name", name);
        fragment.setArguments(args);
        return fragment;
    }

    private final ActivityResultLauncher<String> requestPermissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), isGranted -> {
                if (!isGranted) {
                    Context context = getContext();
                    if (context != null && isAdded()) {
                        Toast.makeText(context, "Notification permission is required for alerts", Toast.LENGTH_LONG).show();
                    }
                }
            });

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        binding = FragmentAlertsBinding.inflate(inflater, container, false);
        myId = requireActivity().getSharedPreferences("app", Context.MODE_PRIVATE).getString("user_id", "");
        checkNotificationPermission();
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        AlertsPagerAdapter adapter = new AlertsPagerAdapter(this, getArguments());
        binding.viewPager.setAdapter(adapter);

        new TabLayoutMediator(binding.tabLayout, binding.viewPager, (tab, position) -> {
            if (position == 0) {
                tab.setText("Configure");
            } else {
                tab.setText("Active Alerts");
            }
        }).attach();

        // loadContactsAndPopulateSpinner();
        
        // Hide user selection - we are using Global Alert Settings now
        binding.tilUserSpinner.setVisibility(View.GONE);

        binding.viewPager.registerOnPageChangeCallback(new ViewPager2.OnPageChangeCallback() {
            @Override
            public void onPageSelected(int position) {
                // Keep it hidden on both tabs as requested
                binding.tilUserSpinner.setVisibility(View.GONE);
                // updateChildFragments();
            }
        });
    }

    /*
    private void loadContactsAndPopulateSpinner() {
        allContacts.clear();
        allContacts.add(new UserHistoryFragment.ContactModel(myId, "You"));

        SharedPreferences localPrefs = requireActivity().getSharedPreferences("local_contacts", Context.MODE_PRIVATE);
        Set<String> savedSet = localPrefs.getStringSet("list", new HashSet<>());

        for (String entry : savedSet) {
            String[] parts = entry.split("\\|");
            if (parts.length >= 3) {
                String id = parts[0];
                String name = parts[2];
                String relation = (parts.length > 5) ? parts[5] : "";
                
                String displayName = name;
                if (!relation.isEmpty() && !relation.equalsIgnoreCase("Other") && !relation.equalsIgnoreCase("Friend")) {
                    displayName = relation + " (" + name + ")";
                }

                if (!id.equals(myId)) {
                    allContacts.add(new UserHistoryFragment.ContactModel(id, displayName));
                }
            }
        }

        List<String> displayNames = new ArrayList<>();
        int targetPos = 0;
        String passedId = getArguments() != null ? getArguments().getString("id") : null;

        for (int i = 0; i < allContacts.size(); i++) {
            UserHistoryFragment.ContactModel contact = allContacts.get(i);
            String displayName = contact.name;
            if (displayName == null || displayName.isEmpty() || displayName.equalsIgnoreCase("null")) {
                displayName = "Unknown User";
            }
            displayNames.add(displayName);
            if (passedId != null && passedId.equals(contact.id)) {
                targetPos = i;
            }
        }

        ArrayAdapter<String> spinnerAdapter = new ArrayAdapter<>(requireContext(), android.R.layout.simple_list_item_1, displayNames);
        binding.userSpinnerMain.setAdapter(spinnerAdapter);

        if (!allContacts.isEmpty()) {
            currentSelectedUser = allContacts.get(targetPos);
            binding.userSpinnerMain.setText(currentSelectedUser.name, false);
            updateChildFragments();
        }

        binding.userSpinnerMain.setOnItemClickListener((parent, v, position, id) -> {
            currentSelectedUser = allContacts.get(position);
            updateChildFragments();
        });
    }

    private void updateChildFragments() {
        if (currentSelectedUser == null) return;
        
        Fragment currentFragment = getChildFragmentManager().findFragmentByTag("f" + binding.viewPager.getCurrentItem());
        if (currentFragment instanceof AlertSettingFragment) {
            ((AlertSettingFragment) currentFragment).updateTargetUser(currentSelectedUser.id, currentSelectedUser.name);
        } else if (currentFragment instanceof ActiveAlertsFragment) {
            ((ActiveAlertsFragment) currentFragment).updateTargetUser(currentSelectedUser.id);
        }
    }
    */

    private void checkNotificationPermission() {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(requireContext(),
                    android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                requestPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS);
            }
        }
    }

    /*
    public UserHistoryFragment.ContactModel getSelectedUser() {
        return currentSelectedUser;
    }
    */

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }
}
