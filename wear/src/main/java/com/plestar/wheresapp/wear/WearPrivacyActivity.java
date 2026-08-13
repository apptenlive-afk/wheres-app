package com.plestar.wheresapp.wear;

import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;
import com.plestar.wheresapp.common.BuildConfig;
import com.plestar.wheresapp.wear.databinding.ActivityWearPrivacyBinding;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class WearPrivacyActivity extends AppCompatActivity {

    private ActivityWearPrivacyBinding binding;
    private DatabaseReference userRef;
    private DatabaseReference friendsRef;
    private DatabaseReference privacyRef;
    private DatabaseReference profilesRef;
    private String myId;
    private final List<ConnectionItem> connectionsList = new ArrayList<>();
    private final Map<String, ValueEventListener> profileListeners = new HashMap<>();
    private ConnectionsAdapter adapter;
    private boolean isSelfUpdating = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityWearPrivacyBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        myId = getSharedPreferences("app", MODE_PRIVATE).getString("uid", "");
        if (myId.isEmpty()) { finish(); return; }

        FirebaseDatabase db = FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL);
        userRef = db.getReference("users").child(myId);
        friendsRef = db.getReference("friends").child(myId);
        privacyRef = db.getReference("history_privacy").child(myId);
        profilesRef = db.getReference("users");
        
        setupUI();
        loadData();

        checkShowTutorial();
    }

    private void checkShowTutorial() {
        SharedPreferences prefs = getSharedPreferences("app", MODE_PRIVATE);
        if (!prefs.getBoolean("tutorial_privacy_done", false)) {
            showPrivacyTutorial();
        }
    }

    private void showPrivacyTutorial() {
        WearDialogHelper.showWearDialog(this, "Privacy Help", 
            "1. Live Tracking: Turn GPS on/off.\n2. Privacy Mode: 'Connections' only allows linked phones to see you.\n3. Connections List: Check specific connections.",
            "Got it", null, 
            () -> getSharedPreferences("app", MODE_PRIVATE).edit().putBoolean("tutorial_privacy_done", true).apply(), null);
    }

    private void setupUI() {
        binding.rvFriendsList.setLayoutManager(new LinearLayoutManager(this));
        adapter = new ConnectionsAdapter();
        binding.rvFriendsList.setAdapter(adapter);

        // Immediate updates for Tracking switch
        binding.swTracking.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (!isSelfUpdating) userRef.child("trackingEnabled").setValue(isChecked);
        });

        // Immediate updates for Privacy radio group
        binding.rgPrivacy.setOnCheckedChangeListener((group, checkedId) -> {
            if (isSelfUpdating) return;
            String mode = checkedId == R.id.rbPublic ? "public" : "friends";
            userRef.child("privacy").setValue(mode);
            updateVisibility(mode.equals("friends"));
        });

        binding.selectAllCb.setOnClickListener(v -> {
            boolean isChecked = binding.selectAllCb.isChecked();
            for (ConnectionItem item : connectionsList) {
                updateConnectionPrivacy(item.id, isChecked);
            }
        });

        // Remove the Save button as we now do auto-updates
        binding.btnSavePrivacy.setVisibility(View.GONE);
    }

    private void updateVisibility(boolean isFriendsMode) {
        binding.tvFriendsHeader.setVisibility(isFriendsMode ? View.VISIBLE : View.GONE);
        binding.selectAllBar.setVisibility(isFriendsMode ? View.VISIBLE : View.GONE);
        binding.rvFriendsList.setVisibility(isFriendsMode && !connectionsList.isEmpty() ? View.VISIBLE : View.GONE);
        binding.tvNoFriends.setVisibility(isFriendsMode && connectionsList.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void loadData() {
        // Listen for global user settings
        userRef.addValueEventListener(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                isSelfUpdating = true;
                Boolean tracking = snapshot.child("trackingEnabled").getValue(Boolean.class);
                String priv = snapshot.child("privacy").getValue(String.class);
                
                binding.swTracking.setChecked(tracking == null || tracking);
                if ("public".equals(priv)) {
                    binding.rbPublic.setChecked(true);
                } else {
                    binding.rbFriends.setChecked(true);
                }
                updateVisibility(!"public".equals(priv));
                isSelfUpdating = false;
            }
            @Override public void onCancelled(@NonNull DatabaseError error) {}
        });

        // Listen for connections - SMART UPDATE (Don't clear entire list)
        friendsRef.addValueEventListener(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                Map<String, ConnectionItem> existingItems = new HashMap<>();
                for (ConnectionItem item : connectionsList) existingItems.put(item.id, item);
                
                connectionsList.clear();
                for (DataSnapshot ds : snapshot.getChildren()) {
                    String friendId = ds.getKey();
                    if (friendId == null) continue;
                    
                    boolean isAuthorized = "Friends".equals(ds.getValue(String.class));
                    ConnectionItem item = existingItems.get(friendId);
                    if (item == null) {
                        item = new ConnectionItem(friendId, isAuthorized);
                        startListeningToProfile(item);
                    } else {
                        item.isSelected = isAuthorized;
                    }
                    connectionsList.add(item);
                }
                updateVisibility(binding.rbFriends.isChecked());
                adapter.notifyDataSetChanged();
            }
            @Override public void onCancelled(@NonNull DatabaseError error) {}
        });
    }

    private void startListeningToProfile(ConnectionItem item) {
        ValueEventListener listener = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                if (snapshot.exists()) {
                    item.name = snapshot.child("name").getValue(String.class);
                    item.phone = snapshot.child("phone").getValue(String.class);
                    runOnUiThread(() -> adapter.notifyDataSetChanged());
                }
            }
            @Override public void onCancelled(@NonNull DatabaseError error) {}
        };
        profileListeners.put(item.id, listener);
        profilesRef.child(item.id).addValueEventListener(listener);
    }

    private void updateConnectionPrivacy(String friendId, boolean authorized) {
        // 1. Update friends node for BOTH users to ensure bidirectional link
        friendsRef.child(friendId).setValue(authorized ? "Friends" : "Restricted");
        
        // 2. Update history_privacy for BOTH users (Essential for Mobile Map to see Pin)
        privacyRef.child(friendId).setValue(authorized);
        FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL).getReference("history_privacy")
                .child(friendId).child(myId).setValue(authorized);
        
        // 3. Ensure they are added to the friends list of the other user too
        FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL).getReference("friends")
                .child(friendId).child(myId).setValue(authorized ? "Friends" : "Restricted");
    }

    static class ConnectionItem {
        String id;
        String name;
        String phone;
        boolean isSelected;
        ConnectionItem(String id, boolean isSelected) { 
            this.id = id; 
            this.isSelected = isSelected; 
        }
    }

    class ConnectionsAdapter extends RecyclerView.Adapter<ConnectionsAdapter.VH> {
        @NonNull
        @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_wear_friend_check, parent, false);
            return new VH(v);
        }

        @Override
        public void onBindViewHolder(@NonNull VH holder, int position) {
            ConnectionItem item = connectionsList.get(position);
            
            String title;
            if (item.name != null && !item.name.isEmpty()) {
                title = item.name + (item.phone != null ? "\n" + item.phone : "");
            } else if (item.phone != null && !item.phone.isEmpty()) {
                title = item.phone;
            } else {
                title = item.id;
            }
            
            holder.cb.setOnCheckedChangeListener(null);
            holder.cb.setText(title);
            holder.cb.setChecked(item.isSelected);
            holder.cb.setOnCheckedChangeListener((btn, isChecked) -> {
                item.isSelected = isChecked;
                updateConnectionPrivacy(item.id, isChecked);
            });
        }

        @Override public int getItemCount() { return connectionsList.size(); }

        class VH extends RecyclerView.ViewHolder {
            CheckBox cb;
            VH(View v) { 
                super(v); 
                cb = v.findViewById(R.id.cbFriend);
            }
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        for (Map.Entry<String, ValueEventListener> entry : profileListeners.entrySet()) {
            profilesRef.child(entry.getKey()).removeEventListener(entry.getValue());
        }
    }
}
