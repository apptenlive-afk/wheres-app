package com.plestar.wheresapp;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.location.Location;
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
import com.plestar.wheresapp.common.RoutePoint;
import com.plestar.wheresapp.databinding.FragmentRouteTimelineBinding;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.List;

public class RouteTimelineFragment extends Fragment {
    private FragmentRouteTimelineBinding binding;
    private TutorialHelper tutorialHelper;
    private UserHistoryFragment.SharedHistoryViewModel sharedViewModel;
    private String targetId;
    private String targetName;
    private String targetPhone;
    private String targetPic;
    private long selectedTimestamp;
    private final List<RoutePoint> routeList = new ArrayList<>();
    private com.google.firebase.database.Query dayQuery;
    private ValueEventListener routeListener;
    private ValueEventListener privacyListener;
    private ValueEventListener friendshipListener;
    private ValueEventListener historyPrivacyListener;
    private DatabaseReference privacyRef;
    private DatabaseReference friendStatusRef;
    private DatabaseReference historyPrivacyRef;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        binding = FragmentRouteTimelineBinding.inflate(inflater, container, false);
        binding.rvTimeline.setLayoutManager(new LinearLayoutManager(getContext()));

        sharedViewModel = new ViewModelProvider(requireActivity()).get(UserHistoryFragment.SharedHistoryViewModel.class);

        sharedViewModel.getMainTourFinished().observe(getViewLifecycleOwner(), finished -> {
            if (finished != null && finished) {
                checkSetAlertTutorial();
            }
        });

