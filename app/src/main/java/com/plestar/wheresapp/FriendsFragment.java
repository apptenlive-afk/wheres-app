package com.plestar.wheresapp;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.SearchView;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;
import com.plestar.wheresapp.databinding.FragmentFriendsBinding;
import com.plestar.wheresapp.databinding.FriendRowBinding;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class FriendsFragment extends Fragment {

    private FragmentFriendsBinding binding;
    private final ArrayList<FriendItem> localUsersList = new ArrayList<>();
    private final ArrayList<FriendItem> filteredUsers = new ArrayList<>();
    private final HashSet<String> myFirebaseFriendIds = new HashSet<>();
    private DatabaseReference friendsRef;
    private FriendsAdapter adapter;
    private SharedPreferences localPrefs;
    private ValueEventListener friendListener;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        binding = FragmentFriendsBinding.inflate(inflater, container, false);

        String myId = requireActivity().getSharedPreferences("app", Context.MODE_PRIVATE).getString("user_id", "");
        localPrefs = requireActivity().getSharedPreferences("local_contacts", Context.MODE_PRIVATE);

        friendsRef = FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL).getReference("friends").child(myId);

        setupListeners();
        loadLocalContactsAndFirebaseFriends();

        return binding.getRoot();
    }

    private void setupListeners() {
        binding.searchFriend.setOnQueryTextListener(new SearchView.OnQueryTextListener() {
            @Override
            public boolean onQueryTextSubmit(String query) {
                filterFriends(query);
                return true;
            }

            @Override
            public boolean onQueryTextChange(String newText) {
                filterFriends(newText);
                return true;
            }
        });

        binding.selectAllCb.setOnClickListener(v -> {
            boolean checked = binding.selectAllCb.isChecked();
            for (FriendItem item : filteredUsers) {
                if (checked) {
                    friendsRef.child(item.id).setValue("Friends");
                    myFirebaseFriendIds.add(item.id);
                    // Also set history privacy for both
                    DatabaseReference hpRef = FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL).getReference("history_privacy");
                    String myId = requireActivity().getSharedPreferences("app", Context.MODE_PRIVATE).getString("user_id", "");
                    hpRef.child(myId).child(item.id).setValue(true);
                    hpRef.child(item.id).child(myId).setValue(true);
                } else {
                    friendsRef.child(item.id).removeValue();
                    myFirebaseFriendIds.remove(item.id);
                }
            }
            adapter.notifyDataSetChanged();
        });
    }

    private void loadLocalContactsAndFirebaseFriends() {
        friendListener = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot friendSnapshot) {
                myFirebaseFriendIds.clear();
                for (DataSnapshot ds : friendSnapshot.getChildren()) {
                    myFirebaseFriendIds.add(ds.getKey());
                }
                loadFromLocalStore();
            }

            @Override public void onCancelled(@NonNull DatabaseError error) {}
        };
        friendsRef.addValueEventListener(friendListener);
    }

    private void loadFromLocalStore() {
        localUsersList.clear();
        Set<String> savedSet = localPrefs.getStringSet("list", new HashSet<>());
        HashMap<String, FriendItem> uniqueMap = new HashMap<>();

        for (String entry : savedSet) {
            String[] parts = entry.split("\\|");
            if (parts.length >= 3) {
                String id = parts[0];
                String name = parts[2];
                String phone = (parts.length >= 4) ? parts[3] : id;
                String type = (parts.length >= 5) ? parts[4] : "mobile";
                uniqueMap.put(id, new FriendItem(id, name, phone, type));
            }
        }

        localUsersList.addAll(uniqueMap.values());
        filterFriends(binding.searchFriend.getQuery().toString());
    }

    private void filterFriends(String text) {
        filteredUsers.clear();
        String query = text.toLowerCase().trim();

        for (FriendItem item : localUsersList) {
            if (item.name.toLowerCase().contains(query) || item.id.contains(query)) {
                filteredUsers.add(item);
            }
        }
        updateAdapter();
        checkIfAllSelected();
    }

    private void checkIfAllSelected() {
        if (binding == null) return;
        if (filteredUsers.isEmpty()) {
            binding.selectAllCb.setChecked(false);
            return;
        }
        boolean allSelected = true;
        for (FriendItem item : filteredUsers) {
            if (!myFirebaseFriendIds.contains(item.id)) {
                allSelected = false;
                break;
            }
        }
        binding.selectAllCb.setChecked(allSelected);
    }

    private void updateAdapter() {
        if (binding == null) return;
        binding.layoutEmpty.setVisibility(filteredUsers.isEmpty() ? View.VISIBLE : View.GONE);
        binding.friendsRecyclerView.setVisibility(filteredUsers.isEmpty() ? View.GONE : View.VISIBLE);

        if (adapter == null) {
            adapter = new FriendsAdapter(filteredUsers);
            binding.friendsRecyclerView.setLayoutManager(new LinearLayoutManager(getContext()));
            binding.friendsRecyclerView.setAdapter(adapter);
        } else {
            adapter.notifyDataSetChanged();
        }
    }

    static class FriendItem {
        String id;
        String name;
        String phone;
        String type;
        FriendItem(String id, String name, String phone, String type) {
            this.id = id;
            this.name = name;
            this.phone = phone;
            this.type = type;
        }
    }

    class FriendsAdapter extends RecyclerView.Adapter<FriendsAdapter.ViewHolder> {
        private final List<FriendItem> items;

        public FriendsAdapter(List<FriendItem> items) {
            this.items = items;
        }

        @NonNull
        @Override
        public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            FriendRowBinding rowBinding = FriendRowBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false);
            return new ViewHolder(rowBinding);
        }

        @Override
        public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
            FriendItem user = items.get(position);
            //String displayInfo = (user.phone != null && !user.phone.isEmpty()) ? user.phone : user.id;
            holder.binding.friendName.setText(user.name /*+ " (" + displayInfo + ")"*/);

            // Set device icon
            int iconRes = R.drawable.ic_device_mobile;
            if ("wear".equals(user.type)) iconRes = R.drawable.ic_device_wear;
            else if ("car".equals(user.type)) iconRes = R.drawable.ic_device_car;
            holder.binding.ivDeviceType.setImageResource(iconRes);

            holder.binding.checkFriend.setOnCheckedChangeListener(null);
            holder.binding.checkFriend.setChecked(myFirebaseFriendIds.contains(user.id));

            holder.binding.checkFriend.setOnCheckedChangeListener((buttonView, isChecked) -> {
                DatabaseReference hpRef = FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL).getReference("history_privacy");
                String myId = requireActivity().getSharedPreferences("app", Context.MODE_PRIVATE).getString("user_id", "");
                if (isChecked) {
                    friendsRef.child(user.id).setValue("Friends");
                    myFirebaseFriendIds.add(user.id);
                    hpRef.child(myId).child(user.id).setValue(true);
                    hpRef.child(user.id).child(myId).setValue(true);
                } else {
                    friendsRef.child(user.id).removeValue();
                    myFirebaseFriendIds.remove(user.id);
                    // Optionally remove privacy? Usually better to leave it or remove it.
                    // Let's remove it to be clean if they are no longer friends.
                    hpRef.child(myId).child(user.id).removeValue();
                    hpRef.child(user.id).child(myId).removeValue();
                }
                checkIfAllSelected();
            });

            holder.itemView.setOnClickListener(v -> holder.binding.checkFriend.performClick());
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        class ViewHolder extends RecyclerView.ViewHolder {
            final FriendRowBinding binding;
            ViewHolder(FriendRowBinding binding) {
                super(binding.getRoot());
                this.binding = binding;
            }
        }
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        if (friendListener != null) friendsRef.removeEventListener(friendListener);
        binding = null;
    }
}
