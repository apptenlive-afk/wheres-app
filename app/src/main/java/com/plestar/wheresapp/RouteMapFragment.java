package com.plestar.wheresapp;

import android.content.Context;
import android.graphics.Color;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.gms.maps.CameraUpdateFactory;
import com.google.android.gms.maps.GoogleMap;
import com.google.android.gms.maps.OnMapReadyCallback;
import com.google.android.gms.maps.SupportMapFragment;
import com.google.android.gms.maps.model.BitmapDescriptorFactory;
import com.google.android.gms.maps.model.LatLng;
import com.google.android.gms.maps.model.LatLngBounds;
import com.google.android.gms.maps.model.MarkerOptions;
import com.google.android.gms.maps.model.PolylineOptions;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.Query;
import com.google.firebase.database.ValueEventListener;
import com.plestar.wheresapp.common.RoutePoint;
import com.plestar.wheresapp.databinding.FragmentRouteMapBinding;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Locale;

public class RouteMapFragment extends Fragment implements OnMapReadyCallback {
    private FragmentRouteMapBinding binding;
    private boolean isFirstLoad = true;
    private GoogleMap mMap;
    private String targetId;
    private long selectedTimestamp;
    private SimpleDateFormat dateFormat = new SimpleDateFormat("dd MMM yyyy", Locale.getDefault());
    private Query currentQuery;
    private ValueEventListener routeListener;
    private ValueEventListener privacyListener;
    private ValueEventListener friendshipListener;
    private ValueEventListener historyPrivacyListener;
    private DatabaseReference privacyRef;
    private DatabaseReference friendStatusRef;
    private DatabaseReference historyPrivacyRef;
    private LatLngBounds lastRouteBounds;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        binding = FragmentRouteMapBinding.inflate(inflater, container, false);

        UserHistoryFragment.SharedHistoryViewModel sharedViewModel =
                new ViewModelProvider(requireActivity()).get(UserHistoryFragment.SharedHistoryViewModel.class);

        sharedViewModel.getSelectedUserId().observe(getViewLifecycleOwner(), userId -> {
            if (userId != null) {
                this.targetId = userId;
                isFirstLoad = true;
                if (mMap != null) {
                    mMap.clear();
                    setupPrivacyObservers();
                }
            }
        });

        sharedViewModel.getSelectedDate().observe(getViewLifecycleOwner(), timestamp -> {
            this.selectedTimestamp = timestamp;
            updateTitleText(timestamp);
            setupPrivacyObservers();
        });

        binding.fabRecenter.setOnClickListener(v -> recenterMap());

        SupportMapFragment mapFragment = (SupportMapFragment) getChildFragmentManager().findFragmentById(R.id.map);
        if (mapFragment != null) mapFragment.getMapAsync(this);

