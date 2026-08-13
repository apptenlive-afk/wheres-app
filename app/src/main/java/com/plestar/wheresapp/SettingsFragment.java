package com.plestar.wheresapp;

import android.os.Bundle;

import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;

public class SettingsFragment extends Fragment {


    @Nullable
    @Override
    public View onCreateView(LayoutInflater inflater,
                             ViewGroup container,
                             Bundle savedInstanceState) {

        View view = inflater.inflate(R.layout.fragment_settings, container, false);

        initSettings(view);
        return view;
    }

    private void openFragment(Fragment fragment){

        requireActivity()
                .getSupportFragmentManager()
                .beginTransaction()
                .replace(R.id.fragment_container, fragment)
                .addToBackStack(null)
                .commit();
    }
    private void initSettings(View view) {
        // Profile Click
        view.findViewById(R.id.profile).setOnClickListener(v -> {
            openFragment(new ProfileFragment());
        });

        // Contacts Click
        view.findViewById(R.id.contacts).setOnClickListener(v -> {
            replaceFragment(ContactsFragment.newInstance(ContactsFragment.Mode.DELETE));
        });

        // Set Alerts Click
        view.findViewById(R.id.set_alerts).setOnClickListener(v -> {
            replaceFragment(ContactsFragment.newInstance(ContactsFragment.Mode.ALERT));
        });

        view.findViewById(R.id.Requests).setOnClickListener(v -> {
            openFragment(new NotificationsFragment());
        });
        view.findViewById(R.id.privacy).setOnClickListener(v -> {
            openFragment(new PrivacyFragment());
        });
        view.findViewById(R.id.get_alerts).setOnClickListener(v -> {
            openFragment(new AlertManagerFragment());
        });
    }
    private void replaceFragment(Fragment fragment) {
        requireActivity()
                .getSupportFragmentManager().beginTransaction()
                .replace(R.id.fragment_container, fragment)
                .commit();
    }
}