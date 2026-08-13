package com.plestar.wheresapp.car;

import androidx.annotation.NonNull;
import androidx.car.app.CarContext;
import androidx.car.app.Screen;
import androidx.car.app.model.Action;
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
import com.plestar.wheresapp.common.BuildConfig;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class CarRequestsScreen extends Screen {
    private final List<RequestItem> mRequests = new ArrayList<>();
    private final Map<String, ValueEventListener> mDetailListeners = new HashMap<>();
    private final String mMyId;

    public CarRequestsScreen(@NonNull CarContext carContext, String myId) {
        super(carContext);
        this.mMyId = myId;
        fetchRequests();
    }

    private void fetchRequests() {
        DatabaseReference db = FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL).getReference();
        db.child("friend_requests").child(mMyId).addValueEventListener(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                mRequests.clear();
                for (DataSnapshot ds : snapshot.getChildren()) {
                    String status = ds.child("status").getValue(String.class);
                    if ("pending".equals(status)) {
                        String fromId = ds.getKey();
                        if (fromId != null) {
                            RequestItem item = new RequestItem(fromId);
                            mRequests.add(item);
                            fetchLiveDetails(item);
                        }
                    }
                }
                invalidate();
            }
            @Override public void onCancelled(@NonNull DatabaseError error) {}
        });
    }

    private void fetchLiveDetails(RequestItem item) {
        if (mDetailListeners.containsKey(item.id)) return;
        
        DatabaseReference userRef = FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL).getReference("users").child(item.id);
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
        userRef.addValueEventListener(listener);
        mDetailListeners.put(item.id, listener);
    }

    @NonNull
    @Override
    public Template onGetTemplate() {
        ItemList.Builder listBuilder = new ItemList.Builder();

        if (mRequests.isEmpty()) {
            listBuilder.addItem(new Row.Builder()
                    .setTitle("No pending requests")
                    .addText("Wait for someone to add your number on their phone")
                    .build());
        } else {
            for (RequestItem item : mRequests) {
                String title;
                if (item.name != null && !item.name.isEmpty()) {
                    title = item.name;
                } else if (item.phone != null && !item.phone.isEmpty()) {
                    title = item.phone;
                } else {
                    title = "New Connection Request";
                }

                String subtitle = (item.phone != null ? item.phone : "Tapping to see options");

                listBuilder.addItem(new Row.Builder()
                        .setTitle(title)
                        .addText(subtitle)
                        .setOnClickListener(ParkedOnlyOnClickListener.create(() -> {
                            getScreenManager().push(new RequestActionScreen(getCarContext(), item.id, item.name, item.phone));
                        }))
                        .build());
            }
        }

        return new ListTemplate.Builder()
                .setTitle("Connection Requests")
                .setHeaderAction(Action.BACK)
                .setSingleList(listBuilder.build())
                .build();
    }

    private class RequestActionScreen extends Screen {
        private final String otherId;
        private final String otherName;
        private final String otherPhone;

        public RequestActionScreen(@NonNull CarContext carContext, String id, String name, String phone) {
            super(carContext);
            this.otherId = id;
            this.otherName = name;
            this.otherPhone = phone;
        }

        @NonNull
        @Override
        public Template onGetTemplate() {
            String displayName = (otherName != null ? otherName : (otherPhone != null ? otherPhone : "User"));
            String title = displayName + " wants to connect";
            return new MessageTemplate.Builder("Do you allow this person to track your car's live location?")
                    .setTitle(title)
                    .setHeaderAction(Action.BACK)
                    .addAction(new Action.Builder()
                            .setTitle("Allow")
                            .setBackgroundColor(androidx.car.app.model.CarColor.PRIMARY)
                            .setOnClickListener(ParkedOnlyOnClickListener.create(() -> {
                                handleRequest(otherId, true);
                                getScreenManager().pop();
                            }))
                            .build())
                    .addAction(new Action.Builder()
                            .setTitle("Decline")
                            .setBackgroundColor(androidx.car.app.model.CarColor.RED)
                            .setOnClickListener(ParkedOnlyOnClickListener.create(() -> {
                                handleRequest(otherId, false);
                                getScreenManager().pop();
                            }))
                            .build())
                    .build();
        }
    }

    private void handleRequest(String otherUid, boolean accept) {
        DatabaseReference db = FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL).getReference();
        HashMap<String, Object> updates = new HashMap<>();
        
        if (accept) {
            updates.put("friends/" + mMyId + "/" + otherUid, "Friends");
            updates.put("friends/" + otherUid + "/" + mMyId, "Friends");
            updates.put("friend_requests/" + mMyId + "/" + otherUid + "/status", "accepted");
            updates.put("history_privacy/" + mMyId + "/" + otherUid, true);
            updates.put("history_privacy/" + otherUid + "/" + mMyId, true);
        } else {
            updates.put("friend_requests/" + mMyId + "/" + otherUid + "/status", "declined");
        }
        
        updates.put("friend_requests/" + mMyId + "/" + otherUid + "/notified_car", true);

        db.updateChildren(updates);
    }

    private static class RequestItem {
        String id;
        String name;
        String phone;
        RequestItem(String id) { this.id = id; }
    }
}
