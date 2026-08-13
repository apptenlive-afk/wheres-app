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
import com.plestar.wheresapp.databinding.FragmentHistoryPrivacyBinding;
import com.plestar.wheresapp.databinding.FriendRowBinding;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class HistoryPrivacyFragment extends Fragment {

    private FragmentHistoryPrivacyBinding binding;
    private final ArrayList<HistoryFriendItem> localUsersList = new ArrayList<>();
    private final ArrayList<HistoryFriendItem> filteredUsers = new ArrayList<>();
    private final HashSet<String> allowedHistoryIds = new HashSet<>();
    private DatabaseReference historyPrivacyRef;
    private HistoryFriendsAdapter adapter;
    private SharedPreferences localPrefs;
    private ValueEventListener historyPrivacyListener;
    private TutorialHelper tutorialHelper;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        binding = FragmentHistoryPrivacyBinding.inflate(inflater, container, false);

        String myId = requireActivity().getSharedPreferences("app", Context.MODE_PRIVATE).getString("user_id", "");
        localPrefs = requireActivity().getSharedPreferences("local_contacts", Context.MODE_PRIVATE);

        // Firebase folder for history visibility settings
        historyPrivacyRef = FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL)
                .getReference("history_privacy")
                .child(myId);

        setupListeners();
        loadLocalContactsAndAllowedIds();
        
        checkTutorial();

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
            for (HistoryFriendItem item : filteredUsers) {
                if (checked) {
                    // Set to true to allow
                    historyPrivacyRef.child(item.id).setValue(true);
                    allowedHistoryIds.add(item.id);
                } else {
                    // Set to false to EXPLICITLY block
                    historyPrivacyRef.child(item.id).setValue(false);
                    allowedHistoryIds.remove(item.id);
                }
            }
            adapter.notifyDataSetChanged();
        });
    }

    private void loadLocalContactsAndAllowedIds() {
        historyPrivacyListener = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                allowedHistoryIds.clear();
                for (DataSnapshot ds : snapshot.getChildren()) {
                    Boolean allowed = ds.getValue(Boolean.class);
                    // We only count it as "blocked" if it's explicitly set to false
                    // If it's missing or true, it's allowed
                    if (allowed == null || allowed) {
                        allowedHistoryIds.add(ds.getKey());
                    }
                }
                loadFromLocalStore();
            }

            @Override public void onCancelled(@NonNull DatabaseError error) {}
        };
        historyPrivacyRef.addValueEventListener(historyPrivacyListener);
    }

    private void loadFromLocalStore() {
        localUsersList.clear();
        Set<String> savedSet = localPrefs.getStringSet("list", new HashSet<>());
        HashMap<String, HistoryFriendItem> uniqueMap = new HashMap<>();

        for (String entry : savedSet) {
            String[] parts = entry.split("\\|");
            if (parts.length >= 3) {
                String id = parts[0];
                String name = parts[2];
                String phone = (parts.length >= 4) ? parts[3] : id;
                uniqueMap.put(id, new HistoryFriendItem(id, name, phone));
            }
        }

        localUsersList.addAll(uniqueMap.values());
        filterFriends(binding.searchFriend.getQuery().toString());
    }

    private void filterFriends(String text) {
        filteredUsers.clear();
        String query = text.toLowerCase().trim();

        for (HistoryFriendItem item : localUsersList) {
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
        for (HistoryFriendItem item : filteredUsers) {
            if (!allowedHistoryIds.contains(item.id)) {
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
            adapter = new HistoryFriendsAdapter(filteredUsers);
            binding.friendsRecyclerView.setLayoutManager(new LinearLayoutManager(getContext()));
            binding.friendsRecyclerView.setAdapter(adapter);
        } else {
            adapter.notifyDataSetChanged();
        }
    }

    private void checkTutorial() {
        tutorialHelper = new TutorialHelper(requireActivity());
        if (tutorialHelper.isTutorialDone("history_privacy_tour")) return;

        binding.getRoot().postDelayed(() -> {
            if (isAdded()) {
                showTitleStep();
            }
        }, 1000);
    }

    private void showTitleStep() {
        tutorialHelper.showStep(binding.tvHistoryTitle, "History Privacy",
                "Decide who can see where you've been. You can grant or revoke access to your location history for each connection individually.",
                false, new TutorialHelper.TutorialCallback() {
                    @Override public void onNextStep() { showSelectAllStep(); }
                    @Override public void onTutorialFinished() {}
                    @Override public void onSkip() { tutorialHelper.markTutorialDone("history_privacy_tour"); }
                });
    }

    private void showSelectAllStep() {
        tutorialHelper.showStep(binding.selectAllBar, "Bulk Control",
                "Quickly grant history access to all your connections at once with this master switch.",
                true, new TutorialHelper.TutorialCallback() {
                    @Override public void onNextStep() {}
                    @Override public void onTutorialFinished() {
                        tutorialHelper.markTutorialDone("history_privacy_tour");
                    }
                    @Override public void onSkip() {
                        tutorialHelper.markTutorialDone("history_privacy_tour");
                    }
                });
    }

    static class HistoryFriendItem {
        String id;
        String name;
        String phone;
        HistoryFriendItem(String id, String name, String phone) {
            this.id = id;
            this.name = name;
            this.phone = phone;
        }
    }

    class HistoryFriendsAdapter extends RecyclerView.Adapter<HistoryFriendsAdapter.ViewHolder> {
        private final List<HistoryFriendItem> items;

        public HistoryFriendsAdapter(List<HistoryFriendItem> items) {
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
            HistoryFriendItem user = items.get(position);
            holder.binding.friendName.setText(user.name);

            holder.binding.checkFriend.setOnCheckedChangeListener(null);
            holder.binding.checkFriend.setChecked(allowedHistoryIds.contains(user.id));

            holder.binding.checkFriend.setOnCheckedChangeListener((buttonView, isChecked) -> {
                if (isChecked) {
                    // Set to true to allow (or we could remove it to default to allow)
                    historyPrivacyRef.child(user.id).setValue(true);
                    allowedHistoryIds.add(user.id);
                } else {
                    // Set to false to explicitly block
                    historyPrivacyRef.child(user.id).setValue(false);
                    allowedHistoryIds.remove(user.id);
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
        if (historyPrivacyListener != null) historyPrivacyRef.removeEventListener(historyPrivacyListener);
        if (tutorialHelper != null) tutorialHelper.hide();
        binding = null;
    }
}
