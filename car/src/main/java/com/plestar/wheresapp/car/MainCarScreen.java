package com.plestar.wheresapp.car;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.location.LocationManager;
import android.os.Build;
import android.provider.Settings;
import androidx.annotation.NonNull;
import androidx.car.app.CarContext;
import androidx.car.app.Screen;
import androidx.car.app.model.Action;
import androidx.car.app.model.CarColor;
import androidx.car.app.model.ItemList;
import androidx.car.app.model.ListTemplate;
import androidx.car.app.model.MessageTemplate;
import androidx.car.app.model.ParkedOnlyOnClickListener;
import androidx.car.app.model.Row;
import androidx.car.app.model.Template;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;
import com.plestar.wheresapp.CarPrivacyScreen;
import com.plestar.wheresapp.common.BuildConfig;
import java.util.ArrayList;
import java.util.List;

public class MainCarScreen extends Screen {
    private String myId;
    private boolean mTrackingEnabled = true;

    public MainCarScreen(@NonNull CarContext carContext) {
        super(carContext);
        myId = getCarContext().getSharedPreferences("car_prefs", Context.MODE_PRIVATE).getString("uid", null);
        if (myId != null) {
            fetchData();
            checkDeviceSession(); // New Security Check
            if (hasForegroundPermissions() && hasBackgroundPermission() && isLocationEnabled()) {
                startTrackingService();
            }
        }
    }

