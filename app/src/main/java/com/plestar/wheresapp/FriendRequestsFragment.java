package com.plestar.wheresapp;

import android.content.Context;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;
import com.plestar.wheresapp.databinding.FragmentFriendRequestsBinding;
import com.plestar.wheresapp.databinding.ItemFriendRequestBinding;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

public class FriendRequestsFragment extends Fragment {

    private FragmentFriendRequestsBinding binding;
    private RequestAdapter adapter;
    private List<DataSnapshot> requestList = new ArrayList<>();
    private String myId;

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        binding = FragmentFriendRequestsBinding.inflate(inflater, container, false);

        myId = requireActivity().getSharedPreferences("app", Context.MODE_PRIVATE).getString("user_id", "");
        binding.rvRequests.setLayoutManager(new LinearLayoutManager(getContext()));
        adapter = new RequestAdapter();
        binding.rvRequests.setAdapter(adapter);

        loadRequests();
        return binding.getRoot();
    }

    private void loadRequests() {
        FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL)
                .getReference("friend_requests").child(myId)
                .addValueEventListener(new ValueEventListener() {
                    @Override
                    public void onDataChange(@NonNull DataSnapshot snapshot) {
                        if (binding == null) return;
                        requestList.clear();
                        for (DataSnapshot ds : snapshot.getChildren()) {
                            String status = ds.child("status").getValue(String.class);
                            if ("pending".equals(status)) {
                                requestList.add(ds);
                            }
                        }

                        if (requestList.isEmpty()) {
                            binding.rvRequests.setVisibility(View.GONE);
                            binding.emptyStateScroll.setVisibility(View.VISIBLE);
                        } else {
                            binding.rvRequests.setVisibility(View.VISIBLE);
                            binding.emptyStateScroll.setVisibility(View.GONE);
                        }
                        adapter.notifyDataSetChanged();
                    }
                    @Override public void onCancelled(@NonNull DatabaseError error) {}
                });
        
        NotificationDao dao = AppDatabase.getInstance(requireContext()).notificationDao();
        new Thread(() -> {
            dao.markAllFriendRequestAsRead();
        }).start();
    }

    class RequestAdapter extends RecyclerView.Adapter<RequestAdapter.VH> {
        @NonNull @Override public VH onCreateViewHolder(@NonNull ViewGroup p, int t) {
            ItemFriendRequestBinding itemBinding = ItemFriendRequestBinding.inflate(LayoutInflater.from(getContext()), p, false);
            return new VH(itemBinding);
        }

        @Override public void onBindViewHolder(@NonNull VH holder, int position) {
            DataSnapshot ds = requestList.get(position);
            String requesterId = ds.getKey();
            String name = ds.child("fromName").getValue(String.class);
            String userID = ds.child("fromId").getValue(String.class);

            holder.itemBinding.tvRequesterName.setText(name + " - " + userID);
            holder.itemBinding.btnAccept.setOnClickListener(v -> acceptRequest(requesterId));
            holder.itemBinding.btnDecline.setOnClickListener(v -> declineRequest(requesterId));
        }

        @Override public int getItemCount() { return requestList.size(); }

        class VH extends RecyclerView.ViewHolder {
            ItemFriendRequestBinding itemBinding;
            VH(ItemFriendRequestBinding itemBinding) {
                super(itemBinding.getRoot());
                this.itemBinding = itemBinding;
            }
        }
    }

    private void acceptRequest(String requesterId) {
        if (getActivity() instanceof HomeActivity) {
            ((HomeActivity) getActivity()).setGlobalLoading(true);
        }
        DatabaseReference root = FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL).getReference();

        root.child("friends").child(myId).child(requesterId).setValue("Friends");
        root.child("friends").child(requesterId).child(myId).setValue("Friends");

        // Set history privacy to true for both when accepted
        DatabaseReference historyPrivacyRef = root.child("history_privacy");
        historyPrivacyRef.child(myId).child(requesterId).setValue(true);
        historyPrivacyRef.child(requesterId).child(myId).setValue(true);

        root.child("friend_requests").child(myId).child(requesterId).child("status").setValue("accepted")
                .addOnSuccessListener(aVoid -> {
                    if (isAdded() && getActivity() instanceof HomeActivity) {
                        ((HomeActivity) getActivity()).setGlobalLoading(false);
                        Toast.makeText(getContext(), "Accepted!", Toast.LENGTH_SHORT).show();
                    }
                });
    }

    private void declineRequest(String requesterId) {
        if (getActivity() instanceof HomeActivity) {
            ((HomeActivity) getActivity()).setGlobalLoading(true);
        }
        HashMap<String, Object> updates = new HashMap<>();
        updates.put("status", "declined");
        updates.put("notified", false);
        FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL).getReference("friend_requests")
                .child(myId).child(requesterId).updateChildren(updates)
                .addOnCompleteListener(task -> {
                    if (isAdded() && getActivity() instanceof HomeActivity) {
                        ((HomeActivity) getActivity()).setGlobalLoading(false);
                    }
                });
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }
}
