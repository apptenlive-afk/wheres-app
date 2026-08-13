package com.plestar.wheresapp;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.gms.maps.CameraUpdateFactory;
import com.google.android.gms.maps.GoogleMap;
import com.google.android.gms.maps.OnMapReadyCallback;
import com.google.android.gms.maps.SupportMapFragment;
import com.google.android.gms.maps.model.BitmapDescriptor;
import com.google.android.gms.maps.model.BitmapDescriptorFactory;
import com.google.android.gms.maps.model.LatLng;
import com.google.android.gms.maps.model.LatLngBounds;
import com.google.android.gms.maps.model.Marker;
import com.google.android.gms.maps.model.MarkerOptions;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;

import com.plestar.wheresapp.databinding.FragmentMapBinding;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

public class MapFragment extends Fragment implements OnMapReadyCallback {
    private FragmentMapBinding binding;
    private GoogleMap mMap;
    private MapViewModel viewModel;
    private DatabaseReference usersRef;
    private DatabaseReference friendsRef;
    private String myId;
    private boolean isFirstTimeZoomDone = false;
    private boolean shouldZoomToFit = false;
    private final Set<String> activeSearchIds = new HashSet<>();
    private String selectedCategory = "All";
    private final HashMap<String, String> localCategoryMap = new HashMap<>();
    private final HashMap<String, Marker> markersMap = new HashMap<>();
    private final HashMap<String, BitmapDescriptor> iconCache = new HashMap<>();
    private final HashMap<String, android.graphics.Bitmap> baseMarkerCache = new HashMap<>();
    private android.graphics.Bitmap placeholderBitmap = null;
    private ContactHelper contactHelper;
    
