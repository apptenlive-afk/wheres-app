package com.plestar.wheresapp;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.plestar.wheresapp.databinding.FragmentUserEventsBinding;

import java.util.ArrayList;

public class UserEventsFragment extends Fragment {

    private FragmentUserEventsBinding binding;
    private UserHistoryFragment.SharedHistoryViewModel sharedViewModel;
    private NotificationViewModel notificationViewModel;
    private AlertManagerAdapter adapter;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        binding = FragmentUserEventsBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        
        sharedViewModel = new ViewModelProvider(requireActivity()).get(UserHistoryFragment.SharedHistoryViewModel.class);
        notificationViewModel = new ViewModelProvider(this).get(NotificationViewModel.class);

        setupRecyclerView();
        setupObservers();
    }

    private void setupRecyclerView() {
        adapter = new AlertManagerAdapter(new ArrayList<>());
        binding.rvEvents.setLayoutManager(new LinearLayoutManager(getContext()));
        binding.rvEvents.setAdapter(adapter);
    }

    private void setupObservers() {
        sharedViewModel.getSelectedUserId().observe(getViewLifecycleOwner(), userId -> {
            if (userId != null) {
                loadEvents(userId);
            }
        });
    }

    private void loadEvents(String userId) {
        notificationViewModel.getAllAlertsByUserId(userId).observe(getViewLifecycleOwner(), alerts -> {
            if (alerts != null) {
                adapter.updateList(alerts);
                binding.emptyLayout.setVisibility(alerts.isEmpty() ? View.VISIBLE : View.GONE);
            }
        });
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }
}
