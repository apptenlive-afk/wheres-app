package com.plestar.wheresapp.car;

import androidx.annotation.NonNull;
import androidx.car.app.CarContext;
import androidx.car.app.Screen;
import androidx.car.app.model.Action;
import androidx.car.app.model.CarColor;
import androidx.car.app.model.ItemList;
import androidx.car.app.model.ListTemplate;
import androidx.car.app.model.MessageTemplate;
import androidx.car.app.model.Row;
import androidx.car.app.model.Template;
import androidx.car.app.model.Toggle;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;
import com.plestar.wheresapp.common.BuildConfig;
import java.util.LinkedHashMap;
import java.util.Map;

public class CarPrivacyScreen extends Screen {
    private boolean mTrackingEnabled = true;
    private String mPrivacyMode = "friends";
    private String mId;
    private String mMyName;
    private String mMyPhone;
    private final Map<String, FriendItem> mConnectionsMap = new LinkedHashMap<>();
    private final Map<String, ValueEventListener> mDetailListeners = new LinkedHashMap<>();
    private boolean mDataLoaded = false;
    private boolean mFriendsLoaded = false;

    public CarPrivacyScreen(@NonNull CarContext carContext, String myId, boolean isTracking) {
        super(carContext);
        this.mId = myId;
        this.mTrackingEnabled = isTracking;
        if (mId != null && !mId.isEmpty()) {
            fetchData();
        } else {
            mDataLoaded = true;
            mFriendsLoaded = true;
        }
    }

    private void fetchData() {
        DatabaseReference db = FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL).getReference();
        
