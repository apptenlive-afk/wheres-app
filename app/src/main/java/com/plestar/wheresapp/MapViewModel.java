package com.plestar.wheresapp;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;

import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;

import java.util.HashMap;
import java.util.Map;

public class MapViewModel extends ViewModel {
    
    public static class UserData {
        public String userId, name, profilePic, category, phone, type;
        public double lat, lng;
        public long lastUpdated;
        public int battery;
        public double speed;

        public UserData(String userId, String name, double lat, double lng, long lastUpdated, String category, String profilePic, String phone, int battery, double speed, String type) {
            this.userId = userId;
            this.name = name;
            this.lat = lat;
            this.lng = lng;
            this.lastUpdated = lastUpdated;
            this.category = category;
            this.profilePic = profilePic;
            this.phone = phone;
            this.battery = battery;
            this.speed = speed;
            this.type = type;
        }
    }

    private final MutableLiveData<Map<String, UserData>> userLocations = new MutableLiveData<>(new HashMap<>());
    private final Map<String, ValueEventListener> locationListeners = new HashMap<>();
    private final Map<String, ValueEventListener> privacyListeners = new HashMap<>();
    private final Map<String, Boolean> isAuthorizedMap = new HashMap<>();
    private final DatabaseReference rootRef;
    private String myId;

    public MapViewModel() {
        rootRef = FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL).getReference();
    }

    public void setMyId(String myId) {
        this.myId = myId;
    }

    public LiveData<Map<String, UserData>> getUserLocations() {
        return userLocations;
    }

    private final Map<String, DataSnapshot> lastUserSnapshots = new HashMap<>();

    public void startTrackingUser(String userId, String category) {
        if (locationListeners.containsKey(userId)) return;
        if (myId == null) return;

        // 1. Listen for specific authorization (History Privacy)
        ValueEventListener pListener = new ValueEventListener() {
            @Override
            public void onDataChange(DataSnapshot snapshot) {
                boolean authorized = snapshot.exists() && Boolean.TRUE.equals(snapshot.getValue(Boolean.class));
                isAuthorizedMap.put(userId, authorized);
                evaluateVisibility(userId, category, lastUserSnapshots.get(userId));
            }
            @Override public void onCancelled(DatabaseError error) {}
        };
        rootRef.child("history_privacy").child(userId).child(myId).addValueEventListener(pListener);
        privacyListeners.put(userId, pListener);

        // 2. Listen for Data (location, profile, and privacy mode)
        ValueEventListener lListener = new ValueEventListener() {
            @Override
            public void onDataChange(DataSnapshot snapshot) {
                lastUserSnapshots.put(userId, snapshot);
                evaluateVisibility(userId, category, snapshot);
            }
            @Override public void onCancelled(DatabaseError error) {}
        };
        rootRef.child("users").child(userId).addValueEventListener(lListener);
        locationListeners.put(userId, lListener);
    }

    private void evaluateVisibility(String userId, String category, DataSnapshot snapshot) {
        boolean snapshotExists = snapshot != null && snapshot.exists();

        boolean isSelf = userId.equals(myId);
        boolean isAuthorized = isSelf || (isAuthorizedMap.containsKey(userId) && Boolean.TRUE.equals(isAuthorizedMap.get(userId)));
        
        // CHECK PUBLIC STATUS
        boolean isPublic = snapshotExists && "public".equals(snapshot.child("privacy").getValue(String.class));

        boolean canSee = snapshotExists && (isSelf || isAuthorized || isPublic);

        Map<String, UserData> currentMap = userLocations.getValue();
        if (currentMap == null) currentMap = new HashMap<>();
        
        boolean changed = false;

        if (canSee) {
            Double lat = snapshot.child("latitude").getValue(Double.class);
            Double lng = snapshot.child("longitude").getValue(Double.class);
            String name = snapshot.child("name").getValue(String.class);
            Long time = snapshot.child("lastUpdated").getValue(Long.class);
            String pic = snapshot.child("profilePic").getValue(String.class);
            String phone = snapshot.child("phone").getValue(String.class);
            String type = snapshot.child("type").getValue(String.class);
            if (type == null) type = "mobile";
            Integer battery = snapshot.child("battery").getValue(Integer.class);
            Double speed = snapshot.child("speed").getValue(Double.class);

            if (lat != null && lng != null) {
                UserData newData = new UserData(userId, name, lat, lng, time != null ? time : 0, category, pic, phone, battery != null ? battery : -1, speed != null ? speed : 0.0, type);
                UserData oldData = currentMap.get(userId);
                
                if (oldData == null || oldData.lat != newData.lat || oldData.lng != newData.lng || 
                    !java.util.Objects.equals(oldData.profilePic, newData.profilePic) ||
                    oldData.lastUpdated != newData.lastUpdated ||
                    oldData.battery != newData.battery ||
                    oldData.speed != newData.speed ||
                    !java.util.Objects.equals(oldData.type, newData.type)) {
                    currentMap.put(userId, newData);
                    changed = true;
                }
            }
        } else {
            if (currentMap.containsKey(userId)) {
                currentMap.remove(userId);
                changed = true;
            }
        }
        
        if (changed) {
            userLocations.setValue(currentMap);
        }
    }

    public void stopTrackingUser(String userId) {
        ValueEventListener lListener = locationListeners.remove(userId);
        if (lListener != null) rootRef.child("users").child(userId).removeEventListener(lListener);

        ValueEventListener pListener = privacyListeners.remove(userId);
        if (pListener != null) rootRef.child("history_privacy").child(userId).child(myId).removeEventListener(pListener);

        isAuthorizedMap.remove(userId);
        lastUserSnapshots.remove(userId);

        Map<String, UserData> current = userLocations.getValue();
        if (current != null) {
            current.remove(userId);
            userLocations.setValue(current);
        }
    }

    @Override
    protected void onCleared() {
        super.onCleared();
        for (Map.Entry<String, ValueEventListener> entry : locationListeners.entrySet()) {
            rootRef.child("users").child(entry.getKey()).removeEventListener(entry.getValue());
        }
        for (Map.Entry<String, ValueEventListener> entry : privacyListeners.entrySet()) {
            rootRef.child("history_privacy").child(entry.getKey()).child(myId).removeEventListener(entry.getValue());
        }
        locationListeners.clear();
        privacyListeners.clear();
    }
}
