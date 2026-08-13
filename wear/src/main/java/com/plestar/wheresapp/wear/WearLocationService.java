package com.plestar.wheresapp.wear;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.location.Address;
import android.location.Geocoder;
import android.location.Location;
import android.os.BatteryManager;
import android.os.Build;
import android.os.IBinder;
import android.util.Log;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.ActivityCompat;
import androidx.core.app.NotificationCompat;
import com.google.android.gms.location.FusedLocationProviderClient;
import com.google.android.gms.location.LocationCallback;
import com.google.android.gms.location.LocationRequest;
import com.google.android.gms.location.LocationResult;
import com.google.android.gms.location.LocationServices;
import com.google.android.gms.location.Priority;
import com.google.firebase.database.ChildEventListener;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;
import com.plestar.wheresapp.common.BuildConfig;
import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;

public class WearLocationService extends Service {
    private FusedLocationProviderClient fusedLocationClient;
    private DatabaseReference rootRef;
    private String userId;
    private LocationCallback locationCallback;
    private ChildEventListener requestListener;
    private boolean isTrackingEnabled = true;

    @Override
    public void onCreate() {
        super.onCreate();
        userId = getSharedPreferences("app", MODE_PRIVATE).getString("uid", "");
        if (userId.isEmpty()) { stopSelf(); return; }

        rootRef = FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL).getReference();
        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this);

        createNotificationChannels();
        startListeningForPrivacy();
        startListeningForRequests();
    }

    private void startListeningForPrivacy() {
        rootRef.child("users").child(userId).child("trackingEnabled").addValueEventListener(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                Boolean enabled = snapshot.getValue(Boolean.class);
                isTrackingEnabled = (enabled == null || enabled);
                if (isTrackingEnabled) {
                    startLocationUpdates();
                } else {
                    stopLocationUpdates();
                }
            }
            @Override public void onCancelled(@NonNull DatabaseError error) {}
        });
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        Notification notification = new NotificationCompat.Builder(this, "wear_location")
                .setContentTitle("WheresApp Tracking")
                .setSmallIcon(android.R.drawable.ic_menu_mylocation)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setOngoing(true)
                .build();

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(100, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
        } else {
            startForeground(100, notification);
        }

        return START_STICKY;
    }

    private void startLocationUpdates() {
        if (!isTrackingEnabled) return;
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return;
        if (locationCallback != null) return; // Already running

        LocationRequest locationRequest = new LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 10000)
                .setMinUpdateIntervalMillis(5000)
                .setMaxUpdateDelayMillis(15000)
                .build();

        locationCallback = new LocationCallback() {
            @Override
            public void onLocationResult(@NonNull LocationResult locationResult) {
                Location location = locationResult.getLastLocation();
                if (location != null) saveLocation(location);
            }
        };
        fusedLocationClient.requestLocationUpdates(locationRequest, locationCallback, null);
    }

    private void stopLocationUpdates() {
        if (locationCallback != null) {
            fusedLocationClient.removeLocationUpdates(locationCallback);
            locationCallback = null;
        }
    }

    private void saveLocation(Location location) {
        if (!isTrackingEnabled) return;

        BatteryManager bm = (BatteryManager) getSystemService(BATTERY_SERVICE);
        int battery = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
        float speedKmH = (location.getSpeed() * 3.6f);
        long now = System.currentTimeMillis();

        HashMap<String, Object> updates = new HashMap<>();
        updates.put("latitude", location.getLatitude());
        updates.put("longitude", location.getLongitude());
        updates.put("lastUpdated", now);
        updates.put("battery", battery);
        updates.put("speed", speedKmH);
        updates.put("type", "wear");

        if (com.google.firebase.auth.FirebaseAuth.getInstance().getCurrentUser() != null) {
            updates.put("authUid", com.google.firebase.auth.FirebaseAuth.getInstance().getCurrentUser().getUid());
        }

        // CRITICAL COST FIX: Stop geocoding on the watch. Mobile app handles addresses.
        rootRef.child("users").child(userId).updateChildren(updates);
        rootRef.child("user_routes").child(userId).child(String.valueOf(now)).setValue(updates);
    }

    private void startListeningForRequests() {
        if (requestListener != null) return;
        requestListener = new ChildEventListener() {
            @Override
            public void onChildAdded(@NonNull DataSnapshot snapshot, @Nullable String previousChildName) { checkRequest(snapshot); }
            @Override
            public void onChildChanged(@NonNull DataSnapshot snapshot, @Nullable String previousChildName) { checkRequest(snapshot); }
            private void checkRequest(DataSnapshot snapshot) {
                String status = snapshot.child("status").getValue(String.class);
                Boolean notified = snapshot.child("notified_wear").getValue(Boolean.class);
                if ("pending".equals(status) && (notified == null || !notified)) {
                    String fromName = snapshot.child("fromName").getValue(String.class);
                    showRequestNotification(fromName != null ? fromName : "Someone");
                    snapshot.getRef().child("notified_wear").setValue(true);
                }
            }
            @Override public void onChildRemoved(@NonNull DataSnapshot snapshot) {}
            @Override public void onChildMoved(@NonNull DataSnapshot snapshot, @Nullable String previousChildName) {}
            @Override public void onCancelled(@NonNull DatabaseError error) {}
        };
        rootRef.child("friend_requests").child(userId).addChildEventListener(requestListener);
    }

    private void showRequestNotification(String fromName) {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        
        Intent intent = new Intent(this, WearHomeActivity.class);
        intent.putExtra("OPEN_PAGE", "REQUESTS");
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(this, 201, intent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        
        Notification n = new NotificationCompat.Builder(this, "requests")
                .setContentTitle("New Friend Request")
                .setContentText(fromName + " wants to connect")
                .setSmallIcon(android.R.drawable.ic_menu_mylocation)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setContentIntent(pi)
                .setAutoCancel(true)
                .build();
        nm.notify(201, n);
    }

    private void createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) {
                NotificationChannel trackChannel = new NotificationChannel("wear_location", "Tracking", NotificationManager.IMPORTANCE_LOW);
                nm.createNotificationChannel(trackChannel);

                NotificationChannel reqChannel = new NotificationChannel("requests", "Friend Requests", NotificationManager.IMPORTANCE_HIGH);
                reqChannel.enableVibration(true);
                nm.createNotificationChannel(reqChannel);
            }
        }
    }

    @Override
    public void onDestroy() {
        stopLocationUpdates();
        if (requestListener != null) rootRef.child("friend_requests").child(userId).removeEventListener(requestListener);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }
}
