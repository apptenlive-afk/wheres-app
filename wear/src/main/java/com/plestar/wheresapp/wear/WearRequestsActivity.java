package com.plestar.wheresapp.wear;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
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
import com.plestar.wheresapp.wear.databinding.ActivityWearRequestsBinding;
import com.plestar.wheresapp.wear.databinding.ItemWearRequestBinding;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

public class WearRequestsActivity extends AppCompatActivity {

    private ActivityWearRequestsBinding binding;
    private DatabaseReference requestsRef;
    private final List<DataSnapshot> requestsList = new ArrayList<>();
    private RequestAdapter adapter;
    private String myId;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityWearRequestsBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        myId = getSharedPreferences("app", MODE_PRIVATE).getString("uid", "");
        if (myId.isEmpty()) { finish(); return; }

        setupUI();
        loadRequests();
    }

    private void setupUI() {
        binding.rvRequests.setLayoutManager(new LinearLayoutManager(this));
        adapter = new RequestAdapter();
        binding.rvRequests.setAdapter(adapter);
    }

    private void loadRequests() {
        requestsRef = FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL).getReference("friend_requests").child(myId);
        requestsRef.addValueEventListener(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                requestsList.clear();
                for (DataSnapshot ds : snapshot.getChildren()) {
                    String status = ds.child("status").getValue(String.class);
                    if ("pending".equals(status)) {
                        requestsList.add(ds);
                    }
                }
                
                if (requestsList.isEmpty()) {
                    binding.rvRequests.setVisibility(View.GONE);
                    binding.layoutEmpty.setVisibility(View.VISIBLE);
                } else {
                    binding.rvRequests.setVisibility(View.VISIBLE);
                    binding.layoutEmpty.setVisibility(View.GONE);
                }
                adapter.notifyDataSetChanged();
            }
            @Override public void onCancelled(@NonNull DatabaseError error) {}
        });
    }

    class RequestAdapter extends RecyclerView.Adapter<RequestAdapter.VH> {
        @NonNull
        @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            ItemWearRequestBinding itemBinding = ItemWearRequestBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false);
            return new VH(itemBinding);
        }

        @Override
        public void onBindViewHolder(@NonNull VH holder, int position) {
            DataSnapshot ds = requestsList.get(position);
            String fromName = ds.child("fromName").getValue(String.class);
            String fromId = ds.child("fromId").getValue(String.class);
            
            holder.itemBinding.tvRequestName.setText(fromName != null ? fromName : fromId);
            holder.itemBinding.btnAcceptRequest.setOnClickListener(v -> acceptRequest(fromId, fromName));
            holder.itemBinding.btnDeclineRequest.setOnClickListener(v -> declineRequest(fromId, fromName));
        }

        @Override public int getItemCount() { return requestsList.size(); }

        class VH extends RecyclerView.ViewHolder {
            ItemWearRequestBinding itemBinding;
            VH(ItemWearRequestBinding itemBinding) { 
                super(itemBinding.getRoot());
                this.itemBinding = itemBinding;
            }
        }
    }

    private void acceptRequest(String otherUid, String otherName) {
        DatabaseReference db = FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL).getReference();
        
        HashMap<String, Object> updates = new HashMap<>();
        updates.put("friends/" + myId + "/" + otherUid, "Friends");
        updates.put("friends/" + otherUid + "/" + myId, "Friends");
        updates.put("friend_requests/" + myId + "/" + otherUid + "/status", "accepted");
        updates.put("friend_requests/" + myId + "/" + otherUid + "/notified", false);

        // Set history privacy to true for both when accepted
        updates.put("history_privacy/" + myId + "/" + otherUid, true);
        updates.put("history_privacy/" + otherUid + "/" + myId, true);

        db.updateChildren(updates).addOnSuccessListener(aVoid -> {
            SharedPreferences trackingPrefs = getSharedPreferences("tracking_cache", Context.MODE_PRIVATE);
            trackingPrefs.edit().putBoolean(otherUid, true).apply();
            Toast.makeText(this, "Connected with " + otherName, Toast.LENGTH_SHORT).show();
        });
    }

    private void declineRequest(String otherUid, String otherName) {
        DatabaseReference db = FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL).getReference();
        HashMap<String, Object> updates = new HashMap<>();
        updates.put("friend_requests/" + myId + "/" + otherUid + "/status", "declined");
        updates.put("friend_requests/" + myId + "/" + otherUid + "/notified", false);
        
        db.updateChildren(updates).addOnSuccessListener(aVoid -> {
            Toast.makeText(this, "Declined " + otherName, Toast.LENGTH_SHORT).show();
        });
    }
}