        db.child("users").child(mId).addValueEventListener(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                if (!snapshot.exists()) {
                    mDataLoaded = true;
                    invalidate();
                    return;
                }
                mMyName = snapshot.child("name").getValue(String.class);
                mMyPhone = snapshot.child("phone").getValue(String.class);
                Boolean tracking = snapshot.child("trackingEnabled").getValue(Boolean.class);
                String privacy = snapshot.child("privacy").getValue(String.class);
                mTrackingEnabled = (tracking == null || tracking);
                mPrivacyMode = (privacy == null) ? "friends" : privacy;
                mDataLoaded = true;
                invalidate();
            }
            @Override public void onCancelled(@NonNull DatabaseError error) {
                mDataLoaded = true;
                invalidate();
            }
        });

        db.child("friends").child(mId).addValueEventListener(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                if (snapshot.exists()) {
                    for (DataSnapshot ds : snapshot.getChildren()) {
                        String friendId = ds.getKey();
                        String status = ds.getValue(String.class);
                        if (friendId != null) {
                            boolean isAuth = "Friends".equals(status);
                            if (!mConnectionsMap.containsKey(friendId)) {
                                FriendItem item = new FriendItem(friendId, isAuth);
                                mConnectionsMap.put(friendId, item);
                                startListeningForFriendDetails(item);
                            } else {
                                mConnectionsMap.get(friendId).isSelected = isAuth;
                            }
                        }
                    }
                    mConnectionsMap.keySet().removeIf(id -> {
                        boolean exists = snapshot.hasChild(id);
                        if (!exists) stopListeningForFriendDetails(id);
                        return !exists;
                    });
                } else {
                    for (String id : mConnectionsMap.keySet()) stopListeningForFriendDetails(id);
                    mConnectionsMap.clear();
                }
                mFriendsLoaded = true;
                invalidate();
            }
            @Override public void onCancelled(@NonNull DatabaseError error) {
                mFriendsLoaded = true;
                invalidate();
            }
        });
    }

    private void startListeningForFriendDetails(FriendItem item) {
        DatabaseReference friendRef = FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL).getReference("users").child(item.id);
        ValueEventListener listener = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                if (snapshot.exists()) {
                    item.name = snapshot.child("name").getValue(String.class);
                    item.phone = snapshot.child("phone").getValue(String.class);
                    invalidate();
                }
            }
            @Override public void onCancelled(@NonNull DatabaseError error) {}
        };
        friendRef.addValueEventListener(listener);
        mDetailListeners.put(item.id, listener);
    }

    private void stopListeningForFriendDetails(String friendId) {
        ValueEventListener listener = mDetailListeners.remove(friendId);
        if (listener != null) {
            FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL).getReference("users").child(friendId).removeEventListener(listener);
        }
    }

    @NonNull
    @Override
    public Template onGetTemplate() {
        if (!mDataLoaded) {
            return new MessageTemplate.Builder("Loading privacy settings...")
                    .setTitle("Privacy & Security")
                    .setHeaderAction(Action.BACK)
                    .build();
        }

        ItemList.Builder listBuilder = new ItemList.Builder();

        // 1. HEADER SECTION
        String deviceName = (mMyName != null ? mMyName : "Car Device");
        String devicePhone = (mMyPhone != null ? mMyPhone : "Syncing Number...");
        listBuilder.addItem(new Row.Builder()
                .setTitle(deviceName)
                .addText(devicePhone)
                .build());

        // 2. MAIN TRACKING SWITCH
        listBuilder.addItem(new Row.Builder()
                .setTitle("Master Live Tracking")
                .addText("Stop all location sharing immediately")
                .setToggle(new Toggle.Builder(this::onTrackingToggle)
                        .setChecked(mTrackingEnabled)
                        .build())
                .build());

        // 3. PRIVACY MODE SECTION (Visual Separation)
        listBuilder.addItem(new Row.Builder()
                .setTitle("Privacy Mode: " + (mPrivacyMode.equals("public") ? "PUBLIC" : "CONNECTIONS ONLY"))
                .addText(mPrivacyMode.equals("public") ? "Anyone can track your car by phone number." : "Only accepted connections can track you.")
                .setToggle(new Toggle.Builder(checked -> setPrivacyMode(checked ? "public" : "friends"))
                        .setChecked(mPrivacyMode.equals("public"))
                        .build())
                .build());

        // 4. CONNECTIONS SECTION (Only show if not public)
        if (mPrivacyMode.equals("friends")) {
            listBuilder.addItem(new Row.Builder()
                    .setTitle("Manage Specific Connections")
                    .addText("Toggle access for individual friends below")
                    .build());

            if (!mFriendsLoaded) {
                listBuilder.addItem(new Row.Builder().setTitle("Syncing connections...").build());
            } else if (mConnectionsMap.isEmpty()) {
                listBuilder.addItem(new Row.Builder()
                        .setTitle("No Connections Found")
                        .addText("Add this number on your phone app to link devices.")
                        .build());
            } else {
                for (FriendItem item : mConnectionsMap.values()) {
                    String title;
                    if (item.name != null && !item.name.isEmpty()) title = item.name;
                    else if (item.phone != null && !item.phone.isEmpty()) title = item.phone;
                    else title = "Connection Request";

                    String statusText = item.isSelected ? "Can track your location" : "Restricted / Blocked";
                    String subText = (item.phone != null ? item.phone + " • " : "") + statusText;

                    listBuilder.addItem(new Row.Builder()
                            .setTitle(title)
                            .addText(subText)
                            .setToggle(new Toggle.Builder(checked -> updateFriendPrivacy(item.id, checked))
                                    .setChecked(item.isSelected)
                                    .build())
                            .build());
                }
            }
        }

        return new ListTemplate.Builder()
                .setTitle("Privacy Settings")
                .setHeaderAction(Action.BACK)
                .setSingleList(listBuilder.build())
                .build();
    }

    private void setPrivacyMode(String mode) {
        mPrivacyMode = mode;
        DatabaseReference db = FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL).getReference();
        db.child("users").child(mId).child("privacy").setValue(mPrivacyMode);
        invalidate();
    }

    private void updateFriendPrivacy(String friendId, boolean isAuthorized) {
        DatabaseReference db = FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL).getReference();
        String status = isAuthorized ? "Friends" : "Restricted";
        
        // Update both ways and privacy nodes for immediate mobile sync
        db.child("friends").child(mId).child(friendId).setValue(status);
        db.child("friends").child(friendId).child(mId).setValue(status);
        db.child("history_privacy").child(mId).child(friendId).setValue(isAuthorized);
        db.child("history_privacy").child(friendId).child(mId).setValue(isAuthorized);
        
        invalidate();
    }

    private void onTrackingToggle(boolean checked) {
        mTrackingEnabled = checked;
        DatabaseReference db = FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL).getReference();
        db.child("users").child(mId).child("trackingEnabled").setValue(checked);
        invalidate();
    }

    private static class FriendItem {
        String id;
        String name;
        String phone;
        boolean isSelected;
        FriendItem(String id, boolean isSelected) { 
            this.id = id; 
            this.isSelected = isSelected;
        }
    }
}