        sharedViewModel.getSelectedUserId().observe(getViewLifecycleOwner(), userId -> {
            if (userId != null) {
                this.targetId = userId;
                this.targetName = "User";
                this.targetPhone = "";
                this.targetPic = "";
                
                String myId = requireActivity().getSharedPreferences("app", Context.MODE_PRIVATE).getString("user_id", "");
                
                if (userId.equals(myId)) {
                    this.targetName = "You";
                    // Also try to get phone from my own profile
                    this.targetPhone = requireActivity().getSharedPreferences("app", Context.MODE_PRIVATE).getString("user_phone", "");
                } else {
                    // Fetch name from local prefs for consistency
                    SharedPreferences lp = requireActivity().getSharedPreferences("local_contacts", Context.MODE_PRIVATE);
                    java.util.Set<String> savedSet = lp.getStringSet("list", new java.util.HashSet<>());
                    for (String entry : savedSet) {
                        if (entry.startsWith(userId + "|")) {
                            String[] parts = entry.split("\\|");
                            if (parts.length >= 3) this.targetName = parts[2];
                            if (parts.length >= 4) this.targetPhone = parts[3];
                            break;
                        }
                    }
                }
                
                // Immediately update adapter with what we have (e.g. "You")
                if (binding.rvTimeline.getAdapter() != null) {
                    ((TimelineAdapter) binding.rvTimeline.getAdapter()).updateTargetInfo(targetId, targetName, targetPhone, targetPic);
                }

                // Fetch profile pic and Name (if still "User") from Firebase
                FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL).getReference("users").child(userId).get()
                        .addOnSuccessListener(snapshot -> {
                            if (snapshot.exists() && isAdded()) {
                                this.targetPic = snapshot.child("profilePic").getValue(String.class);
                                if (this.targetName.equals("User")) {
                                    String remoteName = snapshot.child("name").getValue(String.class);
                                    if (remoteName != null && !remoteName.isEmpty()) this.targetName = remoteName;
                                }
                                if (binding.rvTimeline.getAdapter() != null) {
                                    ((TimelineAdapter) binding.rvTimeline.getAdapter()).updateTargetInfo(targetId, targetName, targetPhone, targetPic);
                                }
                            }
                        });

                setupPrivacyObservers();
            }
        });
        sharedViewModel.getSelectedDate().observe(getViewLifecycleOwner(), timestamp -> {
            if (timestamp != null) {
                this.selectedTimestamp = timestamp;
                setupPrivacyObservers();
            }
        });

        return binding.getRoot();
    }

    private void setupPrivacyObservers() {
        if (targetId == null) return;
        
        removePrivacyObservers();
        
        String myId = requireActivity().getSharedPreferences("app", Context.MODE_PRIVATE).getString("user_id", "");
        if (targetId.equals(myId)) {
            proceedLoadingRoute();
            return;
        }

        privacyRef = FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL).getReference("users").child(targetId).child("privacy");
        friendStatusRef = FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL).getReference("friends").child(targetId).child(myId);
        historyPrivacyRef = FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL).getReference("history_privacy").child(targetId).child(myId);

        privacyListener = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                checkPrivacyAndLoad(snapshot.getValue(String.class), myId);
            }
            @Override public void onCancelled(@NonNull DatabaseError error) {}
        };

        historyPrivacyListener = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                // Re-evaluate whenever history privacy changes
                privacyRef.get().addOnSuccessListener(pSnap -> checkPrivacyAndLoad(pSnap.getValue(String.class), myId));
            }
            @Override public void onCancelled(@NonNull DatabaseError error) {}
        };

        friendshipListener = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                // Re-fetch privacy to evaluate with new friend status
                privacyRef.get().addOnSuccessListener(pSnap -> checkPrivacyAndLoad(pSnap.getValue(String.class), myId));
            }
            @Override public void onCancelled(@NonNull DatabaseError error) {}
        };

        privacyRef.addValueEventListener(privacyListener);
        friendStatusRef.addValueEventListener(friendshipListener);
        historyPrivacyRef.addValueEventListener(historyPrivacyListener);
    }

    private void checkPrivacyAndLoad(String privacy, String myId) {
        if (privacy == null || "public".equals(privacy)) {
            checkHistorySpecificPrivacy();
        } else if ("friends".equals(privacy)) {
            friendStatusRef.get().addOnSuccessListener(fSnap -> {
                if ("Friends".equals(fSnap.getValue(String.class))) {
                    checkHistorySpecificPrivacy();
                } else {
                    showPrivacyError();
                }
            });
        }
    }

    private void checkHistorySpecificPrivacy() {
        historyPrivacyRef.get().addOnSuccessListener(snapshot -> {
            if (!snapshot.exists()) {
                // If no specific history privacy record exists, default to ALLOWED
                proceedLoadingRoute();
            } else {
                Boolean allowed = snapshot.getValue(Boolean.class);
                if (allowed != null && allowed) {
                    proceedLoadingRoute();
                } else {
                    showPrivacyError();
                }
            }
        });
    }

    private void removePrivacyObservers() {
        if (privacyRef != null && privacyListener != null) privacyRef.removeEventListener(privacyListener);
        if (friendStatusRef != null && friendshipListener != null) friendStatusRef.removeEventListener(friendshipListener);
        if (historyPrivacyRef != null && historyPrivacyListener != null) historyPrivacyRef.removeEventListener(historyPrivacyListener);
    }

    private void removeRouteListener() {
        if (dayQuery != null && routeListener != null) {
            dayQuery.removeEventListener(routeListener);
        }
    }

    private void showPrivacyError() {
        if (binding != null) {
            lastLoadedTag = ""; // Reset to allow reload if friendship is restored
            removeRouteListener();
            binding.progressBar.setVisibility(View.GONE);
            binding.emptyStateScroll.setVisibility(View.VISIBLE);
            binding.tvEmpty.setText("History hidden or you are not in the allowed list.");
            routeList.clear();
            if (binding.rvTimeline.getAdapter() != null) {
                binding.rvTimeline.getAdapter().notifyDataSetChanged();
            }
        }
    }

    private String lastLoadedTag = "";
    private void proceedLoadingRoute() {
        if (binding == null) return;
        String currentTag = targetId + "_" + selectedTimestamp;
        if (currentTag.equals(lastLoadedTag)) return;
        lastLoadedTag = currentTag;
        
        binding.tvEmpty.setText("No history found for this date");
        loadRouteData();
    }

    private void updateUI(List<RoutePoint> filteredList, boolean isToday) {
        if (!isAdded()) return;
        Activity activity = getActivity();
        if (activity != null) {
            activity.runOnUiThread(() -> {
                routeList.clear();
                routeList.addAll(filteredList);

                if (binding != null) {
                    binding.progressBar.setVisibility(View.GONE);
                    binding.emptyStateScroll.setVisibility(routeList.isEmpty() ? View.VISIBLE : View.GONE);

                    if (binding.rvTimeline.getAdapter() == null) {
                        binding.rvTimeline.setAdapter(new TimelineAdapter(routeList, targetId, targetName, targetPhone, targetPic, sharedViewModel.getAddressCache()));
                    } else {
                        TimelineAdapter adapter = (TimelineAdapter) binding.rvTimeline.getAdapter();
                        adapter.updateTargetInfo(targetId, targetName, targetPhone, targetPic);
                        adapter.notifyDataSetChanged();
                    }
                    checkSetAlertTutorial();
                }
            });
        }
    }

    private void loadRouteData() {
        if (targetId == null || selectedTimestamp == 0) return;
        if (binding != null) binding.progressBar.setVisibility(View.VISIBLE);

        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(selectedTimestamp);
        cal.set(Calendar.HOUR_OF_DAY, 0);
        cal.set(Calendar.MINUTE, 0);
        cal.set(Calendar.SECOND, 0);
        long startOfDay = cal.getTimeInMillis();

        cal.set(Calendar.HOUR_OF_DAY, 23);
        cal.set(Calendar.MINUTE, 59);
        cal.set(Calendar.SECOND, 59);
        long endOfDay = cal.getTimeInMillis();
        Calendar today = Calendar.getInstance();
        boolean isToday = (cal.get(Calendar.YEAR) == today.get(Calendar.YEAR) &&
                cal.get(Calendar.DAY_OF_YEAR) == today.get(Calendar.DAY_OF_YEAR));

        if (dayQuery != null && routeListener != null) {
            dayQuery.removeEventListener(routeListener);
        }

        dayQuery = FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL)
                .getReference("user_routes").child(targetId).orderByKey()
                .startAt(String.valueOf(startOfDay))
                .endAt(String.valueOf(endOfDay));

        routeListener = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot routesSnapshot) {
                if (getContext() == null) return;

                // Move processing to a background thread immediately
                new Thread(() -> {
                    List<RoutePoint> rawHistory = new ArrayList<>();
                    for (DataSnapshot ds : routesSnapshot.getChildren()) {
                        RoutePoint p = ds.getValue(RoutePoint.class);
                        if (p != null) {
                            rawHistory.add(p);
                        }
                    }

                    if (rawHistory.isEmpty()) {
                        updateUI(new ArrayList<>(), isToday);
                        return;
                    }

                    Collections.sort(rawHistory, (p1, p2) -> Long.compare(p1.lastUpdated, p2.lastUpdated));

                    List<RoutePoint> filteredList = new ArrayList<>();
                    if (!rawHistory.isEmpty()) {
                        RoutePoint livePoint = rawHistory.get(rawHistory.size() - 1);
                        RoutePoint stayStart = rawHistory.get(0);
                        RoutePoint stayEnd = rawHistory.get(0);

                        for (int i = 1; i < rawHistory.size(); i++) {
                            RoutePoint current = rawHistory.get(i);

                            float[] dist = new float[1];
                            Location.distanceBetween(stayStart.latitude, stayStart.longitude,
                                    current.latitude, current.longitude, dist);

                            if (dist[0] < 50) {
                                stayEnd = current;
                            } else {
                                long durationMillis = stayEnd.lastUpdated - stayStart.lastUpdated;
                                if (durationMillis >= 300000) {
                                    stayStart.stayEndTime = stayEnd.lastUpdated;
                                    filteredList.add(stayStart);
                                }
                                stayStart = current;
                                stayEnd = current;
                            }
                        }

                        // Handle the last segment
                        long finalDuration = stayEnd.lastUpdated - stayStart.lastUpdated;
                        if (finalDuration >= 300000 || filteredList.isEmpty()) {
                            stayStart.stayEndTime = stayEnd.lastUpdated;
                            filteredList.add(stayStart);
                        }

                        // Always ensure the very latest "Live" point is accounted for
                        if (isToday && !filteredList.isEmpty()) {
                            RoutePoint lastPoint = filteredList.get(filteredList.size() - 1);
                            
                            long now = System.currentTimeMillis();
                            boolean isRecent = (now - livePoint.lastUpdated) < 600000; // 10 minute buffer for "Live" (consistent with MapFragment)

                            if (isSameLocation(livePoint, lastPoint)) {
                                // It's the same location: mark as ongoing/Live ONLY if recent
                                // If not recent, it shows the last verified presence time
                                lastPoint.stayEndTime = isRecent ? 0 : livePoint.lastUpdated; 
                            } else {
                                // New location (moving): add it as a new "Live" point if recent
                                livePoint.stayEndTime = isRecent ? 0 : livePoint.lastUpdated;
                                filteredList.add(livePoint);
                            }
                        } else if (!isToday && !filteredList.isEmpty()) {
                            // If not today, the last point should show its actual end time, not "Live"
                            RoutePoint lastPoint = filteredList.get(filteredList.size() - 1);
                            if (lastPoint.stayEndTime == 0) {
                                lastPoint.stayEndTime = livePoint.lastUpdated;
                            }
                        }
                    }

                    Collections.reverse(filteredList);
                    updateUI(filteredList, isToday);
                }).start();
            }

            @Override
            public void onCancelled(@NonNull DatabaseError e) {
                if (binding != null) binding.progressBar.setVisibility(View.GONE);
            }
        };

        if (isToday) {
            dayQuery.addValueEventListener(routeListener);
        } else {
            dayQuery.addListenerForSingleValueEvent(routeListener);
        }
    }

    private boolean isSetAlertTourPending = false;
    private void checkSetAlertTutorial() {
        if (routeList.isEmpty() || getContext() == null || isSetAlertTourPending) return;
        
        tutorialHelper = new TutorialHelper(requireActivity());
        // Wait until the main history tour (User switch/Date picker) is finished
        if (!tutorialHelper.isTutorialDone("history_main_tour")) return;
        if (tutorialHelper.isTutorialDone("timeline_v4_done")) return;

        isSetAlertTourPending = true;
        binding.rvTimeline.postDelayed(() -> {
            isSetAlertTourPending = false;
            if (binding == null) return;
            View firstItem = binding.rvTimeline.getChildAt(0);
            if (firstItem != null) {
                View setAlertBtn = firstItem.findViewById(R.id.tvSetAlert);
                if (setAlertBtn != null && setAlertBtn.getVisibility() == View.VISIBLE) {
                    tutorialHelper.showStep(setAlertBtn, "Safety Shortcuts",
                            "Tap on any journey point to expand it. Use the 'Set Alert' link below the address to quickly create a zone for this location.",
                            true, new TutorialHelper.TutorialCallback() {
                                @Override public void onNextStep() {}
                                @Override public void onTutorialFinished() {
                                    tutorialHelper.markTutorialDone("timeline_v4_done");
                                }
                                @Override public void onSkip() {
                                    tutorialHelper.markTutorialDone("timeline_v4_done");
                                }
                            });
                }
            }
        }, 500);
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        if (tutorialHelper != null) tutorialHelper.hide();
        removePrivacyObservers();
        removeRouteListener();
        binding = null;
    }

    private boolean isSameLocation(RoutePoint p1, RoutePoint p2) {
        float[] dist = new float[1];
        Location.distanceBetween(p1.latitude, p1.longitude, p2.latitude, p2.longitude, dist);
        return dist[0] < 100;
    }
}
