package com.plestar.wheresapp;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.AutoCompleteTextView;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.view.ContextThemeWrapper;
import androidx.core.content.ContextCompat;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputLayout;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class ContactHelper {
    private final Context context;
    private final String myId;
    private final SharedPreferences localPrefs;
    private final DatabaseReference profilesRef;
    private final DatabaseReference friendsRef;
    private final DatabaseReference friendsReqRef;
    private final ContactListener listener;
    private final FirebaseDatabase database;
    private ValueEventListener friendSyncListener;
    public static final String DEMO_ACCOUNT_ID = "WA_2120876194";
    public static final String DEMO_PHONE_NUMBER = "9876543210";
    
    public interface ContactListener {
        void onContactsUpdated();
        void onUpgradeRequired(String message);
        boolean isPremium();
        int getContactCount();
        int getContactCountByCategory(String category);
    }

    public ContactHelper(Context context, ContactListener listener) {
        this.context = context;
        this.listener = listener;
        this.localPrefs = context.getSharedPreferences("local_contacts", Context.MODE_PRIVATE);
        this.database = FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL);
        this.myId = context.getSharedPreferences("app", Context.MODE_PRIVATE).getString("user_id", "");

        this.profilesRef = database.getReference("users");
        this.friendsRef = database.getReference("friends");
        this.friendsReqRef = database.getReference("friend_requests");
    }

    public void showAddContactDialog(String currentTag) {
        showAddContactDialog(currentTag, null);
    }

    public void showAddContactDialog(String currentTag, String preSelectedRelation) {
        LinearLayout container = new LinearLayout(context);
        container.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(60, 20, 60, 10);
        
        final EditText etInputId = new EditText(context);
        etInputId.setHint("Phone Number");
        etInputId.setInputType(InputType.TYPE_CLASS_TEXT);
        etInputId.setTextSize(15);
        container.addView(etInputId, lp);

        final EditText etRelation = new EditText(context);
        etRelation.setHint("Relation? (e.g. Son in law, Uncle)");
        etRelation.setInputType(InputType.TYPE_CLASS_TEXT);
        etRelation.setTextSize(15);
        
        // Show relation input ONLY for Family category. For Friends/Work/Auto, the relation is implied.
        boolean isFamily = "Family".equalsIgnoreCase(currentTag);
        boolean isGeneric = (preSelectedRelation == null || preSelectedRelation.isEmpty() || "Others".equalsIgnoreCase(preSelectedRelation));
        
        etRelation.setVisibility(isFamily && isGeneric ? View.VISIBLE : View.GONE);
        if (preSelectedRelation != null && !"Others".equalsIgnoreCase(preSelectedRelation)) {
            etRelation.setText(preSelectedRelation);
        }
        container.addView(etRelation, lp);

        final AutoCompleteTextView catSpinner = new AutoCompleteTextView(context);
        if (currentTag == null || currentTag.isEmpty() || currentTag.equals("All")) {
            ContextThemeWrapper themedContext = new ContextThemeWrapper(context,
                    com.google.android.material.R.style.Widget_Material3_TextInputLayout_OutlinedBox_Dense_ExposedDropdownMenu);
            TextInputLayout tilCategory = new TextInputLayout(themedContext);
            tilCategory.setHint("Category");
            tilCategory.setBoxStrokeColor(ContextCompat.getColor(context, R.color.primary_green));
            tilCategory.setHintTextColor(ColorStateList.valueOf(ContextCompat.getColor(context, R.color.primary_dark)));
            tilCategory.setBoxCornerRadii(24f, 24f, 24f, 24f);
            
            catSpinner.setInputType(InputType.TYPE_NULL);
            catSpinner.setTextSize(15);
            String[] categories = {"Family", "Friends", "Work", "Auto"};
            ArrayAdapter<String> adapter = new ArrayAdapter<>(context, android.R.layout.simple_list_item_1, categories);
            catSpinner.setAdapter(adapter);
            catSpinner.setText("Family", false);
            tilCategory.addView(catSpinner);
            container.addView(tilCategory, lp);
        }

        String title = "Connect User";
        if (currentTag != null) {
            if (currentTag.equalsIgnoreCase("Family")) title = "Connect Family";
            else if (currentTag.equalsIgnoreCase("Friends")) title = "Connect Friend";
            else if (currentTag.equalsIgnoreCase("Work")) title = "Connect Colleague";
            else if (currentTag.equalsIgnoreCase("Auto")) title = "Connect Vehicle";
        }

        AlertDialog alertDialog = new MaterialAlertDialogBuilder(context, R.style.CustomMaterialAlertDialog)
                .setTitle(title).setView(container)
                .setPositiveButton("Connect", (dialog, which) -> {
                    String input = etInputId.getText().toString().trim();
                    String selectedTag;
                    if (currentTag != null && !currentTag.equals("All") && !currentTag.isEmpty()) selectedTag = currentTag;
                    else if (catSpinner != null && !catSpinner.getText().toString().isEmpty()) selectedTag = catSpinner.getText().toString();
                    else selectedTag = "Others";
                    
                    String relation = etRelation.getText().toString().trim();
                    final boolean isPremium = (listener != null && listener.isPremium());

                    // --- STRICT LIMIT CHECK FOR FREE USERS ---
                    if (!isPremium) {
                        int currentCount = (listener != null) ? listener.getContactCountByCategory(selectedTag) : 0;
                        if ("Family".equalsIgnoreCase(selectedTag)) {
                            // Lock to templates only
                            List<String> validTemplates = Arrays.asList("Dad", "Mom", "Brother", "Sister", "Spouse/Partner", "Children");
                            if (!validTemplates.contains(relation)) {
                                showUpgradeExplanation("Custom Family Roles", 
                                    "Adding custom family members like 'Uncle' or 'Grandpa' is a Premium feature. Unlock WheresApp Premium to add your entire family circle.");
                                return;
                            }
                            if (currentCount >= 5) {
                                showUpgradeExplanation("Family Circle Full", 
                                    "Free accounts can add up to 5 family members using templates. Upgrade to Premium for an unlimited family circle.");
                                return;
                            }
                        } else {
                            // Strictly 2 for other categories
                            if (currentCount >= 2) {
                                showUpgradeExplanation("Category Limit Reached", 
                                    "Free users can add up to 2 contacts in this category. Upgrade to Premium for unlimited friend and colleague tracking.");
                                return;
                            }
                        }
                    }

                    if (relation.isEmpty()) {
                        if ("Family".equalsIgnoreCase(selectedTag)) relation = "Family Member";
                        else if ("Work".equalsIgnoreCase(selectedTag)) relation = "Colleague";
                        else if ("Auto".equalsIgnoreCase(selectedTag)) relation = "Vehicle";
                        else relation = "Friend";
                    }
                    
                    if (input.isEmpty()) { Toast.makeText(context, "Please enter an ID or Phone", Toast.LENGTH_SHORT).show(); return; }
                    String cleanInput = input.replaceAll("\\s+", "");
                    
                    if (cleanInput.equals(DEMO_PHONE_NUMBER)) autoConnectTestAccount(DEMO_ACCOUNT_ID, selectedTag, relation);
                    else performUnifiedSearch(cleanInput, selectedTag, relation);
                })
                .setNegativeButton("Cancel", null).show();
        
        // --- RELATION TEMPLATE UPDATES ---
        if ("Family".equalsIgnoreCase(currentTag)) {
            final boolean isPremium = (listener != null && listener.isPremium());
            if (!isPremium) {
                // If not premium, force them to use templates for Family
                etRelation.setFocusable(false);
                etRelation.setClickable(true);
                etRelation.setHint("Select family role (Premium for others)");
                etRelation.setOnClickListener(v -> {
                    String[] roles = {"Dad", "Mom", "Brother", "Sister", "Spouse/Partner", "Children"};
                    new MaterialAlertDialogBuilder(context)
                            .setTitle("Select Family Relation")
                            .setItems(roles, (d, which) -> etRelation.setText(roles[which]))
                            .show();
                });
            } else {
                // Premium users can type anything
                etRelation.setFocusableInTouchMode(true);
                etRelation.setOnClickListener(null);
                etRelation.setHint("Relation? (e.g. Son in law, Uncle)");
            }
        }
        
        alertDialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setTextColor(ContextCompat.getColor(context, R.color.primary_green));
        alertDialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_NEGATIVE).setTextColor(ContextCompat.getColor(context, R.color.primary_green));
    }
    
    public String getUserCountryCode() { return com.plestar.wheresapp.common.CountryHelper.detectCountryCode(context); }

    private void autoConnectTestAccount(String targetId, String tag, String relation) {
        if (listener != null && !listener.isPremium() && listener.getContactCountByCategory(tag) >= 5) {
            if (listener != null) listener.onUpgradeRequired("Free users can add up to 5 connections per category. Upgrade to Premium for unlimited family and friend tracking.");
            return;
        }

        if (context instanceof HomeActivity) ((HomeActivity) context).setGlobalLoading(true);
        HashMap<String, Object> updates = new HashMap<>();
        updates.put(myId + "/" + targetId, "Friends");
        updates.put(targetId + "/" + myId, "Friends");
        DatabaseReference hpRef = database.getReference("history_privacy");
        hpRef.child(myId).child(targetId).setValue(true);
        hpRef.child(targetId).child(myId).setValue(true);

        friendsRef.updateChildren(updates).addOnSuccessListener(aVoid -> {
            profilesRef.child(targetId).get().addOnSuccessListener(snapshot -> {
                if (context instanceof HomeActivity) ((HomeActivity) context).setGlobalLoading(false);
                if (snapshot.exists()) { addContactLocally(snapshot, tag, relation); Toast.makeText(context, "Demo Account Added", Toast.LENGTH_SHORT).show(); }
            }).addOnFailureListener(e -> { if (context instanceof HomeActivity) ((HomeActivity) context).setGlobalLoading(false); });
        }).addOnFailureListener(e -> { if (context instanceof HomeActivity) ((HomeActivity) context).setGlobalLoading(false); });
    }

    private void performUnifiedSearch(String input, String currentTag, String relation) {
        if (listener != null && !listener.isPremium()) {
            int currentCount = listener.getContactCountByCategory(currentTag);
            if ("Family".equalsIgnoreCase(currentTag)) {
                // Limit to exactly 5 family members (using templates) for free users
                if (currentCount >= 5) {
                    listener.onUpgradeRequired("Free users can add up to 5 family members. Upgrade to Premium for unlimited family tracking and custom relations.");
                    return;
                }
            } else {
                // Limit to 2 for other categories for free users
                if (currentCount >= 2) {
                    listener.onUpgradeRequired("Free users can add up to 2 contacts in this category. Upgrade to Premium for unlimited tracking.");
                    return;
                }
            }
        }

        if (context instanceof HomeActivity) ((HomeActivity) context).setGlobalLoading(true);
        final String cleanInput = input.replaceAll("\\s+", "");

        if (cleanInput.startsWith("WA_")) {
            // 1. WheresApp ID
            profilesRef.child(cleanInput).get().addOnSuccessListener(snapshot -> {
                if (snapshot.exists()) {
                    validateAndProceed(snapshot, currentTag, relation);
                } else {
                    // Fallback to vehicle search without stopping the loader
                    searchByVehicle(cleanInput, currentTag, relation);
                }
            }).addOnFailureListener(e -> {
                searchByVehicle(cleanInput, currentTag, relation);
            });
        } else {
            // 2. Phone Number
            String code = getUserCountryCode();
            final String phoneToSearch = com.plestar.wheresapp.common.CountryHelper.formatPhoneNumber(cleanInput, code);

            com.google.firebase.database.Query searchQuery = profilesRef.orderByChild("phone").equalTo(phoneToSearch);
            searchQuery.get().addOnSuccessListener(snapshot -> {
                if (snapshot.exists()) {
                    Map<String, DataSnapshot> filteredResults = new LinkedHashMap<>();
                    for (DataSnapshot child : snapshot.getChildren()) {
                        String userPhone = child.child("phone").getValue(String.class);
                        // STRICT FILTER: Manual verification to stop "Full List" bug
                        if (phoneToSearch.equals(userPhone)) {
                            filteredResults.put(child.getKey(), child);
                        }
                    }

                    if (filteredResults.isEmpty()) {
                        searchByVehicle(cleanInput, currentTag, relation);
                    } else if (filteredResults.size() > 1) {
                        // Success path: Stop loader so user can pick device
                        if (context instanceof HomeActivity) ((HomeActivity) context).setGlobalLoading(false);
                        showDeviceSelectionDialog(filteredResults, currentTag, relation);
                    } else {
                        validateAndProceed(filteredResults.values().iterator().next(), currentTag, relation);
                    }
                } else {
                    searchByVehicle(cleanInput, currentTag, relation);
                }
            }).addOnFailureListener(e -> {
                searchByVehicle(cleanInput, currentTag, relation);
            });
        }
    }

    private void showDeviceSelectionDialog(Map<String, DataSnapshot> foundUsers, String currentTag, String relation) {
        List<String> userIds = new ArrayList<>(foundUsers.keySet());
        String[] displayItems = new String[userIds.size()];
        boolean[] checkedItems = new boolean[userIds.size()];
        java.util.Arrays.fill(checkedItems, true);

        for (int i = 0; i < userIds.size(); i++) {
            DataSnapshot snap = foundUsers.get(userIds.get(i));
            if (snap == null) continue;
            String name = snap.child("name").getValue(String.class);
            String type = snap.child("type").getValue(String.class);
            displayItems[i] = (name != null ? name : "Unknown") + " (" + (type != null ? type : "mobile").toUpperCase() + ")";
        }

        new MaterialAlertDialogBuilder(context, R.style.CustomMaterialAlertDialog)
                .setTitle("Select Device")
                .setMultiChoiceItems(displayItems, checkedItems, (dialog, which, isChecked) -> checkedItems[which] = isChecked)
                .setPositiveButton("Connect Selected", (dialog, which) -> {
                    for (int i = 0; i < checkedItems.length; i++) {
                        if (checkedItems[i]) {
                            DataSnapshot snap = foundUsers.get(userIds.get(i));
                            if (snap != null) validateAndProceed(snap, currentTag, relation);
                        }
                    }
                })
                .setNegativeButton("Cancel", null).show();
    }

    private void searchByVehicle(String rawInput, String currentTag, String relation) {
        String vehicleInput = rawInput.replaceAll("\\s+", "").toUpperCase();
        profilesRef.orderByChild("vehicleNumber").equalTo(vehicleInput).addListenerForSingleValueEvent(new ValueEventListener() {
            @Override public void onDataChange(@NonNull DataSnapshot s) {
                if (s.exists()) {
                    for (DataSnapshot c : s.getChildren()) validateAndProceed(c, currentTag, relation);
                } else {
                    // SHOW TOAST FIRST
                    boolean isLikelyPhone = rawInput.matches("[+\\d]+");
                    if (isLikelyPhone) {
                        Toast.makeText(context, "No account found for this number", Toast.LENGTH_SHORT).show();
                    } else {
                        Toast.makeText(context, "No matching user found", Toast.LENGTH_SHORT).show();
                    }
                    
                    // PROPER SYNC: Wait 3 seconds so user definitely sees the toast before hiding loader
                    new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
                        if (context instanceof HomeActivity) ((HomeActivity) context).setGlobalLoading(false);
                    }, 3000);
                }
            }
            @Override public void onCancelled(@NonNull DatabaseError e) { if (context instanceof HomeActivity) ((HomeActivity) context).setGlobalLoading(false); }
        });
    }

    private void validateAndProceed(DataSnapshot targetUserSnap, String currentTag, String relation) {
        final String targetId = targetUserSnap.getKey();
        if (targetId == null) {
            if (context instanceof HomeActivity) ((HomeActivity) context).setGlobalLoading(false);
            return;
        }
        
        String type = targetUserSnap.child("type").getValue(String.class);
        String tagForNewContact = currentTag;
        if ("car".equals(type) && (currentTag.equalsIgnoreCase("Others") || currentTag.equalsIgnoreCase("All"))) {
            tagForNewContact = "Auto";
        }
        final String finalTag = tagForNewContact;

        // 1. If searching for the EXACT same ID (this specific device), add directly
        if (targetId.equals(myId)) {
            addContactLocally(targetUserSnap, finalTag, relation);
            if (context instanceof HomeActivity) ((HomeActivity) context).setGlobalLoading(false);
            Toast.makeText(context, "Added to your list", Toast.LENGTH_SHORT).show();
            return;
        }

        // 2. Check local cache
        if (isAlreadySavedLocally(targetId)) {
            addContactLocally(targetUserSnap, finalTag, relation);
            if (context instanceof HomeActivity) ((HomeActivity) context).setGlobalLoading(false);
            Toast.makeText(context, "Contact updated", Toast.LENGTH_SHORT).show();
            return;
        }

        // 4. Check database for existing friendship
        friendsRef.child(myId).child(targetId).get().addOnSuccessListener(snapshot -> {
            if (snapshot.exists() && "Friends".equals(snapshot.getValue(String.class))) {
                addContactLocally(targetUserSnap, finalTag, relation);
                if (context instanceof HomeActivity) ((HomeActivity) context).setGlobalLoading(false);
            } else {
                prepareRequest(targetUserSnap, finalTag, relation);
            }
        }).addOnFailureListener(e -> {
            if (context instanceof HomeActivity) ((HomeActivity) context).setGlobalLoading(false);
        });
    }

    private void autoConnectMyDevice(DataSnapshot targetUserSnap, String tag) {
        String targetId = targetUserSnap.getKey();
        String type = targetUserSnap.child("type").getValue(String.class);
        
        // Logic: If it's a car, and the tag is generic (Others/Search/All), put it in "Auto"
        String finalTag = tag;
        if ("car".equals(type) && (tag.equalsIgnoreCase("Others") || tag.equalsIgnoreCase("Search") || tag.equalsIgnoreCase("All"))) {
            finalTag = "Auto";
        }

        HashMap<String, Object> updates = new HashMap<>();
        updates.put(myId + "/" + targetId, "Friends");
        updates.put(targetId + "/" + myId, "Friends");
        
        DatabaseReference hpRef = database.getReference("history_privacy");
        hpRef.child(myId).child(targetId).setValue(true);
        hpRef.child(targetId).child(myId).setValue(true);

        final String categoryToSave = finalTag;
        friendsRef.updateChildren(updates).addOnSuccessListener(aVoid -> {
            addContactLocally(targetUserSnap, categoryToSave, "Me");
            Toast.makeText(context, "Your device linked successfully", Toast.LENGTH_SHORT).show();
        });
    }

    public void startFriendSync() {
        if (friendSyncListener != null) return;
        friendSyncListener = new ValueEventListener() {
            @Override public void onDataChange(@NonNull DataSnapshot snapshot) {
                for (DataSnapshot friend : snapshot.getChildren()) {
                    String friendId = friend.getKey();
                    if ("Friends".equals(friend.getValue()) && !isAlreadySavedLocally(friendId)) fetchCategoryAndSave(friendId);
                }
            }
            @Override public void onCancelled(@NonNull DatabaseError error) {}
        };
        friendsRef.child(myId).addValueEventListener(friendSyncListener);
    }

    public void stopFriendSync() { if (friendSyncListener != null) { friendsRef.child(myId).removeEventListener(friendSyncListener); friendSyncListener = null; } }

    private void fetchCategoryAndSave(String friendId) {
        if (friendId.equals(DEMO_ACCOUNT_ID)) return;
        friendsReqRef.child(friendId).child(myId).get().addOnSuccessListener(reqTo -> {
            if (reqTo.exists() && reqTo.hasChild("targetCategory")) {
                // I am the SENDER of this request. 
                // We pull the original relation I assigned to them.
                String relation = reqTo.child("relation").getValue(String.class);
                saveWithCategory(friendId, reqTo.child("targetCategory").getValue(String.class), relation != null ? relation : "Friend");
            } else friendsReqRef.child(myId).child(friendId).get().addOnSuccessListener(reqFrom -> {
                // I am the RECEIVER of this request.
                // We pull the reciprocal relation (usually "Friend" to show the sender's name).
                String relation = "Friend";
                if (reqFrom.exists()) {
                    relation = reqFrom.child("reciprocalRelation").getValue(String.class);
                    if (relation == null) relation = "Friend";
                }
                saveWithCategory(friendId, reqFrom.exists() ? reqFrom.child("targetCategory").getValue(String.class) : "Others", relation);
            });
        });
    }

    private void saveWithCategory(String friendId, String firebaseCat, String relation) {
        String cat = "Others";
        if (firebaseCat != null) {
            if (firebaseCat.equalsIgnoreCase("Family")) cat = "Family";
            else if (firebaseCat.equalsIgnoreCase("Friends") || firebaseCat.equalsIgnoreCase("Friend")) cat = "Friends";
            else if (firebaseCat.equalsIgnoreCase("Work")) cat = "Work";
            else if (firebaseCat.equalsIgnoreCase("Auto")) cat = "Auto";
        }
        final String category = cat;
        DatabaseReference hpRef = database.getReference("history_privacy");
        hpRef.child(myId).child(friendId).setValue(true);
        hpRef.child(friendId).child(myId).setValue(true);
        profilesRef.child(friendId).get().addOnSuccessListener(userSnap -> { if (userSnap.exists()) addContactLocally(userSnap, category, relation); });
    }

    public void addContactLocally(DataSnapshot userSnap, String category, String relation) {
        String newUserId = userSnap.getKey();
        String name = userSnap.child("name").getValue(String.class);
        String newPhone = userSnap.child("phone").getValue(String.class);
        String type = userSnap.child("type").getValue(String.class);
        if (type == null) type = "mobile";
        if (relation == null || relation.isEmpty()) relation = "Friend";

        Set<String> currentSet = localPrefs.getStringSet("list", new HashSet<>());
        Set<String> updatedSet = new HashSet<>();
        for (String entry : currentSet) { if (!entry.startsWith(newUserId + "|")) updatedSet.add(entry); }
        updatedSet.add(newUserId + "|" + category + "|" + name + "|" + (newPhone != null ? newPhone : "") + "|" + type + "|" + relation);
        localPrefs.edit().putStringSet("list", updatedSet).apply();
        if (listener != null) listener.onContactsUpdated();
    }

    public boolean isAlreadySavedLocally(String id) {
        Set<String> savedSet = localPrefs.getStringSet("list", new HashSet<>());
        for (String s : savedSet) { if (s.startsWith(id + "|")) return true; }
        return false;
    }

    private boolean isAlreadyInThisCategory(String id, String category) {
        Set<String> savedSet = localPrefs.getStringSet("list", new HashSet<>());
        String matchPattern = id + "|" + category + "|";
        for (String s : savedSet) { if (s.startsWith(matchPattern)) return true; }
        return false;
    }

    private void prepareRequest(DataSnapshot targetUserSnapshot, String category, String relation) {
        String targetId = targetUserSnapshot.getKey();
        String targetName = targetUserSnapshot.child("name").getValue(String.class);
        profilesRef.child(myId).get().addOnSuccessListener(snapshot -> {
            String myName = snapshot.child("name").getValue(String.class);
            String myPic = snapshot.child("profilePic").getValue(String.class);
            sendFirebaseRequest(targetId, targetName, myName != null ? myName : "User " + myId, myPic != null ? myPic : "", category, relation);
        }).addOnFailureListener(e -> {
            if (context instanceof HomeActivity) ((HomeActivity) context).setGlobalLoading(false);
        });
    }

    private void sendFirebaseRequest(String targetId, String targetName, String myName, String myPic, String category, String relation) {
        DatabaseReference requestRef = friendsReqRef.child(targetId).child(myId);
        HashMap<String, Object> data = new HashMap<>();
        data.put("fromId", myId);
        data.put("fromName", myName);
        data.put("fromPic", myPic);
        data.put("fromType", "mobile");
        data.put("targetCategory", category);
        
        // 'relation' is what the SENDER called the target (e.g., "Dad")
        data.put("relation", relation);
        
        // 'reciprocalRelation' is what the TARGET should call the sender.
        // As requested, we use "Friend" for ambiguous family roles to ensure the name is displayed.
        data.put("reciprocalRelation", getReciprocalRelation(relation));
        
        data.put("status", "pending");
        data.put("timestamp", System.currentTimeMillis());
        requestRef.setValue(data).addOnSuccessListener(aVoid -> {
            if (context instanceof HomeActivity) ((HomeActivity) context).setGlobalLoading(false);
            Toast.makeText(context, "Request sent to " + targetName, Toast.LENGTH_LONG).show();
        }).addOnFailureListener(e -> {
            if (context instanceof HomeActivity) ((HomeActivity) context).setGlobalLoading(false);
        });
    }

    private String getReciprocalRelation(String relation) {
        if (relation == null) return "Friend";
        String r = relation.toLowerCase().trim();
        
        // If the user adds someone with a family title, we avoid guessing 
        // a reciprocal "Child" or "Parent" label since we don't know the sender's 
        // gender/role. Returning "Friend" ensures the recipient sees the sender's actual name.
        if (r.equals("son") || r.equals("daughter") || 
            r.equals("dad") || r.equals("father") || 
            r.equals("mom") || r.equals("mother") ||
            r.equals("brother") || r.equals("sister") ||
            r.equals("spouse")) {
            return "Friend";
        }
        
        // Spouses
        if (r.equals("husband")) return "Wife";
        if (r.equals("wife")) return "Husband";

        return "Friend"; // Default to Friend for everything else to show Name
    }

    private void showUpgradeExplanation(String title, String message) {
        new MaterialAlertDialogBuilder(context, R.style.CustomMaterialAlertDialog)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton("Upgrade Now", (dialog, which) -> {
                    if (listener != null) listener.onUpgradeRequired("");
                })
                .setNegativeButton("Later", null)
                .show();
    }

    public void deleteContactLocally(String userId) {
        Set<String> savedSet = localPrefs.getStringSet("list", new HashSet<>());
        Set<String> newSet = new HashSet<>();
        for (String entry : savedSet) { if (!entry.startsWith(userId + "|")) newSet.add(entry); }
        localPrefs.edit().putStringSet("list", newSet).apply();
        friendsRef.child(myId).child(userId).removeValue();
        friendsRef.child(userId).child(myId).removeValue();
        DatabaseReference hpRef = database.getReference("history_privacy");
        hpRef.child(myId).child(userId).removeValue();
        hpRef.child(userId).child(myId).removeValue();
        // database.getReference("alerts").child(myId).child(userId).removeValue();
        new Thread(() -> AppDatabase.getInstance(context).notificationDao().deleteNotificationsByUserId(userId)).start();
    }
}