    private void checkDeviceSession() {
        String localDeviceId = getCarContext().getSharedPreferences("car_prefs", Context.MODE_PRIVATE).getString("device_id", "");
        
        FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL)
                .getReference("users").child(myId).child("deviceId")
                .addValueEventListener(new ValueEventListener() {
                    @Override
                    public void onDataChange(@NonNull DataSnapshot snapshot) {
                        String remoteDeviceId = snapshot.getValue(String.class);
                        if (remoteDeviceId != null && !remoteDeviceId.isEmpty() && !remoteDeviceId.equals(localDeviceId)) {
                            handleForcedLogout();
                        }
                    }
                    @Override public void onCancelled(@NonNull DatabaseError error) {}
                });
    }

    private void handleForcedLogout() {
        getScreenManager().push(new Screen(getCarContext()) {
            @NonNull
            @Override
            public Template onGetTemplate() {
                return new MessageTemplate.Builder("Your account has been logged in on another device. You have been logged out from this car profile.")
                        .setTitle("Security Alert")
                        .setHeaderAction(Action.APP_ICON)
                        .addAction(new Action.Builder()
                                .setTitle("OK")
                                .setBackgroundColor(CarColor.PRIMARY)
                                .setOnClickListener(ParkedOnlyOnClickListener.create(() -> {
                                    performLogoutAction();
                                }))
                                .build())
                        .build();
            }
        });
    }

    private void performLogoutAction() {
        // Clear Local Data
        getCarContext().getSharedPreferences("car_prefs", Context.MODE_PRIVATE).edit().clear().apply();
        
        // Stop Tracking
        Intent intent = new Intent(getCarContext(), CarLocationService.class);
        getCarContext().stopService(intent);

        // Redirect to Onboarding
        getScreenManager().popToRoot();
        getScreenManager().push(new CarOnboardingScreen(getCarContext()));
    }

    private boolean hasForegroundPermissions() {
        boolean hasFine = getCarContext().checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        boolean hasNotification = true;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            hasNotification = getCarContext().checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
        }
        return hasFine && hasNotification;
    }

    private boolean hasBackgroundPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return getCarContext().checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED;
        }
        return true;
    }

    private boolean isLocationEnabled() {
        LocationManager lm = (LocationManager) getCarContext().getSystemService(Context.LOCATION_SERVICE);
        try {
            return lm != null && lm.isProviderEnabled(LocationManager.GPS_PROVIDER);
        } catch (Exception e) {
            return false;
        }
    }

    private void startTrackingService() {
        Intent intent = new Intent(getCarContext(), CarLocationService.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            getCarContext().startForegroundService(intent);
        } else {
            getCarContext().startService(intent);
        }
    }

    private void fetchData() {
        DatabaseReference db = FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL).getReference();
        
        db.child("users").child(myId).child("trackingEnabled").addValueEventListener(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                Boolean enabled = snapshot.getValue(Boolean.class);
                mTrackingEnabled = enabled == null || enabled;
                invalidate();
            }
            @Override public void onCancelled(@NonNull DatabaseError error) {}
        });
    }

    @NonNull
    @Override
    public Template onGetTemplate() {
        if (!hasForegroundPermissions()) {
            return new MessageTemplate.Builder("WheresApp needs location and notification permissions. Please ensure your car is in Park (P) to grant them.")
                    .setTitle("Permissions Required")
                    .setHeaderAction(Action.APP_ICON)
                    .addAction(new Action.Builder()
                            .setTitle("Grant Permissions")
                            .setOnClickListener(ParkedOnlyOnClickListener.create(() -> {
                                List<String> permissions = new ArrayList<>();
                                permissions.add(Manifest.permission.ACCESS_FINE_LOCATION);
                                permissions.add(Manifest.permission.ACCESS_COARSE_LOCATION);
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    permissions.add(Manifest.permission.POST_NOTIFICATIONS);
                                }
                                getCarContext().requestPermissions(permissions, (granted, rejected) -> invalidate());
                            }))
                            .build())
                    .build();
        }

        if (!hasBackgroundPermission()) {
            return new MessageTemplate.Builder("To keep tracking when the screen is off, please set location to 'Allow all the time'. (Ensure Parked)")
                    .setTitle("Background Location")
                    .setHeaderAction(Action.APP_ICON)
                    .addAction(new Action.Builder()
                            .setTitle("Grant Always")
                            .setOnClickListener(ParkedOnlyOnClickListener.create(() -> {
                                List<String> permissions = new ArrayList<>();
                                permissions.add(Manifest.permission.ACCESS_BACKGROUND_LOCATION);
                                getCarContext().requestPermissions(permissions, (granted, rejected) -> invalidate());
                            }))
                            .build())
                    .build();
        }

        if (!isLocationEnabled()) {
            return new MessageTemplate.Builder("GPS is turned off. Please enable it for live tracking.")
                    .setTitle("Location Disabled")
                    .setHeaderAction(Action.APP_ICON)
                    .addAction(new Action.Builder()
                            .setTitle("Turn On GPS")
                            .setOnClickListener(ParkedOnlyOnClickListener.create(() -> {
                                getCarContext().startActivity(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                            }))
                            .build())
                    .build();
        }

        ItemList.Builder listBuilder = new ItemList.Builder();
        
        listBuilder.addItem(new Row.Builder()
                .setTitle("Car ID: " + (myId != null ? myId : "..."))
                .addText(mTrackingEnabled ? "Live Sharing: ACTIVE" : "Live Sharing: PAUSED")
                .build());

        listBuilder.addItem(new Row.Builder()
                .setTitle("Share Connection ID")
                .addText("Let others track this car by sharing your ID")
                .setOnClickListener(ParkedOnlyOnClickListener.create(this::shareCarId))
                .addAction(new Action.Builder()
                        .setTitle("Share")
                        .setBackgroundColor(CarColor.PRIMARY)
                        .setOnClickListener(ParkedOnlyOnClickListener.create(this::shareCarId))
                        .build())
                .build());

        listBuilder.addItem(new Row.Builder()
                .setTitle("Connection Requests")
                .addText("Manage who wants to follow this car")
                .setOnClickListener(ParkedOnlyOnClickListener.create(() -> getScreenManager().push(new CarRequestsScreen(getCarContext(), myId))))
                .addAction(new Action.Builder()
                        .setTitle("View")
                        .setBackgroundColor(CarColor.PRIMARY)
                        .setOnClickListener(ParkedOnlyOnClickListener.create(() -> getScreenManager().push(new CarRequestsScreen(getCarContext(), myId))))
                        .build())
                .build());

        listBuilder.addItem(new Row.Builder()
                .setTitle("Privacy & Security")
                .addText("Enable or Disable tracking")
                .setOnClickListener(ParkedOnlyOnClickListener.create(() -> getScreenManager().push(new CarPrivacyScreen(getCarContext(), myId, mTrackingEnabled))))
                .addAction(new Action.Builder()
                        .setTitle("Manage")
                        .setBackgroundColor(CarColor.PRIMARY)
                        .setOnClickListener(ParkedOnlyOnClickListener.create(() -> getScreenManager().push(new CarPrivacyScreen(getCarContext(), myId, mTrackingEnabled))))
                        .build())
                .build());

        listBuilder.addItem(new Row.Builder()
                .setTitle("Delete Account")
                .addText("Permanently remove this car's tracking profile")
                .setOnClickListener(ParkedOnlyOnClickListener.create(this::showDeleteConfirmation))
                .build());

        return new ListTemplate.Builder()
                .setTitle("WheresApp: Live Tracker & POI")
                .setSingleList(listBuilder.build())
                .setHeaderAction(Action.APP_ICON)
                .build();
    }

    private void shareCarId() {
        if (myId == null) return;
        String shareText = "Track my car on WheresApp!\nCar ID: " + myId;
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_TEXT, shareText);
        getCarContext().startActivity(Intent.createChooser(intent, "Share Car ID").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    private void showDeleteConfirmation() {
        getScreenManager().push(new Screen(getCarContext()) {
            private boolean mDeleting = false;

            @NonNull
            @Override
            public Template onGetTemplate() {
                if (mDeleting) {
                    return new MessageTemplate.Builder("Deleting account and wiping data...")
                            .setLoading(true)
                            .setTitle("Please Wait")
                            .build();
                }

                return new MessageTemplate.Builder("Are you sure you want to delete this car's account? All tracking data will be permanently removed.")
                        .setTitle("Delete Account")
                        .setHeaderAction(Action.BACK)
                        .addAction(new Action.Builder()
                                .setTitle("Permanently Delete")
                                .setBackgroundColor(androidx.car.app.model.CarColor.RED)
                                .setOnClickListener(ParkedOnlyOnClickListener.create(() -> {
                                    if (myId == null || myId.isEmpty()) {
                                        getScreenManager().pop();
                                        return;
                                    }

                                    mDeleting = true;
                                    invalidate();

                                    com.plestar.wheresapp.common.UserHelper.deleteUserCompletely(myId, new com.plestar.wheresapp.common.UserHelper.OnComplete() {
                                        @Override
                                        public void onFinished() {
                                            getCarContext().getSharedPreferences("car_prefs", Context.MODE_PRIVATE).edit().clear().apply();
                                            getCarContext().getSharedPreferences("app", Context.MODE_PRIVATE).edit().clear().apply();
                                            getCarContext().getSharedPreferences("tracking_cache", Context.MODE_PRIVATE).edit().clear().apply();

                                            getCarContext().stopService(new Intent(getCarContext(), CarLocationService.class));
                                            getScreenManager().popToRoot();
                                            getScreenManager().push(new CarOnboardingScreen(getCarContext()));
                                        }

                                        @Override
                                        public void onFailed(String error) {
                                            mDeleting = false;
                                            invalidate();
                                        }
                                    });
                                }))
                                .build())
                        .build();
            }
        });
    }
}
