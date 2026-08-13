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
import androidx.lifecycle.LiveData;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.plestar.wheresapp.databinding.FragmentNotificationsBinding;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class NotificationsFragment extends Fragment {
    private static final String ARG_FILTER_TYPE = "filter_type";
    private String filterType = null;
    private FragmentNotificationsBinding binding;
    private NotificationDao notificationDao;
    private NotificationAdapter adapter;
    private String myId;
    private final Set<Integer> unreadIdsAtStart = new HashSet<>();
    private boolean isFirstLoad = true;
    private static final java.util.concurrent.ExecutorService dbExecutor =
            java.util.concurrent.Executors.newSingleThreadExecutor();

    public static NotificationsFragment newInstance(String type) {
        NotificationsFragment fragment = new NotificationsFragment();
        Bundle args = new Bundle();
        args.putString(ARG_FILTER_TYPE, type);
        fragment.setArguments(args);
        return fragment;
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (getArguments() != null) {
            filterType = getArguments().getString(ARG_FILTER_TYPE);
        }
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        binding = FragmentNotificationsBinding.inflate(inflater, container, false);
        myId = requireActivity().getSharedPreferences("app", Context.MODE_PRIVATE).getString("user_id", "");

        AppDatabase db = AppDatabase.getInstance(requireContext());
        notificationDao = db.notificationDao();

        binding.rvNotifications.setLayoutManager(new LinearLayoutManager(getContext()));
        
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

        LiveData<List<AppNotification>> notificationSource;
        if ("alert".equals(filterType)) {
            binding.tvHeader.setVisibility(View.GONE);
            binding.alertsimg.setImageResource(R.drawable.megaphone);
            binding.caughtUp.setText("No alerts yet");
            binding.noAlertsMsg.setText("Historical alerts and safety notifications will appear here.");
            notificationSource = notificationDao.getAllAlertsOnly();
            binding.btnGoToSettings.setVisibility(View.VISIBLE);
        } else {
            binding.tvHeader.setVisibility(View.VISIBLE);
            binding.btnGoToSettings.setVisibility(View.GONE);
            binding.alertsimg.setImageResource(android.R.drawable.ic_popup_reminder);
            binding.caughtUp.setText("All caught up!");
            binding.noAlertsMsg.setText("When you receive alerts or friend requests, they will appear here.");
            notificationSource = notificationDao.getAllNotifications();
        }

        notificationSource.observe(getViewLifecycleOwner(), list -> {
            if (binding == null) return;

            if (list != null) {
                // SECURITY FILTER: Only show alerts for users currently in our contact list
                // NOTE: Friend requests are intentionally exempt so incoming requests can be accepted!
                Set<String> activeIds = getActiveContactIds();
                List<AppNotification> filtered = new ArrayList<>();
                for (AppNotification n : list) {
                    boolean isFriendReq = n.type != null && (n.type.contains("friend_request") || n.type.contains("request"));
                    if (n.userId != null && !activeIds.contains(n.userId) && !n.userId.equals(myId) && !isFriendReq) {
                        continue;
                    }
                    filtered.add(n);
                }

                if (filtered.isEmpty()) {
                    // Show progress while waiting for first data (handled by 300ms safety)
                    if (isFirstLoad) {
                        binding.progressBar.setVisibility(View.VISIBLE);
                    }
                    
                    // Delay showing empty state to avoid "blink" if data arrives slightly late
                    binding.rvNotifications.postDelayed(() -> {
                        if (binding != null && (adapter == null || adapter.getItemCount() == 0)) {
                             binding.progressBar.setVisibility(View.GONE);
                             binding.rvNotifications.setVisibility(View.GONE);
                             binding.emptyState.setVisibility(View.VISIBLE);
                        }
                    }, 400); // Slightly longer for better stability
                } else {
                    binding.progressBar.setVisibility(View.GONE);
                    binding.emptyState.setVisibility(View.GONE);
                    binding.rvNotifications.setVisibility(View.VISIBLE);

                    // Bug Fix: Always track unread IDs that arrive while the page is open.
                    // This ensures they stay highlighted as "new" until the user leaves/refreshes.
                    boolean hasUnread = false;
                    for (AppNotification n : filtered) {
                        if (!n.isRead) {
                            unreadIdsAtStart.add(n.id);
                            hasUnread = true;
                        }
                    }
                    isFirstLoad = false;

                    if (hasUnread) {
                        markNotificationsAsReadInDb();
                    }
                    if (adapter == null) {
                        adapter = new NotificationAdapter(filtered, unreadIdsAtStart);
                        binding.rvNotifications.setAdapter(adapter);
                    } else {
                        adapter.updateData(filtered);
                    }
                }
            }
        });

        dbExecutor.execute(() -> {
            long cutoff = System.currentTimeMillis() - (7L * 24 * 60 * 60 * 1000);
            notificationDao.deleteOldNotifications(cutoff);
        });

        syncPendingRequestsFromFirebase();
        checkNotificationsTutorial();

        return binding.getRoot();
    }

    private void syncPendingRequestsFromFirebase() {
        if (myId == null || myId.isEmpty()) return;
        com.google.firebase.database.FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL)
                .getReference("friend_requests").child(myId)
                .addListenerForSingleValueEvent(new com.google.firebase.database.ValueEventListener() {
                    @Override
                    public void onDataChange(@NonNull com.google.firebase.database.DataSnapshot snapshot) {
                        if (!isAdded() || binding == null) return;
                        dbExecutor.execute(() -> {
                            for (com.google.firebase.database.DataSnapshot ds : snapshot.getChildren()) {
                                String status = ds.child("status").getValue(String.class);
                                if ("pending".equals(status)) {
                                    String fromId = ds.child("fromId").getValue(String.class);
                                    if (fromId == null) fromId = ds.getKey();
                                    
                                    int count = notificationDao.countPendingRequests(fromId, "friend_request");
                                    if (count == 0) {
                                        String fromName = ds.child("fromName").getValue(String.class);
                                        String fromType = ds.child("fromType").getValue(String.class);
                                        Long timestamp = ds.child("timestamp").getValue(Long.class);
                                        if (timestamp == null) timestamp = System.currentTimeMillis();

                                        AppNotification notification = new AppNotification();
                                        notification.userId = fromId;
                                        notification.title = "New Friend Request";
                                        notification.message = (fromName != null ? fromName : "User " + fromId) + " wants to connect.";
                                        notification.type = "friend_request";
                                        notification.requestStatus = "pending";
                                        notification.deviceType = fromType != null ? fromType : "mobile";
                                        notification.timestamp = timestamp;
                                        notification.isRead = false;

                                        notificationDao.insert(notification);
                                    }
                                }
                            }
                        });
                    }

                    @Override
                    public void onCancelled(@NonNull com.google.firebase.database.DatabaseError error) {}
                });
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

    private TutorialHelper tutorialHelper;

    private void checkNotificationsTutorial() {
        tutorialHelper = new TutorialHelper(requireActivity());
        if (tutorialHelper.isTutorialDone("notifications_main_tour")) return;

        binding.rvNotifications.postDelayed(() -> {
            if (binding == null) return;
            tutorialHelper.showStep(binding.rvNotifications, "Unified Notifications",
                    "Track friend requests, accepted connections, and safety alerts all in one simplified feed.",
                    true, new TutorialHelper.TutorialCallback() {
                        @Override public void onNextStep() {}
                        @Override public void onTutorialFinished() {
                            tutorialHelper.markTutorialDone("notifications_main_tour");
                        }
                        @Override public void onSkip() {
                            tutorialHelper.markTutorialDone("notifications_main_tour");
                        }
                    });
        }, 1000);
    }

    private void markNotificationsAsReadInDb() {
        dbExecutor.execute(() -> {
            if ("alert".equals(filterType)) {
                // Specific Alerts filter - Mark only Alerts as read
                AppDatabase.getInstance(getContext()).notificationDao().markAllAlertsAsRead();
            } else if (filterType == null) {
                // Top Bell (All Notifications) - Mark system + status alerts as read.
                // Zone Alerts are intentionally left unread so the Zones icon badge persists.
                AppDatabase.getInstance(getContext()).notificationDao().markAllNotificationsTabItemsAsRead();
            } else {
                // Fallback for any other filters
                AppDatabase.getInstance(getContext()).notificationDao().markAllNotificationsTabItemsAsRead();
            }
        });
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        // Remove callbacks to avoid leaks
        if (binding != null) {
            binding.rvNotifications.removeCallbacks(null);
        }
        binding = null;
    }
}