    private final Map<String, String> addressCache = new HashMap<>();
    private final Set<String> loadedImages = new HashSet<>();
    private final Set<String> infoWindowImagesLoaded = new HashSet<>();
    private final HashSet<String> myFriendsList = new HashSet<>();

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        binding = FragmentMapBinding.inflate(inflater, container, false);
        viewModel = new ViewModelProvider(this).get(MapViewModel.class);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        myId = requireActivity().getSharedPreferences("app", Context.MODE_PRIVATE).getString("user_id", "");
        viewModel.setMyId(myId);
        usersRef = FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL).getReference("users");
        friendsRef = FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL).getReference("friends");

        Map<String, MapViewModel.UserData> cached = viewModel.getUserLocations().getValue();
        boolean hasPendingSearch = SearchHelper.pendingSearchPhone != null;
        
        if ((cached == null || cached.isEmpty()) || hasPendingSearch) {
            if (getActivity() instanceof HomeActivity) {
                ((HomeActivity) getActivity()).setGlobalLoading(true);
            }
        }

        setupContactHelper();
        SupportMapFragment mapFragment = (SupportMapFragment) getChildFragmentManager().findFragmentById(R.id.map);
        if (mapFragment != null) {
            mapFragment.getMapAsync(this);
        }

        setupSearchView();
        setupCategorySpinner();
        binding.fabListView.setOnClickListener(v -> {
            if (getActivity() instanceof HomeActivity) {
                ((HomeActivity) getActivity()).replaceFragment(ContactsFragment.newInstance(ContactsFragment.Mode.NORMAL));
            }
        });

        boolean isSnapshot = getArguments() != null && getArguments().getBoolean("SNAPSHOT_MODE", false);
        if (!isSnapshot) {
            viewModel.getUserLocations().observe(getViewLifecycleOwner(), this::updateMarkersOnMap);
            loadLocalCategories();
            loadMyFriendsAndListen();

            checkFirstRunTutorial();
            checkTrackingStatus();
        } else {
            binding.searchContainer.setVisibility(View.GONE);
            binding.fabListView.setVisibility(View.GONE);
            if (getActivity() instanceof HomeActivity) {
                ((HomeActivity) getActivity()).setGlobalLoading(false);
            }
        }

        handleStartArguments();
    }

    private void handleStartArguments() {
        if (getArguments() != null && getArguments().getBoolean("show_search_on_start", false)) {
            // Force show search UI if triggered from toolbar
            binding.searchCard.setVisibility(View.VISIBLE);
            binding.spinnerCard.setVisibility(View.GONE);
            binding.searchUser.setIconified(false);
            binding.searchUser.requestFocus();
            
            // Consume the argument so it doesn't reappear on rotation
            getArguments().remove("show_search_on_start");
        }
    }

    private void checkTrackingStatus() {
        boolean isTrackingEnabled = requireActivity().getSharedPreferences("app", Context.MODE_PRIVATE)
                .getBoolean("tracking_enabled_cache", true);
        if (!isTrackingEnabled) {
            Toast.makeText(getContext(), "Location tracking is currently OFF. Your real-time position is not being updated.", Toast.LENGTH_LONG).show();
        }
    }

    private TutorialHelper tutorialHelper;

    private void checkFirstRunTutorial() {
        tutorialHelper = new TutorialHelper(requireActivity());
        
        SharedPreferences contactPrefs = requireActivity().getSharedPreferences("local_contacts", Context.MODE_PRIVATE);
        boolean hasContacts = !contactPrefs.getStringSet("list", new java.util.HashSet<>()).isEmpty();

        binding.getRoot().postDelayed(() -> {
            if (!isAdded()) return;
            if (tutorialHelper.isTutorialDone("map_v4_done")) {
                if (!hasContacts) checkAddTutorial();
                return;
            }
            showCategoryStep();
        }, 2000);
    }

    private void checkAddTutorial() {
        if (tutorialHelper.isTutorialDone("map_add_v4_done")) return;
        tutorialHelper.showStep(binding.fabListView, "Add New Connections",
                "You haven't added anyone yet. Tap here to go to your connections list and add your first family member.",
                true, new TutorialHelper.TutorialCallback() {
                    @Override public void onNextStep() {}
                    @Override public void onTutorialFinished() {
                        tutorialHelper.markTutorialDone("map_add_v4_done");
                    }
                    @Override public void onSkip() {
                        tutorialHelper.markTutorialDone("map_add_v4_done");
                    }
                });
    }

    private void showCategoryStep() {
        tutorialHelper.showStep(binding.spinnerCard, "Filter by Category",
                "Filter your view to see only Family, Friends, Work, or Auto (vehicles). Select 'All' to see everyone at once.",
                false, new TutorialHelper.TutorialCallback() {
                    @Override public void onNextStep() { showSearchStep(); }
                    @Override public void onTutorialFinished() {}
                    @Override public void onSkip() { tutorialHelper.markTutorialDone("map_v4_done"); }
                });
    }

    private void showSearchStep() {
        binding.searchCard.setVisibility(View.VISIBLE);
        binding.searchUser.setVisibility(View.VISIBLE);
        
        tutorialHelper.showStep(binding.searchUser, "Find Your Connections",
                "Quickly locate family members on the map. You can search for existing friends or find your connected family members using their unique ID.",
                true, new TutorialHelper.TutorialCallback() {
                    @Override public void onNextStep() {}
                    @Override public void onTutorialFinished() {
                        tutorialHelper.markTutorialDone("map_v4_done");
                        binding.searchCard.setVisibility(View.GONE);
                    }
                    @Override public void onSkip() {
                        tutorialHelper.markTutorialDone("map_v4_done");
                        binding.searchCard.setVisibility(View.GONE);
                    }
                });
    }

    private void setupContactHelper() {
        contactHelper = new ContactHelper(requireContext(), new ContactHelper.ContactListener() {
            @Override public void onContactsUpdated() { if (isAdded()) loadLocalCategories(); }
            @Override public void onUpgradeRequired(String m) { showUpgradeDialog(m); }
            @Override public boolean isPremium() { return getActivity() instanceof HomeActivity && ((HomeActivity) getActivity()).isPremiumUser(); }
            @Override public int getContactCount() { return 0; }
            @Override public int getContactCountByCategory(String category) { return 0; }
        });
    }

    private void setupCategorySpinner() {
        List<String> items = Arrays.asList("Family", "Friends", "Work");
        ArrayAdapter<String> adapter = new ArrayAdapter<>(requireContext(), android.R.layout.simple_spinner_dropdown_item, items);
        binding.categorySpinner.setAdapter(adapter);
        binding.categorySpinner.setText("Select Category", false);
        selectedCategory = "Select"; // Placeholder to hide markers initially

        binding.categorySpinner.setOnItemClickListener((parent, v, pos, id) -> {
            String selected = items.get(pos);
            shouldZoomToFit = true;
            selectedCategory = selected;
            activeSearchIds.clear();
            
            updateMarkersOnMap(viewModel.getUserLocations().getValue());
        });
    }

    private void setupSearchView() {
        binding.searchUser.setOnQueryTextListener(new androidx.appcompat.widget.SearchView.OnQueryTextListener() {
            @Override public boolean onQueryTextSubmit(String q) { searchUserLocation(q.trim()); return true; }
            @Override public boolean onQueryTextChange(String n) { if (n.isEmpty()) { activeSearchIds.clear(); shouldZoomToFit = true; updateMarkersOnMap(viewModel.getUserLocations().getValue()); } return true; }
        });
    }

    private void showUpgradeDialog(String message) {
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext(), R.style.CustomMaterialAlertDialog)
                .setTitle("Premium Feature").setMessage(message)
                .setPositiveButton("Upgrade", (d, w) -> {
                    if (getActivity() instanceof HomeActivity) ((HomeActivity) getActivity()).getBillingManager().launchPurchaseFlow(getActivity());
                }).setNegativeButton("Later", null).show();
    }

    private void updateMarkersOnMap(Map<String, MapViewModel.UserData> userMap) {
        if (mMap == null || userMap == null) return;
        
        // Clear coordinate cache periodically to avoid stale data
        if (addressCache.size() > 100) addressCache.clear();

        Set<String> updatedIds = userMap.keySet();
        markersMap.entrySet().removeIf(entry -> {
            if (!updatedIds.contains(entry.getKey())) {
                entry.getValue().remove();
                return true;
            }
            return false;
        });

        LatLngBounds.Builder builder = new LatLngBounds.Builder();
        boolean hasVisibleMarkers = false;
        boolean hasVisibleOthers = false;

        for (MapViewModel.UserData data : userMap.values()) {
            if (data == null || data.userId == null) continue;

            boolean visible;
            String category = data.category != null ? data.category : "";
            
            // LOGIC: Always show "You" (myId). Others filtered by search or category.
            if (data.userId.equals(myId)) {
                visible = true;
            } else if (!activeSearchIds.isEmpty()) {
                visible = activeSearchIds.contains(data.userId);
            } else if (selectedCategory.equals("All")) {
                visible = true;
            } else if (selectedCategory.equals("Select")) {
                visible = false;
            } else {
                visible = category.equalsIgnoreCase(selectedCategory);
            }

            LatLng pos = new LatLng(data.lat, data.lng);
            Marker marker = markersMap.get(data.userId);

            if (marker == null) {
                marker = mMap.addMarker(new MarkerOptions().position(pos).title(data.name != null ? data.name : "User"));
                if (marker != null) markersMap.put(data.userId, marker);
            } else {
                marker.setPosition(pos);
            }

            if (marker != null) {
                marker.setVisible(visible);
                if (visible) {
                    builder.include(pos);
                    hasVisibleMarkers = true;
                    if (!data.userId.equals(myId)) hasVisibleOthers = true;
                }

                Bundle tagData = new Bundle();
                tagData.putString("userId", data.userId);
                tagData.putString("name", data.name != null ? data.name : "User");
                tagData.putString("profilePic", data.profilePic != null ? data.profilePic : "");
                tagData.putLong("time", data.lastUpdated);
                tagData.putString("phone", data.phone != null ? data.phone : "");
                tagData.putInt("battery", data.battery);
                tagData.putDouble("speed", data.speed);
                tagData.putString("type", data.type);
                
                boolean wasLive = marker.getTag() != null && (System.currentTimeMillis() - ((Bundle)marker.getTag()).getLong("time", 0)) < 600000;
                boolean isNowLive = (System.currentTimeMillis() - data.lastUpdated) < 600000;
                String oldUrl = marker.getTag() != null ? ((Bundle)marker.getTag()).getString("profilePic", "") : "";
                String currentUrl = data.profilePic != null ? data.profilePic : "";
                String oldType = marker.getTag() != null ? ((Bundle)marker.getTag()).getString("type", "") : "";
                String currentType = data.type != null ? data.type : "mobile";

                marker.setTag(tagData);

                if (!currentUrl.equals(oldUrl) || wasLive != isNowLive || !currentType.equals(oldType) || !loadedImages.contains(data.userId)) {
                    loadProfileIcon(marker, currentUrl, data.userId, data.lastUpdated);
                }
            }
        }

        if (hasVisibleMarkers) {
            if (!activeSearchIds.isEmpty()) {
                if (shouldZoomToFit) {
                    if (activeSearchIds.size() == 1) {
                        String singleId = activeSearchIds.iterator().next();
                        Marker target = markersMap.get(singleId);
                        if (target != null) {
                            mMap.animateCamera(CameraUpdateFactory.newLatLngZoom(target.getPosition(), 16f), new GoogleMap.CancelableCallback() {
                                @Override public void onFinish() { if (isAdded()) { target.showInfoWindow(); if (getActivity() instanceof HomeActivity) ((HomeActivity) getActivity()).setGlobalLoading(false); } }
                                @Override public void onCancel() { if (isAdded() && getActivity() instanceof HomeActivity) ((HomeActivity) getActivity()).setGlobalLoading(false); }
                            });
                        } else {
                            if (getActivity() instanceof HomeActivity) ((HomeActivity) getActivity()).setGlobalLoading(false);
                        }
                    } else {
                        mMap.animateCamera(CameraUpdateFactory.newLatLngBounds(builder.build(), 150), new GoogleMap.CancelableCallback() {
                            @Override public void onFinish() { if (isAdded() && getActivity() instanceof HomeActivity) ((HomeActivity) getActivity()).setGlobalLoading(false); }
                            @Override public void onCancel() { if (isAdded() && getActivity() instanceof HomeActivity) ((HomeActivity) getActivity()).setGlobalLoading(false); }
                        });
                    }
                    shouldZoomToFit = false;
                }
            } else if (shouldZoomToFit) {
                try {
                    mMap.animateCamera(CameraUpdateFactory.newLatLngBounds(builder.build(), 150));
                    shouldZoomToFit = false;
                } catch (Exception ignored) {}
            } else if (!isFirstTimeZoomDone && markersMap.containsKey(myId)) {
                Marker myMarker = markersMap.get(myId);
                if (myMarker != null) {
                    mMap.moveCamera(CameraUpdateFactory.newLatLngZoom(myMarker.getPosition(), 12f));
                    isFirstTimeZoomDone = true;
                }
            }
        }

        // Feedback Logic: Only show Toast if no OTHER markers are visible for selected category
        if (!hasVisibleOthers && !selectedCategory.equals("Select") && activeSearchIds.isEmpty()) {
            Toast.makeText(getContext(), "No " + selectedCategory + " contacts to show on map", Toast.LENGTH_SHORT).show();
        }

        if (activeSearchIds.isEmpty()) {
            // Dismiss loader if data is loaded, even if filtered out by "Select Category"
            if (hasVisibleMarkers || isFirstTimeZoomDone || userMap.size() <= 1 || selectedCategory.equals("Select")) {
                if (getActivity() instanceof HomeActivity) ((HomeActivity) getActivity()).setGlobalLoading(false);
            }
        }
    }

    private void loadProfileIcon(Marker marker, String url, String userId, long lastUpdated) {
        if (!isAdded()) return;
        
        long now = System.currentTimeMillis();
        boolean isLive = (now - lastUpdated) < 600000;
        Bundle tag = (Bundle) marker.getTag();
        String type = tag != null ? tag.getString("type", "mobile") : "mobile";
        
        String cacheKey = userId + "_" + isLive + "_" + type + "_" + (url != null ? url : "no_url");
        if (iconCache.containsKey(cacheKey)) {
            marker.setIcon(iconCache.get(cacheKey));
            loadedImages.add(userId);
            return;
        }

        if (placeholderBitmap == null) {
            placeholderBitmap = android.graphics.BitmapFactory.decodeResource(getResources(), R.drawable.user);
        }
        
        BitmapDescriptor fastIcon = BitmapDescriptorFactory.fromBitmap(createCustomMarker(placeholderBitmap, isLive, type));
        marker.setIcon(fastIcon);

        if (url == null || url.isEmpty()) {
            iconCache.put(cacheKey, fastIcon);
            return;
        }

        com.bumptech.glide.Glide.with(this).asBitmap().load(url).circleCrop().override(120, 120).diskCacheStrategy(com.bumptech.glide.load.engine.DiskCacheStrategy.ALL)
                .into(new com.bumptech.glide.request.target.CustomTarget<android.graphics.Bitmap>() {
                    @Override public void onResourceReady(@NonNull android.graphics.Bitmap resource, @Nullable com.bumptech.glide.request.transition.Transition<? super android.graphics.Bitmap> transition) {
                        if (isAdded()) {
                            BitmapDescriptor finalIcon = BitmapDescriptorFactory.fromBitmap(createCustomMarker(resource, isLive, type));
                            iconCache.put(cacheKey, finalIcon);
                            marker.setIcon(finalIcon);
                            loadedImages.add(userId);
                        }
                    }
                    @Override public void onLoadCleared(@Nullable android.graphics.drawable.Drawable placeholder) {}
                    @Override public void onLoadFailed(@Nullable android.graphics.drawable.Drawable error) { if (isAdded()) { iconCache.put(cacheKey, fastIcon); loadedImages.add(userId); } }
                });
    }

    private android.graphics.Bitmap createCustomMarker(android.graphics.Bitmap profileBitmap, boolean isLive, String type) {
        int size = 150;
        int border = 8;
        int badgeSize = 50;

        // 1. Get or create the base frame (outer colored circle)
        String frameKey = "frame_" + isLive;
        android.graphics.Bitmap frameBitmap = baseMarkerCache.get(frameKey);
        if (frameBitmap == null) {
            frameBitmap = android.graphics.Bitmap.createBitmap(size, size + 20, android.graphics.Bitmap.Config.ARGB_8888);
            android.graphics.Canvas canvas = new android.graphics.Canvas(frameBitmap);
            android.graphics.Paint paint = new android.graphics.Paint();
            paint.setAntiAlias(true);

            // Draw outer glow/border color
            paint.setColor(isLive ? android.graphics.Color.parseColor("#1CA960") : android.graphics.Color.RED);
            canvas.drawCircle(size / 2f, size / 2f, size / 2f, paint);

            // Draw white background for profile
            paint.setColor(android.graphics.Color.WHITE);
            canvas.drawCircle(size / 2f, size / 2f, (size / 2f) - (border / 2f), paint);
            
            baseMarkerCache.put(frameKey, frameBitmap);
        }

        // 2. Create the final output starting with the frame
        android.graphics.Bitmap output = frameBitmap.copy(android.graphics.Bitmap.Config.ARGB_8888, true);
        android.graphics.Canvas finalCanvas = new android.graphics.Canvas(output);

        // 3. Draw the profile picture (this is the middle layer)
        android.graphics.Bitmap scaledProfile = android.graphics.Bitmap.createScaledBitmap(profileBitmap, size - border * 2, size - border * 2, false);
        android.graphics.Bitmap circularProfile = getCircularBitmap(scaledProfile);
        finalCanvas.drawBitmap(circularProfile, border, border, null);

        // 4. Draw the device badge (this MUST be the top layer)
        int iconRes = R.drawable.ic_device_mobile;
        if ("wear".equals(type)) iconRes = R.drawable.ic_device_wear;
        else if ("car".equals(type)) iconRes = R.drawable.ic_device_car;

        android.graphics.drawable.Drawable deviceDrawable = ContextCompat.getDrawable(requireContext(), iconRes);
        if (deviceDrawable != null) {
            deviceDrawable = androidx.core.graphics.drawable.DrawableCompat.wrap(deviceDrawable).mutate();
            androidx.core.graphics.drawable.DrawableCompat.setTint(deviceDrawable, android.graphics.Color.WHITE);
            
            android.graphics.Paint badgeBgPaint = new android.graphics.Paint();
            badgeBgPaint.setAntiAlias(true);
            badgeBgPaint.setColor(android.graphics.Color.parseColor("#444444"));
            
            // Draw badge circle
            finalCanvas.drawCircle(size - (badgeSize / 2f), size - (badgeSize / 2f), badgeSize / 2f, badgeBgPaint);
            
            // Draw device icon
            deviceDrawable.setBounds(size - badgeSize + 10, size - badgeSize + 10, size - 10, size - 10);
            deviceDrawable.draw(finalCanvas);
        }

        return output;
    }

    private android.graphics.Bitmap getCircularBitmap(android.graphics.Bitmap bitmap) {
        android.graphics.Bitmap output = android.graphics.Bitmap.createBitmap(bitmap.getWidth(), bitmap.getHeight(), android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Canvas canvas = new android.graphics.Canvas(output);
        final android.graphics.Paint paint = new android.graphics.Paint();
        final android.graphics.Rect rect = new android.graphics.Rect(0, 0, bitmap.getWidth(), bitmap.getHeight());
        paint.setAntiAlias(true);
        canvas.drawARGB(0, 0, 0, 0);
        canvas.drawCircle(bitmap.getWidth() / 2f, bitmap.getHeight() / 2f, bitmap.getWidth() / 2f, paint);
        paint.setXfermode(new android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.SRC_IN));
        canvas.drawBitmap(bitmap, rect, rect, paint);
        return output;
    }

    @Override
    public void onMapReady(@NonNull GoogleMap googleMap) {
        mMap = googleMap;
        mMap.getUiSettings().setMapToolbarEnabled(false);

        mMap.setInfoWindowAdapter(new GoogleMap.InfoWindowAdapter() {
            @Override public View getInfoWindow(Marker m) { return null; }
            @Override public View getInfoContents(Marker marker) {
                View view = LayoutInflater.from(requireContext()).inflate(R.layout.custom_marker_popup, null);
                Bundle data = (Bundle) marker.getTag();
                if (data == null) return null;
                String userId = data.getString("userId", "");
                String name = data.getString("name", "User");
                ((TextView) view.findViewById(R.id.tvName)).setText(name);

                String type = data.getString("type", "mobile");
                TextView tvDeviceType = view.findViewById(R.id.tvDeviceType);
                if (tvDeviceType != null) {
                    tvDeviceType.setVisibility(View.VISIBLE);
                    tvDeviceType.setText(type.toUpperCase());
                    int badgeColor = "wear".equals(type) ? 0xFFD35400 : ("car".equals(type) ? 0xFF2980B9 : 0xFF2C3E50);
                    tvDeviceType.setBackgroundTintList(android.content.res.ColorStateList.valueOf(badgeColor));
                }
                
                String phone = data.getString("phone", "");
                ((TextView) view.findViewById(R.id.tvID)).setText("ID: " + (phone != null && !phone.isEmpty() ? phone : userId));

                long time = data.getLong("time", 0);
                String status = getLastSeen(time);
                TextView tvStatus = view.findViewById(R.id.tvLastSeen);

                // Reached and Left times
                long reached = data.getLong("reached", 0);
                long left = data.getLong("left", 0);
                TextView tvReached = view.findViewById(R.id.tvReachedTime);
                TextView tvLeft = view.findViewById(R.id.tvLeftTime);

                boolean isSnapshot = "snapshot".equals(userId);

                if (isSnapshot) {
                    if (left == 0) {
                        tvStatus.setVisibility(View.VISIBLE);
                        tvStatus.setText("Live");
                        tvStatus.setTextColor(Color.parseColor("#1CA960"));
                        tvLeft.setVisibility(View.GONE);
                    } else {
                        tvStatus.setVisibility(View.GONE);
                        tvLeft.setVisibility(View.VISIBLE);
                        tvLeft.setText("Left: " + new SimpleDateFormat("hh:mm a", Locale.getDefault()).format(new Date(left)));
                    }

                    if (reached > 0) {
                        tvReached.setVisibility(View.VISIBLE);
                        tvReached.setText("Reached: " + new SimpleDateFormat("hh:mm a", Locale.getDefault()).format(new Date(reached)));
                    } else {
                        tvReached.setVisibility(View.GONE);
                    }
                } else {
                    // Standard Real-time Mode
                    tvStatus.setVisibility(View.VISIBLE);
                    tvStatus.setText(status);
                    tvStatus.setTextColor(Color.parseColor(status.equals("Live") ? "#1CA960" : "#333333"));
                    tvReached.setVisibility(View.GONE);
                    tvLeft.setVisibility(View.GONE);
                }
                
                String pic = data.getString("profilePic");
                ImageView img = view.findViewById(R.id.ivProfilePopup);
                if (pic != null && !pic.isEmpty()) {
                    com.bumptech.glide.Glide.with(requireContext()).load(pic).circleCrop().placeholder(R.drawable.user).dontAnimate()
                            .into(new com.bumptech.glide.request.target.CustomTarget<android.graphics.drawable.Drawable>() {
                                @Override public void onResourceReady(@NonNull android.graphics.drawable.Drawable r, @Nullable com.bumptech.glide.request.transition.Transition<? super android.graphics.drawable.Drawable> t) {
                                    img.setImageDrawable(r);
                                    if (marker.isInfoWindowShown() && !infoWindowImagesLoaded.contains(userId)) {
                                        infoWindowImagesLoaded.add(userId);
                                        marker.showInfoWindow();
                                    }
                                }
                                @Override public void onLoadCleared(@Nullable android.graphics.drawable.Drawable p) {}
                            });
                }
                
                TextView tvAddr = view.findViewById(R.id.tvAddress);
                TextView tvFullAddr = view.findViewById(R.id.tvFullAddress);

                LatLng markerPos = marker.getPosition();
                // Optimization: Round to 4 decimal places (~11m) to avoid redundant lookups for tiny movements
                String cacheKey = String.format(Locale.US, "%.4f,%.4f", markerPos.latitude, markerPos.longitude);
                
                String combinedAddr = addressCache.get(cacheKey);
                if (combinedAddr != null) {
                    // For cost saving, we are using the free Geocoder only.
                    // We just show the full address in the InfoWindow.
                    tvAddr.setVisibility(View.GONE);
                    tvFullAddr.setText(combinedAddr);
                    tvFullAddr.setVisibility(View.VISIBLE);
                } else {
                    tvAddr.setText("Loading location...");
                    tvAddr.setVisibility(View.VISIBLE);
                    tvFullAddr.setVisibility(View.GONE);
                    
                    // Optimization: Disable Places API (false) to eliminate all costs. Use free Geocoder only.
                    LocationUtils.getAddressFromCoords(requireContext(), markerPos.latitude, markerPos.longitude, false, result -> {
                        addressCache.put(cacheKey, result);
                        if (isAdded()) requireActivity().runOnUiThread(() -> { 
                            if (marker.isInfoWindowShown()) marker.showInfoWindow(); 
                        });
                    });
                }
                return view;
            }
        });

        if (ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            mMap.setMyLocationEnabled(false);
        }
        
        mMap.setOnMarkerClickListener(marker -> {
            Bundle data = (Bundle) marker.getTag();
            if (data != null) infoWindowImagesLoaded.remove(data.getString("userId", ""));
            return false;
        });

        if (SearchHelper.pendingSearchPhone != null) { searchUserLocation(SearchHelper.pendingSearchPhone); SearchHelper.pendingSearchPhone = null; }

        boolean isSnapshot = getArguments() != null && getArguments().getBoolean("SNAPSHOT_MODE", false);
        if (isSnapshot) {
            handleSnapshotMarker();
        } else if (viewModel.getUserLocations().getValue() != null) {
            updateMarkersOnMap(viewModel.getUserLocations().getValue());
        }
    }

    private void handleSnapshotMarker() {
        if (mMap == null || getArguments() == null) return;

        double lat = getArguments().getDouble("P_LAT");
        double lng = getArguments().getDouble("P_LNG");
        String name = getArguments().getString("P_NAME");
        String pic = getArguments().getString("P_PIC");
        long reached = getArguments().getLong("P_REACHED");
        long left = getArguments().getLong("P_LEFT");
        String phone = getArguments().getString("P_PHONE");
        String place = getArguments().getString("P_PLACE");
        String fullAddr = getArguments().getString("P_FULL_ADDR");

        if (place != null && !place.isEmpty()) {
            String combined = place;
            if (fullAddr != null && !fullAddr.isEmpty()) {
                combined += ", " + fullAddr;
            }
            addressCache.put("snapshot", combined);
        }

        LatLng pos = new LatLng(lat, lng);
        Marker marker = mMap.addMarker(new MarkerOptions()
                .position(pos)
                .title(name != null ? name : "User"));

        if (marker != null) {
            Bundle tagData = new Bundle();
            tagData.putString("userId", "snapshot");
            tagData.putString("name", name != null ? name : "User");
            tagData.putString("profilePic", pic != null ? pic : "");
            tagData.putLong("time", reached);
            tagData.putLong("reached", reached);
            tagData.putLong("left", left);
            tagData.putString("phone", phone != null ? phone : "");
            tagData.putString("type", "mobile");
            marker.setTag(tagData);

            if (pic != null && !pic.isEmpty()) {
                loadProfileIcon(marker, pic, "snapshot", reached);
            }

            mMap.moveCamera(CameraUpdateFactory.newLatLngZoom(pos, 15f));
            marker.showInfoWindow();
        }
    }

    private void loadMyFriendsAndListen() {
        friendsRef.child(myId).addValueEventListener(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                Set<String> current = new HashSet<>();
                viewModel.startTrackingUser(myId, "Me");
                for (DataSnapshot ds : snapshot.getChildren()) {
                    String uid = ds.getKey();
                    if (uid != null) {
                        current.add(uid);
                        viewModel.startTrackingUser(uid, localCategoryMap.getOrDefault(uid, "Others"));
                    }
                }
                myFriendsList.forEach(uid -> { if (!current.contains(uid)) viewModel.stopTrackingUser(uid); });
                myFriendsList.clear(); myFriendsList.addAll(current);
                
                // If no friends, hide loading immediately after myId is tracked
                if (current.isEmpty() && activeSearchIds.isEmpty()) {
                    if (getActivity() instanceof HomeActivity) {
                        ((HomeActivity) getActivity()).setGlobalLoading(false);
                    }
                }
            }
            @Override public void onCancelled(@NonNull DatabaseError error) {}
        });
    }

    private void searchUserLocation(String input) {
        if (getActivity() instanceof HomeActivity) ((HomeActivity) getActivity()).setGlobalLoading(true);
        activeSearchIds.clear(); 
        if (input.equals(myId)) { activeSearchIds.add(myId); shouldZoomToFit = true; updateMarkersOnMap(viewModel.getUserLocations().getValue()); return; }
        binding.searchCard.setVisibility(View.GONE);
        binding.spinnerCard.setVisibility(View.VISIBLE);
        performUnifiedSearch(input);
    }

    private void performUnifiedSearch(String input) {
        final String cleanInput = input.replaceAll("\\s+", "");
        if (getActivity() instanceof HomeActivity) ((HomeActivity) getActivity()).setGlobalLoading(true);

        if (cleanInput.startsWith("WA_")) {
            // 1. Direct ID Search
            usersRef.child(cleanInput).get().addOnSuccessListener(snapshot -> {
                if (snapshot.exists()) {
                    validateAndProceed(snapshot);
                } else {
                    // Fallback to vehicle search without stopping the loader
                    searchByVehicle(cleanInput);
                }
            }).addOnFailureListener(e -> {
                searchByVehicle(cleanInput);
            });
        } else {
            // 2. Phone Number Search
            String code = com.plestar.wheresapp.common.CountryHelper.detectCountryCode(requireContext());
            final String phoneToSearch = com.plestar.wheresapp.common.CountryHelper.formatPhoneNumber(cleanInput, code);

            com.google.firebase.database.Query searchQuery = usersRef.orderByChild("phone").equalTo(phoneToSearch);
            searchQuery.get().addOnSuccessListener(snapshot -> {
                if (snapshot.exists()) {
                    Map<String, DataSnapshot> filteredResults = new LinkedHashMap<>();
                    for (DataSnapshot child : snapshot.getChildren()) {
                        String userPhone = child.child("phone").getValue(String.class);
                        // STRICT FILTER: Manual verification to stop "Full List" bug
                        if (phoneToSearch.equals(userPhone)) {
                            filteredResults.put(child.getKey(), child);
                        }
                    }

                    if (filteredResults.isEmpty()) {
                        searchByVehicle(cleanInput);
                    } else if (filteredResults.size() > 1) {
                        // Success path: Stop loader so user can pick device
                        if (getActivity() instanceof HomeActivity) ((HomeActivity) getActivity()).setGlobalLoading(false);
                        showDevicePicker(filteredResults);
                    } else {
                        validateAndProceed(filteredResults.values().iterator().next());
                    }
                } else {
                    searchByVehicle(cleanInput);
                }
            }).addOnFailureListener(e -> {
                searchByVehicle(cleanInput);
            });
        }
    }

    private void showDevicePicker(Map<String, DataSnapshot> results) {
        List<String> ids = new ArrayList<>(results.keySet());
        String[] names = new String[ids.size()];

        for (int i = 0; i < ids.size(); i++) {
            DataSnapshot snap = results.get(ids.get(i));
            String type = snap.child("type").getValue(String.class);
            names[i] = snap.child("name").getValue(String.class) + " (" + (type != null ? type : "MOBILE").toUpperCase() + ")";
        }

        new com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext(), R.style.CustomMaterialAlertDialog)
                .setTitle("Select Device to Locate")
                .setItems(names, (dialog, which) -> {
                    if (getActivity() instanceof HomeActivity) ((HomeActivity) getActivity()).setGlobalLoading(true);
                    String targetId = ids.get(which);
                    activeSearchIds.clear(); // Clear previous search so we focus on exactly one
                    activeSearchIds.add(targetId);
                    validateAndProceed(results.get(targetId));
                })
                .setNegativeButton("Cancel", (dialog, which) -> {
                    if (getActivity() instanceof HomeActivity) ((HomeActivity) getActivity()).setGlobalLoading(false);
                })
                .show();
    }

    private void searchByVehicle(String rawInput) {
        String vehicleInput = rawInput.replaceAll("\\s+", "").toUpperCase();
        usersRef.orderByChild("vehicleNumber").equalTo(vehicleInput).addListenerForSingleValueEvent(new ValueEventListener() {
            @Override public void onDataChange(@NonNull DataSnapshot s) {
                if (s.exists()) {
                    for (DataSnapshot c : s.getChildren()) validateAndProceed(c);
                } else {
                    if (rawInput.matches("[+\\d]+")) {
                        Toast.makeText(getContext(), "No account found for this number", Toast.LENGTH_SHORT).show();
                    } else {
                        Toast.makeText(getContext(), "User not found", Toast.LENGTH_SHORT).show();
                    }
                    
                    new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
                        if (getActivity() instanceof HomeActivity) ((HomeActivity) getActivity()).setGlobalLoading(false);
                    }, 3000);
                }
            }
            @Override public void onCancelled(@NonNull DatabaseError e) { if (getActivity() instanceof HomeActivity) ((HomeActivity) getActivity()).setGlobalLoading(false); }
        });
    }

    private void validateAndProceed(DataSnapshot userSnapshot) {
        if (userSnapshot == null) return;
        final String targetId = userSnapshot.getKey();
        if (targetId == null) return;

        // 1. If it's the EXACT same ID, proceed immediately
        if (targetId.equals(myId)) {
            proceedWithZoom(targetId);
            return;
        }

        // 2. Add to active search
        activeSearchIds.add(targetId);

        // 3. GET INITIAL STATE AND THEN LISTEN FOR CHANGES
        usersRef.child(targetId).get().addOnSuccessListener(userSnap -> {
            if (!isAdded() || getContext() == null) return;

            if (!userSnap.exists()) {
                handleAccessError(targetId, "User not found");
                return;
            }

            String privacyMode = userSnap.child("privacy").getValue(String.class);
            if ("public".equals(privacyMode)) {
                proceedWithZoom(targetId);
            } else {
                checkSpecificPermission(targetId);
            }

            // ATTACH REAL-TIME LISTENER AFTER INITIAL FETCH
            usersRef.child(targetId).addValueEventListener(new ValueEventListener() {
                @Override
                public void onDataChange(@NonNull DataSnapshot updatedSnap) {
                    if (!isAdded() || getContext() == null) return;
                    
                    if (!updatedSnap.exists()) {
                        handleAccessError(targetId, "User not found");
                        return;
                    }

                    String updatedPrivacy = updatedSnap.child("privacy").getValue(String.class);
                    if ("public".equals(updatedPrivacy)) {
                        proceedWithZoom(targetId);
                    } else {
                        // Re-evaluate permission if it changed to private
                        checkSpecificPermission(targetId);
                    }
                }
                @Override public void onCancelled(@NonNull DatabaseError error) {}
            });
        });
    }

    private void checkSpecificPermission(String targetId) {
        DatabaseReference hpRef = FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL)
                .getReference("history_privacy").child(targetId).child(myId);

        // PATIENT PRIVACY CHECK: Give it 3 seconds to sync from server before showing Restricted.
        hpRef.addValueEventListener(new ValueEventListener() {
            private boolean isAuthorized = false;
            private final android.os.Handler timeoutHandler = new android.os.Handler(android.os.Looper.getMainLooper());
            private final Runnable timeoutRunnable = () -> {
                if (!isAuthorized) handleAccessError(targetId, "Privacy Restricted: Access not allowed");
            };

            { timeoutHandler.postDelayed(timeoutRunnable, 3000); }

            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                if (!isAdded() || getContext() == null) {
                    hpRef.removeEventListener(this);
                    return;
                }
                
                Boolean authorizedVal = snapshot.getValue(Boolean.class);
                boolean authorizedNow = snapshot.exists() && Boolean.TRUE.equals(authorizedVal);
                
                if (authorizedNow) {
                    isAuthorized = true;
                    timeoutHandler.removeCallbacks(timeoutRunnable);
                    proceedWithZoom(targetId);
                } else {
                    // Fail immediately on false/null result
                    isAuthorized = false;
                    timeoutHandler.removeCallbacks(timeoutRunnable);
                    handleAccessError(targetId, "Privacy Restricted: Access not allowed");
                }
            }
            @Override public void onCancelled(@NonNull DatabaseError error) {
                if (isAdded()) handleAccessError(targetId, "Privacy Restricted: Access not allowed");
            }
        });
    }

    private void handleAccessError(String targetId, String message) {
        if (!isAdded() || getContext() == null) return;
        
        if (activeSearchIds.contains(targetId)) {
            Toast.makeText(getContext(), message, Toast.LENGTH_SHORT).show();
            activeSearchIds.remove(targetId); // Stop trying to locate them
            
            // Force update to reflect state
            if (viewModel.getUserLocations().getValue() != null) {
                updateMarkersOnMap(viewModel.getUserLocations().getValue());
            }
        }
        
        // Increased delay to 3000ms for safety
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
            if (getActivity() instanceof HomeActivity) {
                ((HomeActivity) getActivity()).setGlobalLoading(false);
            }
        }, 3000);
    }

    private void proceedWithZoom(String targetId) {
        if (!isAdded()) return;
        activeSearchIds.add(targetId);
        shouldZoomToFit = true;
        
        // Start tracking so it shows up on map
        viewModel.startTrackingUser(targetId, localCategoryMap.getOrDefault(targetId, "Search"));
        
        if (getActivity() instanceof HomeActivity) {
            ((HomeActivity) getActivity()).setGlobalLoading(true);
        }
        
        // Immediate refresh
        if (viewModel.getUserLocations().getValue() != null) {
            updateMarkersOnMap(viewModel.getUserLocations().getValue());
        }
    }

    private void loadLocalCategories() {
        localCategoryMap.clear();
        SharedPreferences prefs = requireActivity().getSharedPreferences("local_contacts", Context.MODE_PRIVATE);
        Set<String> savedSet = prefs.getStringSet("list", new HashSet<>());
        for (String entry : savedSet) {
            String[] parts = entry.split("\\|");
            if (parts.length >= 2) localCategoryMap.put(parts[0], parts[1]);
        }
    }

    private String getLastSeen(Long time) {
        if (time == null || time <= 0) return "Offline";
        long diff = System.currentTimeMillis() - time;
        if (diff < 600000) return "Live";
        long minutes = diff / 60000;
        if (minutes < 60) return "Offline - "+ minutes + "m ago";
        long hours = minutes / 60;
        if (hours < 24) return "Offline - "+ hours + "h ago";
        return "Offline - "+ (hours / 24) + "d ago";
    }

    @Override public void onDestroyView() {
        super.onDestroyView();
        iconCache.clear();
        if (contactHelper != null) contactHelper.stopFriendSync();
        if (getActivity() instanceof HomeActivity) ((HomeActivity) getActivity()).setGlobalLoading(false);
        binding = null;
    }
}