        return binding.getRoot();
    }

    private void setupPrivacyObservers() {
        if (targetId == null) return;
        removePrivacyObservers();

        String myId = requireActivity().getSharedPreferences("app", Context.MODE_PRIVATE).getString("user_id", "");
        if (targetId.equals(myId)) {
            proceedDrawingRoute();
            return;
        }

        privacyRef = FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL).getReference("users").child(targetId).child("privacy");
        friendStatusRef = FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL).getReference("friends").child(targetId).child(myId);
        historyPrivacyRef = FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL).getReference("history_privacy").child(targetId).child(myId);

        privacyListener = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                checkPrivacyAndDraw(snapshot.getValue(String.class), myId);
            }
            @Override public void onCancelled(@NonNull DatabaseError error) {}
        };

        historyPrivacyListener = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                privacyRef.get().addOnSuccessListener(pSnap -> checkPrivacyAndDraw(pSnap.getValue(String.class), myId));
            }
            @Override public void onCancelled(@NonNull DatabaseError error) {}
        };

        friendshipListener = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                privacyRef.get().addOnSuccessListener(pSnap -> checkPrivacyAndDraw(pSnap.getValue(String.class), myId));
            }
            @Override public void onCancelled(@NonNull DatabaseError error) {}
        };

        privacyRef.addValueEventListener(privacyListener);
        friendStatusRef.addValueEventListener(friendshipListener);
        historyPrivacyRef.addValueEventListener(historyPrivacyListener);
    }

    private void checkPrivacyAndDraw(String privacy, String myId) {
        if (privacy == null || "public".equals(privacy)) {
            checkHistorySpecificPrivacy();
        } else if ("friends".equals(privacy)) {
            friendStatusRef.get().addOnSuccessListener(fSnap -> {
                if ("Friends".equals(fSnap.getValue(String.class))) {
                    checkHistorySpecificPrivacy();
                } else {
                    handlePrivacyError();
                }
            });
        }
    }

    private void checkHistorySpecificPrivacy() {
        historyPrivacyRef.get().addOnSuccessListener(snapshot -> {
            if (!snapshot.exists()) {
                // If no record exists, default to ALLOWED
                proceedDrawingRoute();
            } else {
                Boolean allowed = snapshot.getValue(Boolean.class);
                if (allowed != null && allowed) {
                    proceedDrawingRoute();
                } else {
                    handlePrivacyError();
                }
            }
        });
    }

    private void handlePrivacyError() {
        lastLoadedTag = "";
        if (mMap != null) mMap.clear();
        if (binding != null) {
            binding.tvRouteTitle.setText("Privacy: Hidden");
        }
    }

    private void removePrivacyObservers() {
        if (privacyRef != null && privacyListener != null) privacyRef.removeEventListener(privacyListener);
        if (friendStatusRef != null && friendshipListener != null) friendStatusRef.removeEventListener(friendshipListener);
        if (historyPrivacyRef != null && historyPrivacyListener != null) historyPrivacyRef.removeEventListener(historyPrivacyListener);
    }

    private void updateTitleText(long timestamp) {
        isFirstLoad = true;
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(timestamp);
        Calendar today = Calendar.getInstance();

        if (cal.get(Calendar.YEAR) == today.get(Calendar.YEAR) &&
                cal.get(Calendar.DAY_OF_YEAR) == today.get(Calendar.DAY_OF_YEAR)) {
            binding.tvRouteTitle.setText("Route: Today");
        } else {
            binding.tvRouteTitle.setText("Route: " + dateFormat.format(timestamp));
        }
    }

    @Override
    public void onMapReady(@NonNull GoogleMap googleMap) {
        mMap = googleMap;
        if (targetId != null) {
            setupPrivacyObservers();
        }
    }

    private void drawRoute() {
        // Handled by proceedDrawingRoute via observers
    }

    private String lastLoadedTag = "";
    private void proceedDrawingRoute() {
        if (mMap == null || targetId == null || selectedTimestamp == 0) return;

        String currentTag = targetId + "_" + selectedTimestamp;
        if (currentTag.equals(lastLoadedTag)) return;
        lastLoadedTag = currentTag;

        removeRouteListener();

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

        currentQuery = FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL)
                .getReference("user_routes").child(targetId)
                .orderByKey()
                .startAt(String.valueOf(startOfDay))
                .endAt(String.valueOf(endOfDay));

        routeListener = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                if (!isAdded() || getContext() == null || mMap == null) return;
                mMap.clear();
                PolylineOptions lineOptions = new PolylineOptions()
                        .width(12).color(Color.BLUE).geodesic(true);
                LatLngBounds.Builder builder = new LatLngBounds.Builder();
                int count = 0;

                for (DataSnapshot ds : snapshot.getChildren()) {
                    RoutePoint p = ds.getValue(RoutePoint.class);
                    if (p != null) {
                        LatLng pos = new LatLng(p.latitude, p.longitude);
                        lineOptions.add(pos);
                        builder.include(pos);
                        count++;
                        
                        if (count == 1) {
                            mMap.addMarker(new MarkerOptions().position(pos).title("Start Point"));
                        } else if ((long) count == snapshot.getChildrenCount()) {
                            int colorInt = ContextCompat.getColor(getContext(), R.color.primary_dark);
                            float[] hsv = new float[3];
                            android.graphics.Color.colorToHSV(colorInt, hsv);
                            String title = isToday ? "Current Location" : "End Point";
                            mMap.addMarker(new MarkerOptions().position(pos).title(title)
                                    .icon(BitmapDescriptorFactory.defaultMarker(hsv[0])));
                        }
                    }
                }

                if (count > 0) {
                    mMap.addPolyline(lineOptions);
                    try {
                        lastRouteBounds = builder.build();
                        if (isFirstLoad) {
                            isFirstLoad = false;
                            mMap.animateCamera(CameraUpdateFactory.newLatLngBounds(lastRouteBounds, 150));
                        }
                    } catch (IllegalStateException ignored) {}
                }
            }
            @Override public void onCancelled(@NonNull DatabaseError e) {}
        };

        if (isToday) {
            currentQuery.addValueEventListener(routeListener);
        } else {
            currentQuery.addListenerForSingleValueEvent(routeListener);
        }
    }

    private void recenterMap() {
        if (mMap != null && lastRouteBounds != null) {
            try {
                mMap.animateCamera(CameraUpdateFactory.newLatLngBounds(lastRouteBounds, 150));
            } catch (IllegalStateException ignored) {}
        }
    }

    private void removeRouteListener() {
        if (currentQuery != null && routeListener != null) {
            currentQuery.removeEventListener(routeListener);
        }
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        removePrivacyObservers();
        removeRouteListener();
        binding = null;
    }
}
