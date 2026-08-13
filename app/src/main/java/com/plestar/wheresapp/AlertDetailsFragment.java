package com.plestar.wheresapp;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.plestar.wheresapp.databinding.FragmentAlertDetailsBinding;

import java.util.ArrayList;
import java.util.List;

public class AlertDetailsFragment extends Fragment {
    private FragmentAlertDetailsBinding binding;
    private String contactName;
    private String UserId;
    private String Type;
    private AlertDetailsAdapter adapter;
    private List<AppNotification> alertList = new ArrayList<>();

    public static AlertDetailsFragment newInstance(String id, String type) {
        AlertDetailsFragment fragment = new AlertDetailsFragment();
        Bundle args = new Bundle();
        args.putString("id", id);
        args.putString("type", type);
        fragment.setArguments(args);
        return fragment;
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (getArguments() != null) {
            UserId = getArguments().getString("id");
            Type = getArguments().getString("type");
        }
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        binding = FragmentAlertDetailsBinding.inflate(inflater, container, false);

        String categoryName = Type != null ? Type.replace("_", " ") : "";
        binding.btnBack.setOnClickListener(v -> getParentFragmentManager().popBackStack());

        adapter = new AlertDetailsAdapter(getContext(), alertList);
        binding.detailsListView.setAdapter(adapter);
        NotificationDao dao = AppDatabase.getInstance(requireContext()).notificationDao();

        dao.getTitleByUserId(UserId).observe(getViewLifecycleOwner(), titles -> {
            if (titles != null && !titles.isEmpty()) {
                contactName = titles.get(0);
                binding.detailContactName.setText(contactName + " (" + categoryName + ")");
            }
        });

        dao.getNotificationsByUserIdAndType(UserId, Type).observe(getViewLifecycleOwner(), notifications -> {
            if (notifications != null) {
                adapter.updateData(notifications);
                binding.detailsListView.post(() -> binding.detailsListView.setSelection(adapter.getCount() - 1));
            }
        });

        new Thread(() -> {
            dao.markAlertsAsReadByUserIdAndType(UserId, Type);
        }).start();

        return binding.getRoot();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }
}
