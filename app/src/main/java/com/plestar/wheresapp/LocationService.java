package com.plestar.wheresapp;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.location.Address;
import android.location.Geocoder;
import android.location.Location;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.util.Log;
import android.graphics.Bitmap;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.ActivityCompat;
import androidx.core.app.NotificationCompat;

import com.plestar.wheresapp.common.RoutePoint;
import com.bumptech.glide.Glide;
import com.bumptech.glide.request.target.CustomTarget;
import com.bumptech.glide.request.transition.Transition;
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
import com.google.firebase.database.Query;
import com.google.firebase.database.ValueEventListener;

import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class LocationService extends Service {
    private FusedLocationProviderClient fusedLocationClient;
    private DatabaseReference databaseReference;
    private String userId;
    private Location lastSavedLocation = null;
    private DatabaseReference alertsRef;
    private final Handler alertHandler = new Handler(Looper.getMainLooper());
    private final HashMap<String, ValueEventListener> targetListeners = new HashMap<>();
    private final HashMap<String, ContactAlert> activeAlerts = new HashMap<>();
    private final HashMap<String, Long> lastTimeNotified = new HashMap<>();
    private final HashMap<String, Location> lastLocationNotified = new HashMap<>();
    private final HashMap<String, Boolean> isCurrentlyAtLandmark = new HashMap<>();
    private LocationCallback locationCallback;
    private final Map<String, Long> lastProcessedTimestamp = new HashMap<>();
    private final Map<String, String> targetNames = new HashMap<>();
    private final Map<String, String> targetRelations = new HashMap<>();
    private final Map<String, String> targetPics = new HashMap<>();
    private final HashMap<String, Boolean> isCurrentlyOverSpeed = new HashMap<>();
    private final HashMap<String, Boolean> isBatteryLowNotified = new HashMap<>();
    private final HashMap<String, Integer> geofenceOutCount = new HashMap<>();
    private ContactAlert globalAlert;
    private final Set<String> friendIds = new HashSet<>();
    private final Set<String> monitoredUsers = new HashSet<>();
    private final ExecutorService serviceExecutor = Executors.newSingleThreadExecutor();
    private String lastRouteKey = null;
    private long lastCleanupTime = 0;
    private HandlerThread locationThread;
    private ChildEventListener incomingRequestsListener;
    private Query outgoingQuery;
    private ChildEventListener outgoingRequestsListener;
    private DatabaseReference reqRef;
    private final HashMap<String, Boolean> friendshipCache = new HashMap<>();
    private final HashMap<String, ValueEventListener> friendshipListeners = new HashMap<>();
    private final HashMap<String, ValueEventListener> deletionListeners = new HashMap<>();
    private PowerManager.WakeLock wakeLock;

    // Optimization Tracking
    private long lastStationaryWriteTime = 0;
    private int lastStationaryBattery = -1;
    private Location lastGeocodedLocation = null;
    private long lastGeocodeTime = 0;
    private final HashMap<String, Long> zoneEntryTime = new HashMap<>();
    private String lastCity = null;
    private String lastState = null;
    private ValueEventListener sessionListener;
    private final Handler heartbeatHandler = new Handler(Looper.getMainLooper());
    private final Runnable heartbeatRunnable = new Runnable() {
        @Override
        public void run() {
            if (userId != null && !userId.isEmpty()) {
                Log.d("LocationService", "Stationary Heartbeat: Force updating lastUpdated");
                updateLastSeenOnly();
            }
            heartbeatHandler.postDelayed(this, 420000); // 7 minutes
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        userId = getSharedPreferences("app", MODE_PRIVATE).getString("user_id", "");

        FirebaseDatabase db = FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL);
        databaseReference = db.getReference("users");
        alertsRef = db.getReference("alerts").child(userId);
        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this);

        createNotificationChannel();

        PowerManager powerManager = (PowerManager) getSystemService(POWER_SERVICE);
        if (powerManager != null) {
            wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "WheresApp:LocationWakeLock");
            wakeLock.acquire(10*60*1000L /*10 minutes max at once, or manage per cycle*/);
        }

        startLocationUpdates();
        startMonitoringAlerts();
        startListeningForPrivacyAlerts();
        startListeningForFriendRequests();
        startBackgroundAlertTimer();
        startSessionSecurityMonitor();
        startMonitoringContactDeletion();
        startStationaryHeartbeat();
    }

    private void startStationaryHeartbeat() {
        heartbeatHandler.removeCallbacks(heartbeatRunnable);
        heartbeatHandler.postDelayed(heartbeatRunnable, 420000); // Start first pulse in 7 mins
    }

    private void startMonitoringContactDeletion() {
        SharedPreferences lp = getSharedPreferences("local_contacts", MODE_PRIVATE);
        
        // Use a listener to detect when the local list changes (e.g. user adds someone)
        lp.registerOnSharedPreferenceChangeListener((prefs, key) -> {
            if ("list".equals(key)) {
                syncDeletionListeners();
            }
        });
        
        syncDeletionListeners();
    }

    private void syncDeletionListeners() {
        SharedPreferences lp = getSharedPreferences("local_contacts", MODE_PRIVATE);
        Set<String> savedSet = lp.getStringSet("list", new HashSet<>());
        Set<String> currentIds = new HashSet<>();
        
        for (String entry : savedSet) {
            String[] parts = entry.split("\\|");
            if (parts.length >= 3) {
                String id = parts[0];
                String name = parts[2];
                currentIds.add(id);
                String existingName = targetNames.get(id);
                if (existingName == null || existingName.equals(id)) {
                    targetNames.put(id, name != null ? name : id);
                }
            }
        }

        // Remove listeners for IDs no longer in our list
        Iterator<Map.Entry<String, ValueEventListener>> it = deletionListeners.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, ValueEventListener> entry = it.next();
            if (!currentIds.contains(entry.getKey())) {
                databaseReference.child(entry.getKey()).removeEventListener(entry.getValue());
                it.remove();
            }
        }

        // Add listeners for new IDs
        for (String id : currentIds) {
            if (!deletionListeners.containsKey(id) && !id.equals(userId)) {
                ValueEventListener listener = new ValueEventListener() {
                    @Override
                    public void onDataChange(@NonNull DataSnapshot snapshot) {
                        if (!snapshot.exists() || !snapshot.hasChild("name")) {
                            handleContactDeleted(id);
                        }
                    }
                    @Override public void onCancelled(@NonNull DatabaseError error) {}
                };
                databaseReference.child(id).addValueEventListener(listener);
                deletionListeners.put(id, listener);
            }
        }
    }

    private void handleContactDeleted(String deletedId) {
        String name = targetNames.getOrDefault(deletedId, "A contact");
        
        // 1. Show System Notification
        saveAndShowNotification(deletedId, "Account Deleted", 
                name + " has removed their WheresApp account. They have been removed from your list.", 
                "account_deleted", 100 + deletedId.hashCode(), null, System.currentTimeMillis(), null);

        // 2. Remove locally
        SharedPreferences lp = getSharedPreferences("local_contacts", MODE_PRIVATE);
        Set<String> savedSet = lp.getStringSet("list", new HashSet<>());
        Set<String> newSet = new HashSet<>();
        for (String entry : savedSet) {
            if (!entry.startsWith(deletedId + "|")) {
                newSet.add(entry);
            }
        }
        lp.edit().putStringSet("list", newSet).apply();

        // 3. Cleanup Firebase links
        FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL).getReference("friends")
                .child(userId).child(deletedId).removeValue();
        
        // 4. Remove the listener to stop monitoring this ID
        ValueEventListener listener = deletionListeners.remove(deletedId);
        if (listener != null) {
            databaseReference.child(deletedId).removeEventListener(listener);
        }
    }

    private void startSessionSecurityMonitor() {
        if (userId == null || userId.isEmpty()) return;
        
        String localDeviceId = getSharedPreferences("app", MODE_PRIVATE).getString("device_id", "");
        DatabaseReference userRef = FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL)
                .getReference("users").child(userId);
        
        sessionListener = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                // Check 1: Explicit logout flag (Immediate priority)
                Boolean loggedOutElsewhere = snapshot.child("loggedOutElsewhere").getValue(Boolean.class);
                if (Boolean.TRUE.equals(loggedOutElsewhere)) {
                    triggerSecurityLogout();
                    return;
                }

                // Check 2: Device ID mismatch (Physical binding check)
                String remoteId = snapshot.child("deviceId").getValue(String.class);
                if (remoteId != null && !remoteId.isEmpty() && !remoteId.equals(localDeviceId)) {
                    triggerSecurityLogout();
                }
            }
            @Override public void onCancelled(@NonNull DatabaseError error) {}
        };
        userRef.addValueEventListener(sessionListener);
    }

    private void triggerSecurityLogout() {
        // 1. Show persistent system notification
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        NotificationCompat.Builder b = new NotificationCompat.Builder(this, "ALERT_CHANNEL")
                .setSmallIcon(R.drawable.megaphone)
                .setContentTitle("Security Alert")
                .setContentText("Logged in on another device. This session has been terminated.")
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(false)
                .setOngoing(true);
        
        nm.notify(999, b.build());

        // 2. Kill local data
        getSharedPreferences("app", MODE_PRIVATE).edit().clear().apply();
        getSharedPreferences("local_contacts", MODE_PRIVATE).edit().clear().apply();

        // 3. Stop everything and suicide
        stopEverythingAndKill();
    }

    interface AddressCallback {
        void onAddressFound(String address);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        Notification notification = createNotification();
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
            } else {
                startForeground(1, notification);
            }
        } catch (Exception e) {
            Log.e("LocationService", "Failed to start foreground: " + e.getMessage());
            // If we can't start foreground, the service is useless, stop it.
            stopSelf();
            return START_NOT_STICKY;
        }

        if (intent != null && "STOP_SERVICE".equals(intent.getAction())) {
            stopEverythingAndKill();
            return START_NOT_STICKY;
        }
        return START_STICKY;
    }

    private void stopEverythingAndKill() {
        if (fusedLocationClient != null && locationCallback != null) {
            fusedLocationClient.removeLocationUpdates(locationCallback);
        }
        for (String key : targetListeners.keySet()) {
            databaseReference.child(key).removeEventListener(targetListeners.get(key));
        }

        targetListeners.clear();
        activeAlerts.clear();
        lastTimeNotified.clear();
        lastLocationNotified.clear();
        isCurrentlyAtLandmark.clear();
        alertHandler.removeCallbacksAndMessages(null);
        heartbeatHandler.removeCallbacksAndMessages(null);

        if (userId != null && !userId.isEmpty()) {
            databaseReference.child(userId).child("lastUpdated").setValue(0L);
        }
        stopForeground(true);
        stopSelf();
    }

    private void startLocationUpdates() {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED)
            return;
        if (locationCallback != null) {
            fusedLocationClient.removeLocationUpdates(locationCallback);
        }

        // Modernized LocationRequest (Battery Optimized)
        LocationRequest locationRequest = new LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 10000)
                .setMinUpdateIntervalMillis(5000)
                .setMaxUpdateDelayMillis(15000) // Allow batching for better battery life
                .build();

        locationCallback = new LocationCallback() {
            @Override
            public void onLocationResult(@NonNull LocationResult locationResult) {
                Location location = locationResult.getLastLocation();
                if (location == null || userId.isEmpty()) return;

                long now = System.currentTimeMillis();
                boolean hasMoved = lastSavedLocation != null && location.distanceTo(lastSavedLocation) > 10;

                if (lastSavedLocation != null && !hasMoved) {
                    updateLastSeenOnly();
                    return;
                }

                location.setTime(now);
                lastSavedLocation = location;
                saveFullLocationUpdate(location);
                cleanupOldRoutesThrottled();
            }
        };

        locationThread = new HandlerThread("LocationThread");
        locationThread.start();
        Looper looper = locationThread.getLooper();
        fusedLocationClient.requestLocationUpdates(locationRequest, locationCallback, looper);
    }

    private void saveFullLocationUpdate(Location location) {
        BatteryManager bm = (BatteryManager) getSystemService(BATTERY_SERVICE);
        int batteryLevel = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
        float speedKmH = (location.getSpeed() * 3.6f);

        HashMap<String, Object> map = new HashMap<>();
        map.put("latitude", location.getLatitude());
        map.put("longitude", location.getLongitude());
        map.put("lastUpdated", System.currentTimeMillis());
        map.put("speed", speedKmH);
        map.put("battery", batteryLevel);

        // SECURITY FIX: Link custom ID to real Firebase Auth ID
        if (com.google.firebase.auth.FirebaseAuth.getInstance().getCurrentUser() != null) {
            map.put("authUid", com.google.firebase.auth.FirebaseAuth.getInstance().getCurrentUser().getUid());
        }

        serviceExecutor.execute(() -> {
            long now = System.currentTimeMillis();
            boolean needsGeocode = lastGeocodedLocation == null ||
                    location.distanceTo(lastGeocodedLocation) > 10 ||
                    (now - lastGeocodeTime > 600000); // 10 minutes

            if (needsGeocode) {
                try {
                    Geocoder geocoder = new Geocoder(this, Locale.getDefault());
                    List<Address> list = geocoder.getFromLocation(location.getLatitude(), location.getLongitude(), 1);
                    if (list != null && !list.isEmpty()) {
                        lastCity = list.get(0).getLocality();
                        lastState = list.get(0).getAdminArea();
                        lastGeocodedLocation = location;
                        lastGeocodeTime = now;
                    }
                } catch (IOException ignored) {}
            }

            if (lastCity != null) map.put("city", lastCity);
            if (lastState != null) map.put("state", lastState);

            databaseReference.child(userId).updateChildren(map);
            String newKey = String.valueOf(System.currentTimeMillis());
            lastRouteKey = newKey;
            FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL)
                    .getReference("user_routes")
                    .child(userId)
                    .child(newKey)
                    .setValue(map);
        });
    }

    private void updateLastSeenOnly() {
        long now = System.currentTimeMillis();
        BatteryManager bm = (BatteryManager) getSystemService(BATTERY_SERVICE);
        int batteryLevel = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);

        // THROTTLE: Only write to Firebase if stationary for 5 minutes OR battery changed > 2%
        if (now - lastStationaryWriteTime < 300000 && Math.abs(batteryLevel - lastStationaryBattery) < 2) {
            return;
        }

        lastStationaryWriteTime = now;
        lastStationaryBattery = batteryLevel;

        HashMap<String, Object> map = new HashMap<>();
        map.put("lastUpdated", now);
        map.put("battery", batteryLevel);
        map.put("speed", 0);

        if (com.google.firebase.auth.FirebaseAuth.getInstance().getCurrentUser() != null) {
            map.put("authUid", com.google.firebase.auth.FirebaseAuth.getInstance().getCurrentUser().getUid());
        }

        databaseReference.child(userId).updateChildren(map);
        if (lastRouteKey != null) {
            FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL)
                    .getReference("user_routes").child(userId).child(lastRouteKey)
                    .updateChildren(map);
        }
    }

    private void cleanupOldRoutesThrottled() {
        long now = System.currentTimeMillis();
        if (now - lastCleanupTime < 3600000L) return;
        lastCleanupTime = now;
        cleanupOldRoutes();
    }

    private void cleanupOldRoutes() {
        long cutoff = System.currentTimeMillis() - (30L * 24 * 60 * 60 * 1000);
        FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL)
                .getReference("user_routes")
                .child(userId)
                .orderByKey()
                .endAt(String.valueOf(cutoff))
                .addListenerForSingleValueEvent(new ValueEventListener() {
                    @Override
                    public void onDataChange(@NonNull DataSnapshot snapshot) {
                        for (DataSnapshot child : snapshot.getChildren()) {
                            child.getRef().removeValue();
                        }
                    }
                    @Override
                    public void onCancelled(@NonNull DatabaseError error) {}
                });
    }

    private void startBackgroundAlertTimer() {
        alertHandler.removeCallbacksAndMessages(null);
        alertHandler.postDelayed(new Runnable() {
            @Override
            public void run() {
                trimMemoryFootprint();
                if (!activeAlerts.isEmpty()) {
                    long now = System.currentTimeMillis();
                    for (String targetId : activeAlerts.keySet()) {
                        ContactAlert alert = activeAlerts.get(targetId);
                        Long lastSeenVal = lastProcessedTimestamp.get(targetId);
                        long lastSeen = (lastSeenVal != null) ? lastSeenVal : now;

                        FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL)
                                .getReference("user_routes")
                                .child(targetId)
                                .orderByKey()
                                .startAt(String.valueOf(lastSeen + 1))
                                .get().addOnSuccessListener(routeSnapshot -> {
                                    if (routeSnapshot.exists()) {
                                        processRouteSnapshot(targetId, routeSnapshot, alert);
                                    } else {
                                        checkStationaryTimeAlert(targetId, alert);
                                    }
                                });
                    }
                }
                alertHandler.postDelayed(this, 60000);
            }
        }, 30000);
    }

    private void checkStationaryTimeAlert(String targetId, ContactAlert alert) {
        databaseReference.child(targetId).get().addOnSuccessListener(snapshot -> {
            Double lat = snapshot.child("latitude").getValue(Double.class);
            Double lng = snapshot.child("longitude").getValue(Double.class);
            Long lastUpdatedVal = snapshot.child("lastUpdated").getValue(Long.class);

            if (lat != null && lng != null && lastUpdatedVal != null) {
                long lastUpdated = lastUpdatedVal;
                Long lastSeenVal = lastProcessedTimestamp.get(targetId);
                long lastSeen = (lastSeenVal != null) ? lastSeenVal : 0L;
                boolean skipMovementAlerts = (lastUpdated <= lastSeen);

                RoutePoint stationaryPoint = new RoutePoint();
                stationaryPoint.latitude = lat;
                stationaryPoint.longitude = lng;
                stationaryPoint.lastUpdated = lastUpdated;
                
                Float speedVal = snapshot.child("speed").getValue(Float.class);
                stationaryPoint.speed = (speedVal != null) ? speedVal : 0f;
                
                Integer battVal = snapshot.child("battery").getValue(Integer.class);
                stationaryPoint.battery = (battVal != null) ? battVal : 100;
                
                String privacy = snapshot.child("privacy").getValue(String.class);
                processPointWithPrivacy(targetId, stationaryPoint, privacy != null ? privacy : "public", alert, skipMovementAlerts);
                if (lastUpdated > lastSeen) {
                    lastProcessedTimestamp.put(targetId, lastUpdated);
                }
            }
        });
    }

    private void processRouteSnapshot(String targetId, DataSnapshot routeSnapshot, ContactAlert alert) {
        databaseReference.child(targetId).child("privacy").get().addOnSuccessListener(pSnap -> {
            String privacy = pSnap.getValue(String.class) != null ? pSnap.getValue(String.class) : "public";
            for (DataSnapshot ds : routeSnapshot.getChildren()) {
                RoutePoint p = ds.getValue(RoutePoint.class);
                if (p != null) {
                    Long lastSeenVal = lastProcessedTimestamp.get(targetId);
                    long lastSeen = (lastSeenVal != null) ? lastSeenVal : 0L;
                    if (p.lastUpdated > lastSeen) {
                        lastProcessedTimestamp.put(targetId, p.lastUpdated);
                        processPointWithPrivacy(targetId, p, privacy, alert, false);
                    }
                }
            }
        });
    }

    private void startMonitoringAlerts() {
        DatabaseReference friendsRef = FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL).getReference("friends").child(userId);
        
        // Listen for global alert settings
        alertsRef.child("global_settings").addValueEventListener(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                globalAlert = snapshot.getValue(ContactAlert.class);
                rebuildActiveAlerts();
            }
            @Override public void onCancelled(@NonNull DatabaseError error) {}
        });

        // Listen for all friends to apply global alerts to them
        friendsRef.addValueEventListener(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                friendIds.clear();
                for (DataSnapshot friendSnap : snapshot.getChildren()) {
                    if ("Friends".equals(friendSnap.getValue(String.class))) {
                        friendIds.add(friendSnap.getKey());
                    }
                }
                rebuildActiveAlerts();
            }
            @Override public void onCancelled(@NonNull DatabaseError error) {}
        });
    }

    private void rebuildActiveAlerts() {
        if (globalAlert == null) {
            stopAllTargetListeners();
            activeAlerts.clear();
            monitoredUsers.clear();
            return;
        }

        // Remove users no longer in friend list
        Iterator<String> it = activeAlerts.keySet().iterator();
        while (it.hasNext()) {
            String targetId = it.next();
            if (!friendIds.contains(targetId)) {
                it.remove();
                monitoredUsers.remove(targetId);
                // Stop friendship listener
                ValueEventListener fl = friendshipListeners.get(targetId);
                if (fl != null) {
                    FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL).getReference("friends")
                            .child(targetId).child(userId).removeEventListener(fl);
                    friendshipListeners.remove(targetId);
                }
            }
        }

        // Add or update friends
        for (String friendId : friendIds) {
            activeAlerts.put(friendId, globalAlert);
            if (!monitoredUsers.contains(friendId)) {
                monitoredUsers.add(friendId);
                monitorTargetUser(friendId, globalAlert);
            }
        }
    }

    private void monitorTargetUser(String targetId, ContactAlert alert) {
        if (!lastProcessedTimestamp.containsKey(targetId)) {
            // Pick up the last 5 minutes of data immediately for new connections
            lastProcessedTimestamp.put(targetId, System.currentTimeMillis() - 300000);
        }

        // Load relation from local contacts
        SharedPreferences lp = getSharedPreferences("local_contacts", MODE_PRIVATE);
        Set<String> savedSet = lp.getStringSet("list", new HashSet<>());
        for (String entry : savedSet) {
            if (entry.startsWith(targetId + "|")) {
                String[] parts = entry.split("\\|");
                if (parts.length > 5) {
                    String relation = parts[5];
                    if (!relation.isEmpty() && !relation.equalsIgnoreCase("Other")) {
                        targetRelations.put(targetId, relation);
                    }
                }
                break;
            }
        }

        databaseReference.child(targetId).get().addOnSuccessListener(snapshot -> {
            String name = snapshot.child("name").getValue(String.class);
            String pic = snapshot.child("profilePic").getValue(String.class);
            targetNames.put(targetId, name != null ? name : targetId);
            if (pic != null) targetPics.put(targetId, pic);
            Log.d("LocationService", "Global Alert monitoring applied to: " + (name != null ? name : targetId));
        });

        // Pre-warm friendship cache for monitoring reliability
        friendshipCache.put(targetId, true);

        // Monitor friendship status for privacy in real-time
        if (!friendshipListeners.containsKey(targetId)) {
            ValueEventListener fListener = new ValueEventListener() {
                @Override
                public void onDataChange(@NonNull DataSnapshot snapshot) {
                    friendshipCache.put(targetId, "Friends".equals(snapshot.getValue(String.class)));
                }
                @Override public void onCancelled(@NonNull DatabaseError error) {}
            };
            FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL).getReference("friends")
                    .child(targetId).child(userId).addValueEventListener(fListener);
            friendshipListeners.put(targetId, fListener);
        }
    }

    private void processPointWithPrivacy(String targetId, RoutePoint point, String privacy, ContactAlert alert, Boolean skipGeofence) {
        if ("public".equals(privacy) || targetId.equals(userId)) {
            handleHistoricalAlertLogic(targetId, point, alert, skipGeofence);
        } else if ("friends".equals(privacy)) {
            if (Boolean.TRUE.equals(friendshipCache.get(targetId))) {
                handleHistoricalAlertLogic(targetId, point, alert, skipGeofence);
            }
        }
    }

    private void handleHistoricalAlertLogic(String targetId, RoutePoint point, ContactAlert alert, boolean skipGeofence) {
        long now = System.currentTimeMillis();
        boolean isLive = (now - point.lastUpdated) < 600000;
        String status = isLive ? "[LIVE]" : "[OFFLINE]";
        String actualName = targetNames.getOrDefault(targetId, targetId);
        String relation = targetRelations.get(targetId);
        String displayName = (relation != null && !relation.equalsIgnoreCase("Friend")) ? "Your " + relation + " " + actualName : actualName;

        // CRITICAL COST FIX: We no longer fetch address BEFORE checking conditions.
        // Address is now fetched only inside checkAlertConditions IF a notification is required.
        checkAlertConditions(targetId, displayName, point.latitude, point.longitude, status, alert, point, skipGeofence);
    }

    private void checkAlertConditions(String targetId, String name, double lat, double lng, String status, ContactAlert alert, RoutePoint point, boolean skipGeofence) {
        long eventTime = point.lastUpdated;
        Location currentLoc = new Location("");
        currentLoc.setLatitude(lat);
        currentLoc.setLongitude(lng);

        if (alert.timeEnabled) {
            String key = targetId + "_time";
            long lastNotificationTime = lastTimeNotified.getOrDefault(key, 0L);
            long now = System.currentTimeMillis();

            if (lastNotificationTime > 0) {
                if (now - lastNotificationTime >= (alert.timeInterval * 60000L)) {
                    long pointAge = now - point.lastUpdated;
                    if (pointAge > 1800000L && !"[LIVE]".equals(status)) {
                        lastTimeNotified.put(key, now);
                        return;
                    }

                    // CONDITION MET: Now we fetch the address for the notification
                    getAddressFromCoords(lat, lng, address -> {
                        String notificationMsg;
                        if ("[LIVE]".equals(status)) {
                            notificationMsg = "Currently Live at " + address;
                        } else {
                            String lastSeenTime = new SimpleDateFormat("hh:mm a", Locale.getDefault()).format(new Date(point.lastUpdated));
                            notificationMsg = "Currently Offline. Last known location was at " + lastSeenTime + " near " + address;
                        }
                        saveAndShowNotification(targetId, name, notificationMsg, "TIME_ALERT", (int) now, null, now, null);
                    });
                    lastTimeNotified.put(key, now);
                }
            } else {
                lastTimeNotified.put(key, now);
            }
        }

        if (skipGeofence) return;

        if (alert.distanceEnabled) {
            Location lastLoc = lastLocationNotified.get(targetId);
            if (lastLoc == null) {
                lastLocationNotified.put(targetId, currentLoc);
            } else {
                float distanceMoved = lastLoc.distanceTo(currentLoc);
                if (distanceMoved >= alert.distanceInterval) {
                    getAddressFromCoords(lat, lng, address -> {
                        saveAndShowNotification(targetId, name, "Moved to " + address, "DISTANCE_ALERT", (int) eventTime, null, eventTime, null);
                    });
                    lastLocationNotified.put(targetId, currentLoc);
                }
            }
        }

        if (alert.locationEnabled && alert.targetLocations != null) {
            String todayDate = new SimpleDateFormat("yyyyMMdd", Locale.getDefault()).format(new Date(eventTime));
            Calendar cal = Calendar.getInstance();
            cal.setTime(new Date(eventTime));
            cal.add(Calendar.DATE, -1);
            String yesterdayDate = new SimpleDateFormat("yyyyMMdd", Locale.getDefault()).format(cal.getTime());

            for (String locData : alert.targetLocations) {
                try {
                    String[] parts = locData.split("\\|");
                    String landmarkName = parts[0];
                    String[] coords = parts[1].split(",");
                    Location lMark = new Location("");
                    lMark.setLatitude(Double.parseDouble(coords[0]));
                    lMark.setLongitude(Double.parseDouble(coords[1]));

                    double radiusMeters = (parts.length >= 3) ? Double.parseDouble(parts[2]) : -1;
                    double distance_in = (radiusMeters != -1) ? radiusMeters : 50;
                    double distance_out = (radiusMeters != -1) ? Math.max(radiusMeters * 1.20, radiusMeters + 40) : 150;

                    float distance = currentLoc.distanceTo(lMark);
                    String zoneKey = targetId + "_" + landmarkName;
                    String stateKey = zoneKey + "_" + todayDate;
                    String yesterdayKey = zoneKey + "_" + yesterdayDate;
                    boolean wasAtLandmark = getLandmarkState(stateKey);
                    Long lastAlertObj = lastTimeNotified.get(zoneKey + "_alert");
                    long lastAlert = (lastAlertObj != null) ? lastAlertObj : 0L;
                    boolean isCooldownActive = (eventTime - lastAlert < 300000);

                    if (distance < distance_in) {
                        geofenceOutCount.put(zoneKey, 0); // Reset out counter when inside
                        if (!wasAtLandmark && !isCooldownActive) {
                            if (!getLandmarkState(yesterdayKey)) {
                                // Add Dwell Time logic: User must be in zone for 2 minutes
                                if (!zoneEntryTime.containsKey(zoneKey)) {
                                    zoneEntryTime.put(zoneKey, eventTime);
                                } else {
                                    Long entryTimeObj = zoneEntryTime.get(zoneKey);
                                    long entryTime = (entryTimeObj != null) ? entryTimeObj : eventTime;
                                    if (eventTime - entryTime >= 120000) { // 2 minutes
                                        saveAndShowNotification(targetId, name, "Reached " + landmarkName, "GEOFENCING_ALERT", (int) eventTime, null, eventTime, null);
                                        lastTimeNotified.put(zoneKey + "_alert", eventTime);
                                        saveLandmarkState(stateKey, true);
                                        zoneEntryTime.remove(zoneKey); // Alert triggered, clear timer
                                    }
                                }
                            } else {
                                saveLandmarkState(yesterdayKey, false);
                                saveLandmarkState(stateKey, true);
                                zoneEntryTime.remove(zoneKey);
                            }
                        }
                    } else if (distance > distance_out) {
                        zoneEntryTime.remove(zoneKey); // Not in zone, clear timer
                        if (wasAtLandmark || getLandmarkState(yesterdayKey)) {
                            Integer currentOutCount = geofenceOutCount.get(zoneKey);
                            int outCount = (currentOutCount != null ? currentOutCount : 0) + 1;
                            geofenceOutCount.put(zoneKey, outCount);

                            boolean isClearlyOutside = (distance > (distance_out + 200));

                            if (outCount >= 2 || isClearlyOutside) {
                                if (!isCooldownActive) {
                                    saveAndShowNotification(targetId, name, "Left " + landmarkName, "GEOFENCING_ALERT", (int) eventTime, null, eventTime, null);
                                    lastTimeNotified.put(zoneKey + "_alert", eventTime);
                                    saveLandmarkState(stateKey, false);
                                    saveLandmarkState(yesterdayKey, false);
                                    geofenceOutCount.put(zoneKey, 0);
                                }
                            }
                        }
                    }
                } catch (Exception ignored) {}
            }
        }

        if (alert.speedEnabled) {
            Boolean overVal = isCurrentlyOverSpeed.get(targetId);
            boolean wasOverSpeed = (overVal != null) && overVal;
            if (point.speed > alert.speedLimit) {
                if (!wasOverSpeed) {
                    String msg = String.format(Locale.getDefault(), "Driving at %.1f km/h", point.speed);
                    saveAndShowNotification(targetId, name, msg, "SPEED_ALERT", (int) eventTime, null, eventTime, null);
                    isCurrentlyOverSpeed.put(targetId, true);
                }
            } else if (point.speed == 0) {
                isCurrentlyOverSpeed.put(targetId, false);
            }
        }

        if (alert.batteryEnabled) {
            boolean wasBatteryLow = getBatteryLowState(targetId);
            if (point.battery <= alert.batteryThreshold) {
                if (!wasBatteryLow) {
                    // CONDITION MET: Fetch address for battery alert
                    getAddressFromCoords(lat, lng, address -> {
                        saveAndShowNotification(targetId, "Battery Alert: " + name, "Battery dropped to " + point.battery + "% at " + address, "BATTERY_ALERT", (int) eventTime, null, eventTime, null);
                    });
                    setBatteryLowState(targetId, true);
                }
            } else if (point.battery > alert.batteryThreshold + 10) {
                setBatteryLowState(targetId, false);
            }
        }
    }

    private void setBatteryLowState(String targetId, boolean isLow) {
        getSharedPreferences("BatteryStates", MODE_PRIVATE).edit().putBoolean(targetId, isLow).apply();
        isBatteryLowNotified.put(targetId, isLow);
    }

    private boolean getBatteryLowState(String targetId) {
        if (isBatteryLowNotified.containsKey(targetId)) return isBatteryLowNotified.get(targetId);
        return getSharedPreferences("BatteryStates", MODE_PRIVATE).getBoolean(targetId, false);
    }

    private void saveLandmarkState(String stateKey, boolean isAt) {
        getSharedPreferences("LandmarkStates", MODE_PRIVATE).edit().putBoolean(stateKey, isAt).apply();
        isCurrentlyAtLandmark.put(stateKey, isAt);
    }

    private boolean getLandmarkState(String stateKey) {
        if (isCurrentlyAtLandmark.containsKey(stateKey)) return isCurrentlyAtLandmark.get(stateKey);
        return getSharedPreferences("LandmarkStates", MODE_PRIVATE).getBoolean(stateKey, false);
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = getSystemService(NotificationManager.class);
            nm.createNotificationChannel(new NotificationChannel("location_channel", "Tracking", NotificationManager.IMPORTANCE_LOW));
            nm.createNotificationChannel(new NotificationChannel("ALERT_CHANNEL", "Alerts", NotificationManager.IMPORTANCE_HIGH));
        }
    }

    private Notification createNotification() {
        return new NotificationCompat.Builder(this, "location_channel")
                .setContentTitle("Tracking Active").setSmallIcon(R.drawable.location).build();
    }

    private void trimMemoryFootprint() {
        // Periodically clear caches for users that aren't actively monitored to save memory
        Set<String> activeIds = activeAlerts.keySet();
        
        lastProcessedTimestamp.keySet().removeIf(id -> !activeIds.contains(id) && !id.equals(userId));
        targetNames.keySet().removeIf(id -> !activeIds.contains(id) && !id.equals(userId));
        lastLocationNotified.keySet().removeIf(id -> !activeIds.contains(id));
        isCurrentlyOverSpeed.keySet().removeIf(id -> !activeIds.contains(id));
        isBatteryLowNotified.keySet().removeIf(id -> !activeIds.contains(id));
        friendshipCache.keySet().removeIf(id -> !activeIds.contains(id));
        geofenceOutCount.keySet().removeIf(key -> !activeIds.contains(key.split("_")[0]));
        
        // Landmark states are persisted in SharedPreferences but kept in memory for speed.
        // We can clear the memory map; they will be reloaded from Prefs if needed.
        isCurrentlyAtLandmark.clear();
    }

    private void stopAllTargetListeners() {
        for (String id : targetListeners.keySet()) {
            if (targetListeners.get(id) != null) {
                databaseReference.child(id).removeEventListener(targetListeners.get(id));
            }
        }
        targetListeners.clear();
        
        DatabaseReference friendsRef = FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL).getReference("friends");
        for (Map.Entry<String, ValueEventListener> entry : friendshipListeners.entrySet()) {
            friendsRef.child(entry.getKey()).child(userId).removeEventListener(entry.getValue());
        }
        friendshipListeners.clear();
        friendshipCache.clear();

        for (Map.Entry<String, ValueEventListener> entry : deletionListeners.entrySet()) {
            databaseReference.child(entry.getKey()).removeEventListener(entry.getValue());
        }
        deletionListeners.clear();

        monitoredUsers.clear();
    }

    private void getAddressFromCoords(double lat, double lng, AddressCallback callback) {
        // Optimization: Background alerts don't need paid Landmark names. Use free Geocoder.
        LocationUtils.getAddressFromCoords(this, lat, lng, false, callback::onAddressFound);
    }

    private void startListeningForPrivacyAlerts() {
        FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL)
                .getReference("tracking_logs")
                .child(userId)
                .addChildEventListener(new ChildEventListener() {
                    @Override
                    public void onChildChanged(@NonNull DataSnapshot snapshot, @Nullable String prev) {
                        handlePrivacyLog(snapshot);
                    }
                    @Override
                    public void onChildAdded(@NonNull DataSnapshot snapshot, @Nullable String prev) {
                        handlePrivacyLog(snapshot);
                    }
                    private void handlePrivacyLog(DataSnapshot snapshot) {
                        String name = snapshot.child("fromName").getValue(String.class);
                        String id = snapshot.child("fromId").getValue(String.class);
                        showPrivacyNotification(name, id);
                        snapshot.getRef().removeValue();
                    }
                    @Override public void onChildRemoved(@NonNull DataSnapshot s) {}
                    @Override public void onChildMoved(@NonNull DataSnapshot s, String p) {}
                    @Override public void onCancelled(@NonNull DatabaseError e) {}
                });
    }

    private void showPrivacyNotification(String name, String targetId) {
        saveAndShowNotification(targetId, "Privacy Alert", name + " just received a live alert of your location.", "privacy", 2, null, System.currentTimeMillis(), null);
    }

    private void startListeningForFriendRequests() {
        reqRef = FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL).getReference("friend_requests");
        if (incomingRequestsListener == null) {
            incomingRequestsListener = new ChildEventListener() {
                @Override
                public void onChildAdded(@NonNull DataSnapshot snapshot, @Nullable String prev) { handleIncomingRequest(snapshot); }
                @Override
                public void onChildChanged(@NonNull DataSnapshot snapshot, @Nullable String prev) { handleIncomingRequest(snapshot); }
                private void handleIncomingRequest(DataSnapshot snapshot) {
                    String status = snapshot.child("status").getValue(String.class);
                    Boolean notified = snapshot.child("notified_incoming").getValue(Boolean.class);
                    if ("pending".equals(status) && (notified == null || !notified)) {
                        String fromName = snapshot.child("fromName").getValue(String.class);
                        String id = snapshot.child("fromId").getValue(String.class);
                        String fromPic = snapshot.child("fromPic").getValue(String.class);
                        String fromType = snapshot.child("fromType").getValue(String.class);
                        if (fromPic != null) targetPics.put(id, fromPic);
                        snapshot.getRef().child("notified_incoming").setValue(true);
                        showFriendRequestNotification(fromName, id, fromType);
                    }
                }
                @Override public void onChildRemoved(@NonNull DataSnapshot s) {}
                @Override public void onChildMoved(@NonNull DataSnapshot s, String p) {}
                @Override public void onCancelled(@NonNull DatabaseError e) {}
            };
            reqRef.child(userId).addChildEventListener(incomingRequestsListener);
        }
        attachOutgoingListeners();
    }

    private void attachOutgoingListeners() {
        if (outgoingRequestsListener != null) return;
        outgoingQuery = reqRef.orderByChild(userId + "/fromId").equalTo(userId);
        outgoingRequestsListener = new ChildEventListener() {
            @Override
            public void onChildAdded(@NonNull DataSnapshot snapshot, @Nullable String prev) { checkOutgoingStatus(snapshot); }
            @Override
            public void onChildChanged(@NonNull DataSnapshot snapshot, @Nullable String prev) { checkOutgoingStatus(snapshot); }
            private void checkOutgoingStatus(DataSnapshot parentSnapshot) {
                DataSnapshot myRequestInTheirNode = parentSnapshot.child(userId);
                if (myRequestInTheirNode.exists()) {
                    String status = myRequestInTheirNode.child("status").getValue(String.class);
                    Boolean alreadyNotified = myRequestInTheirNode.child("notified").getValue(Boolean.class);
                    if (!"pending".equals(status) && (alreadyNotified == null || !alreadyNotified)) {
                        myRequestInTheirNode.getRef().child("notified").setValue(true);
                        fetchNameAndNotify(parentSnapshot.getKey(), "accepted".equals(status));
                    }
                }
            }
            @Override public void onChildRemoved(@NonNull DataSnapshot s) {}
            @Override public void onChildMoved(@NonNull DataSnapshot s, String p) {}
            @Override public void onCancelled(@NonNull DatabaseError e) {}
        };
        outgoingQuery.addChildEventListener(outgoingRequestsListener);
    }

    private void fetchNameAndNotify(String targetId, boolean isAccepted) {
        FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL).getReference("users").child(targetId).get().addOnSuccessListener(snapshot -> {
            String name = snapshot.child("name").getValue(String.class);
            String pic = snapshot.child("profilePic").getValue(String.class);
            if (pic != null) targetPics.put(targetId, pic);
            showFriendRequestStatusNotification(targetId, (name != null ? name : "A user"), isAccepted);
        });
    }

    private void showFriendRequestNotification(String name, String targetId, String deviceType) {
        Intent intent = new Intent(this, HomeActivity.class);
        intent.putExtra("OPEN_FRAGMENT", "FRIEND_REQUESTS");
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        PendingIntent pendingIntent = PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        saveAndShowNotification(targetId, "New Friend Request", name + " wants to connect.", "friend_request", 3, pendingIntent, System.currentTimeMillis(), deviceType);
    }

    private void showFriendRequestStatusNotification(String targetId, String name, boolean isAccepted) {
        Intent intent = new Intent(this, HomeActivity.class);
        intent.putExtra("OPEN_FRAGMENT", isAccepted ? "CONTACTS_FRAGMENT" : "FRIEND_REQUESTS");
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        PendingIntent pendingIntent = PendingIntent.getActivity(this, (int) System.currentTimeMillis(), intent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        String title = isAccepted ? name + " accepted your request" : name + " declined your request";
        saveAndShowNotification(targetId, title, "", "friend_request_status", isAccepted ? 4 : 5, pendingIntent, System.currentTimeMillis(), null);
    }

    private void saveAndShowNotification(String targetId, String title, String message, String type, int notifyId, PendingIntent pendingIntent, long eventTime, String deviceType) {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);

        PendingIntent pi = pendingIntent;
        if (pi == null) {
            // FALLBACK / DEFAULT ALERT ROUTING
            Intent intent = new Intent(this, HomeActivity.class);
            intent.putExtra("OPEN_FRAGMENT", "ALERTS");
            intent.putExtra("TARGET_ID", targetId);
            intent.putExtra("ALERT_TYPE", type);
            intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            pi = PendingIntent.getActivity(this, (int) System.currentTimeMillis(), intent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        }
        
        NotificationCompat.Builder b = new NotificationCompat.Builder(this, "ALERT_CHANNEL")
                .setSmallIcon(R.drawable.megaphone)
                .setContentTitle(title)
                .setContentText("Tap to view details")
                .setWhen(eventTime)
                .setShowWhen(true)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true);

        b.setContentIntent(pi);

        String picUrl = targetPics.get(targetId);
        if (picUrl != null && !picUrl.isEmpty()) {
            Glide.with(this)
                    .asBitmap()
                    .load(picUrl)
                    .circleCrop()
                    .into(new CustomTarget<Bitmap>() {
                        @Override
                        public void onResourceReady(@NonNull Bitmap resource, @Nullable Transition<? super Bitmap> transition) {
                            b.setLargeIcon(resource);
                            nm.notify(notifyId, b.build());
                        }

                        @Override
                        public void onLoadCleared(@Nullable android.graphics.drawable.Drawable placeholder) {}

                        @Override
                        public void onLoadFailed(@Nullable android.graphics.drawable.Drawable errorDrawable) {
                            nm.notify(notifyId, b.build());
                        }
                    });
        } else {
            nm.notify(notifyId, b.build());
        }

        serviceExecutor.execute(() -> {
            try {
                AppDatabase db = AppDatabase.getInstance(getApplicationContext());
                AppNotification note = new AppNotification(targetId, title.replaceFirst("^.*?Alert: ", ""), message, type);
                note.timestamp = eventTime;
                note.deviceType = deviceType;
                db.notificationDao().insert(note);
                db.notificationDao().deleteOldNotifications(System.currentTimeMillis() - (7L * 24 * 60 * 60 * 1000));
            } catch (Exception e) { e.printStackTrace(); }
        });
    }

    @Override public void onTaskRemoved(Intent i) { super.onTaskRemoved(i); }

    @Override
    public void onDestroy() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE);
        } else {
            stopForeground(true);
        }

        if (sessionListener != null && userId != null) {
            FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL)
                    .getReference("users").child(userId).child("deviceId")
                    .removeEventListener(sessionListener);
        }
        if (fusedLocationClient != null && locationCallback != null) fusedLocationClient.removeLocationUpdates(locationCallback);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE);
        } else {
            stopForeground(true);
        }

        alertHandler.removeCallbacksAndMessages(null);
        serviceExecutor.shutdown();
        if (locationThread != null) locationThread.quit();
        if (reqRef != null && incomingRequestsListener != null) reqRef.child(userId).removeEventListener(incomingRequestsListener);
        if (outgoingQuery != null && outgoingRequestsListener != null) outgoingQuery.removeEventListener(outgoingRequestsListener);
        DatabaseReference friendsRef = FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL).getReference("friends");
        for (Map.Entry<String, ValueEventListener> entry : friendshipListeners.entrySet()) {
            friendsRef.child(entry.getKey()).child(userId).removeEventListener(entry.getValue());
        }
        friendshipListeners.clear();

        for (Map.Entry<String, ValueEventListener> entry : deletionListeners.entrySet()) {
            databaseReference.child(entry.getKey()).removeEventListener(entry.getValue());
        }
        deletionListeners.clear();

        if (wakeLock != null && wakeLock.isHeld()) {
            wakeLock.release();
        }
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent i) { return null; }
}
