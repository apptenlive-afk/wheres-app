package com.plestar.wheresapp;

import androidx.annotation.NonNull;
import androidx.car.app.CarContext;
import androidx.car.app.Screen;
import androidx.car.app.model.Action;
import androidx.car.app.model.ItemList;
import androidx.car.app.model.ListTemplate;
import androidx.car.app.model.Row;
import androidx.car.app.model.Template;
import androidx.car.app.model.Toggle;

import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;
import com.plestar.wheresapp.car.BuildConfig;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class CarPrivacyScreen extends Screen {
    private final DatabaseReference privacyRef;
    private final DatabaseReference friendsRef;
    private final DatabaseReference profilesRef;
    private final DatabaseReference myUserRef;
    private final String myId;
    
    private String mGlobalPrivacy = "friends";
    private final List<FriendItem> mFriendList = new ArrayList<>();
    private final Map<String, ValueEventListener> mProfileListeners = new HashMap<>();
    private boolean mHasLoadedFriends = false;

    private static class FriendItem {
        String id;
        String name;
        String phone;
        boolean isAuthorized;

        FriendItem(String id, boolean isAuth) {
            this.id = id;
            this.isAuthorized = isAuth;
        }
    }

    public CarPrivacyScreen(@NonNull CarContext carContext, String userId, boolean trackingEnabled) {
        super(carContext);
        this.myId = userId;
        FirebaseDatabase db = FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL);
        this.privacyRef = db.getReference("history_privacy").child(myId);
        this.friendsRef = db.getReference("friends").child(myId);
        this.profilesRef = db.getReference("users");
        this.myUserRef = db.getReference("users").child(myId);
        
        loadGlobalPrivacy();
        loadFriends();
    }

    private void loadGlobalPrivacy() {
        myUserRef.child("privacy").addValueEventListener(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                mGlobalPrivacy = snapshot.getValue(String.class);
                if (mGlobalPrivacy == null) mGlobalPrivacy = "friends";
                invalidate();
            }
            @Override public void onCancelled(@NonNull DatabaseError error) {}
        });
    }

    private void loadFriends() {
        friendsRef.addValueEventListener(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                List<String> currentIds = new ArrayList<>();
                for (DataSnapshot ds : snapshot.getChildren()) if (ds.getKey() != null) currentIds.add(ds.getKey());
                
                mProfileListeners.keySet().removeIf(id -> {
                    if (!currentIds.contains(id)) {
                        profilesRef.child(id).removeEventListener(mProfileListeners.get(id));
                        return true;
                    }
                    return false;
                });

                mFriendList.clear();
                for (DataSnapshot ds : snapshot.getChildren()) {
                    String friendId = ds.getKey();
                    if (friendId == null) continue;
                    
                    boolean isAuth = "Friends".equals(ds.getValue(String.class));
                    FriendItem item = new FriendItem(friendId, isAuth);
                    mFriendList.add(item);
                    
                    if (!mProfileListeners.containsKey(friendId)) {
                        startListeningToProfile(item);
                    }
                }
                mHasLoadedFriends = true;
                invalidate();
            }
            @Override public void onCancelled(@NonNull DatabaseError error) {}
        });
    }

    private void startListeningToProfile(FriendItem item) {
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
        mProfileListeners.put(item.id, listener);
        profilesRef.child(item.id).addValueEventListener(listener);
    }

    @NonNull
    @Override
    public Template onGetTemplate() {
        ItemList.Builder listBuilder = new ItemList.Builder();

        // 1. Global Privacy Mode Toggle
        boolean isPublic = "public".equals(mGlobalPrivacy);
        listBuilder.addItem(new Row.Builder()
                .setTitle("Privacy Mode: " + (isPublic ? "Public" : "Connections Only"))
                .addText(isPublic ? "Anyone with your ID can track you" : "Only accepted connections can track you")
                .setToggle(new Toggle.Builder(checked -> {
                    String newMode = checked ? "public" : "friends";
                    myUserRef.child("privacy").setValue(newMode);
                }).setChecked(isPublic).build())
                .build());

        // 2. Connections Header
        if (!isPublic) {
            listBuilder.addItem(new Row.Builder()
                    .setTitle("Manage Specific Connections")
                    .addText("Toggle access for individual friends below")
                    .build());

            if (mFriendList.isEmpty() && mHasLoadedFriends) {
                listBuilder.addItem(new Row.Builder()
                        .setTitle("No connections found")
                        .build());
            }

            for (FriendItem item : mFriendList) {
                StringBuilder sb = new StringBuilder();
                if (item.name != null && !item.name.isEmpty()) sb.append(item.name);
                if (item.phone != null && !item.phone.isEmpty()) {
                    if (sb.length() > 0) sb.append(" (").append(item.phone).append(")");
                    else sb.append(item.phone);
                }
                
                String title = sb.length() > 0 ? sb.toString() : "User: " + item.id;
                String subtitle = (item.name == null) ? "Syncing..." : (item.isAuthorized ? "Access: Allowed" : "Access: Restricted");

                listBuilder.addItem(new Row.Builder()
                        .setTitle(title)
                        .addText(subtitle)
                        .setToggle(new Toggle.Builder((checked) -> {
                            item.isAuthorized = checked;
                            friendsRef.child(item.id).setValue(checked ? "Friends" : "Others");
                            privacyRef.child(item.id).setValue(checked);
                        }).setChecked(item.isAuthorized).build())
                        .build());
            }
        }

        return new ListTemplate.Builder()
                .setTitle("Privacy Settings")
                .setSingleList(listBuilder.build())
                .setHeaderAction(Action.BACK)
                .build();
    }
}
