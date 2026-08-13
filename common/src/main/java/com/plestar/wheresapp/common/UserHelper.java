package com.plestar.wheresapp.common;

import androidx.annotation.NonNull;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;
import com.google.firebase.storage.FirebaseStorage;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

public class UserHelper {

    public interface OnComplete {
        void onFinished();
        void onFailed(String error);
    }

    public interface OnAccountFound {
        void onFound(String existingId, Map<String, Object> data);
        void onNotFound();
        void onError(String error);
    }

    public static void findAndCleanupAccounts(String phone, String type, OnAccountFound callback) {
        DatabaseReference usersRef = FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL).getReference("users");
        
        // 1. Prepare search terms (Exhaustive variations)
        String cleanPhone = phone.replaceAll("[^0-9]", "");
        String searchPlus = "+" + cleanPhone;
        String searchRaw = cleanPhone;
        
        // 2. We perform two parallel searches to catch +1 and 1 variations
        usersRef.orderByChild("phone").equalTo(searchPlus).addListenerForSingleValueEvent(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot s1) {
                usersRef.orderByChild("phone").equalTo(searchRaw).addListenerForSingleValueEvent(new ValueEventListener() {
                    @Override
                    public void onDataChange(@NonNull DataSnapshot s2) {
                        Map<String, DataSnapshot> combined = new HashMap<>();
                        if (s1.exists()) for (DataSnapshot d : s1.getChildren()) combined.put(d.getKey(), d);
                        if (s2.exists()) for (DataSnapshot d : s2.getChildren()) combined.put(d.getKey(), d);

                        if (combined.isEmpty()) {
                            callback.onNotFound();
                        } else {
                            processSearchMatches(combined, type, usersRef, callback);
                        }
                    }
                    @Override public void onCancelled(@NonNull DatabaseError error) { callback.onError(error.getMessage()); }
                });
            }
            @Override public void onCancelled(@NonNull DatabaseError error) { callback.onError(error.getMessage()); }
        });
    }

    private static void processSearchMatches(Map<String, DataSnapshot> matches, String type, DatabaseReference usersRef, OnAccountFound callback) {
        DataSnapshot bestMatch = null;
        long latestTime = -1;
        java.util.List<String> toDelete = new java.util.ArrayList<>();

        for (DataSnapshot userSnap : matches.values()) {
            String foundType = userSnap.child("type").getValue(String.class);
            if (foundType == null) foundType = "mobile";

            if (type.equalsIgnoreCase(foundType)) {
                Long lastUpdated = userSnap.child("lastUpdated").getValue(Long.class);
                long luVal = (lastUpdated != null) ? lastUpdated : -1L;
                if (luVal > latestTime) {
                    if (bestMatch != null) toDelete.add(bestMatch.getKey());
                    bestMatch = userSnap;
                    latestTime = luVal;
                } else {
                    toDelete.add(userSnap.getKey());
                }
            }
        }

        if (bestMatch != null) {
            // Clean up older duplicates in background with notification signal
            for (String id : toDelete) {
                if (id == null) continue;
                DatabaseReference oldRef = usersRef.child(id);
                oldRef.child("loggedOutElsewhere").setValue(true);
                oldRef.child("logoutMessage").setValue("Duplicate account removed during login.");
                
                // Wait 30 seconds for the old device to vibrate/notify before wiping it
                final String deleteId = id;
                new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
                    deleteUserCompletely(deleteId);
                }, 30000);
            }
            
            @SuppressWarnings("unchecked")
            Map<String, Object> data = (Map<String, Object>) bestMatch.getValue();
            callback.onFound(bestMatch.getKey(), data);
        } else {
            callback.onNotFound();
        }
    }

    public static void saveUserProfile(String myId, Map<String, Object> updates, OnComplete listener) {
        DatabaseReference db = FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL).getReference();
        DatabaseReference usersRef = db.child("users");
        DatabaseReference profileRef = usersRef.child(myId);

        // SECURITY FIX: Always include the real Firebase Auth UID to satisfy Google's Security Rules
        if (com.google.firebase.auth.FirebaseAuth.getInstance().getCurrentUser() != null) {
            updates.put("authUid", com.google.firebase.auth.FirebaseAuth.getInstance().getCurrentUser().getUid());
        }

        // 1. First, check if this user already exists to prevent unnecessary creation/migration logic
        profileRef.addListenerForSingleValueEvent(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot existingSnap) {
                boolean isNewRegistration = !existingSnap.exists();
                
                // 2. Save/Update profile
                profileRef.updateChildren(updates).addOnCompleteListener(task -> {
                    if (!task.isSuccessful()) {
                        if (listener != null) listener.onFailed(task.getException() != null ? task.getException().getMessage() : "Save failed");
                        return;
                    }

                    // 3. Only run migration/cleanup if this is a NEW registration (Onboarding)
                    // If it's just a profile update, we don't want to delete other accounts or clone again.
                    if (isNewRegistration && updates.containsKey("phone")) {
                        handleAccountMigration(myId, updates, usersRef, listener);
                    } else {
                        if (listener != null) listener.onFinished();
                    }
                });
            }

            @Override public void onCancelled(@NonNull DatabaseError error) {
                if (listener != null) listener.onFailed(error.getMessage());
            }
        });
    }

    private static void handleAccountMigration(String myId, Map<String, Object> updates, DatabaseReference usersRef, OnComplete listener) {
        String rawPhone = (String) updates.get("phone");
        final String currentType = (updates.get("type") == null) ? "mobile" : (String) updates.get("type");
        String phone = CountryHelper.formatPhoneNumber(rawPhone, "+91");

        com.google.firebase.database.Query migrationQuery = usersRef.orderByChild("phone").equalTo(phone);
        migrationQuery.keepSynced(true);
        migrationQuery.addListenerForSingleValueEvent(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                String idToCloneFrom = null;
                String idToDelete = null;

                for (DataSnapshot userSnap : snapshot.getChildren()) {
                    String foundId = userSnap.getKey();
                    if (foundId == null || foundId.equals(myId)) continue;

                    String foundType = userSnap.child("type").getValue(String.class);
                    String effectiveFoundType = (foundType == null) ? "mobile" : foundType;
                    
                    if (currentType.equals(effectiveFoundType)) {
                        // Matching device type -> This is a replacement/re-login. Wipe the old one.
                        idToCloneFrom = foundId;
                        idToDelete = foundId;
                        break; 
                    } else {
                        // Different device type (e.g. Mobile finding a Car) -> Just clone data, don't delete.
                        idToCloneFrom = foundId; 
                    }
                }

                if (idToCloneFrom != null) {
                    final String finalDeleteId = idToDelete;
                    final boolean isSameType = (finalDeleteId != null);
                    
                    if (isSameType) {
                        // Notify the old device to logout before we delete its account node
                        usersRef.child(finalDeleteId).child("loggedOutElsewhere").setValue(true);
                    }

                    // If same device type (Relogin): Migrate everything (friends + history)
                    // If different device type (Adding Car): ONLY migrate friends, NOT history/logs
                    migrateOldAccountData(idToCloneFrom, myId, !updates.containsKey("profilePic"), isSameType, new OnComplete() {
                        @Override
                        public void onFinished() {
                            if (finalDeleteId != null) {
                                // Give the old device 3 seconds to receive the logout signal before wiping the node
                                new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
                                    deleteUserCompletely(finalDeleteId);
                                }, 3000);
                            }
                            if (listener != null) listener.onFinished();
                        }
                        @Override public void onFailed(String error) { if (listener != null) listener.onFinished(); }
                    });
                } else {
                    if (listener != null) listener.onFinished();
                }
            }
            @Override public void onCancelled(@NonNull DatabaseError error) { if (listener != null) listener.onFinished(); }
        });
    }

    public static void deleteUserCompletely(String userId) {
        deleteUserCompletely(userId, null);
    }

    public static void deleteUserCompletely(String userId, OnComplete listener) {
        if (userId == null || userId.trim().isEmpty()) {
            if (listener != null) listener.onFailed("Invalid User ID");
            return;
        }

        DatabaseReference db = FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL).getReference();
        
        // 1. Delete user from all primary folders
        AtomicInteger pendingPrimary = new AtomicInteger(8); // users + 7 other nodes
        Runnable checkPrimary = () -> {
            if (pendingPrimary.decrementAndGet() == 0) {
                if (listener != null) listener.onFinished();
            }
        };

        db.child("users").child(userId).removeValue().addOnCompleteListener(t -> checkPrimary.run());
        String[] nodes = {"alerts", "friends", "tracking_logs", "friend_requests", "user_routes", "history_privacy", "locations"};
        for (String node : nodes) {
            db.child(node).child(userId).removeValue().addOnCompleteListener(t -> checkPrimary.run());
        }
        
        // 2. Clean up references to this user in other users' folders (Background cleanup)
        String[] cleanupNodes = {"friends", "history_privacy", "alerts", "friend_requests"};
        for (String nodeName : cleanupNodes) {
            db.child(nodeName).addListenerForSingleValueEvent(new ValueEventListener() {
                @Override
                public void onDataChange(@NonNull DataSnapshot nodeSnap) {
                    for (DataSnapshot otherUser : nodeSnap.getChildren()) {
                        if (otherUser.hasChild(userId)) {
                            otherUser.child(userId).getRef().removeValue();
                        }
                    }
                }
                @Override public void onCancelled(@NonNull DatabaseError error) {}
            });
        }

        // 3. Delete Profile Picture from Firebase Storage
        try {
            FirebaseStorage.getInstance()
                    .getReference("profile_pics")
                    .child(userId + ".jpg")
                    .delete();
        } catch (Exception ignored) {}
    }

    private static void migrateOldAccountData(String oldId, String newId, boolean shouldCopyPic, boolean fullMigration, OnComplete migrationListener) {
        DatabaseReference db = FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL).getReference();
        
        // Comprehensive list of nodes. 
        // If not fullMigration, we exclude user_routes and tracking_logs to keep histories separate.
        String[] nodes;
        if (fullMigration) {
            nodes = new String[]{"friends", "history_privacy", "alerts", "friend_requests", "locations", "user_routes", "tracking_logs"};
        } else {
            nodes = new String[]{"friends", "history_privacy", "alerts", "friend_requests"};
        }

        AtomicInteger pendingNodes = new AtomicInteger(nodes.length + (shouldCopyPic ? 1 : 0));

        Runnable checkDone = () -> {
            if (pendingNodes.decrementAndGet() == 0) {
                updateExternalReferences(oldId, newId);
                if (migrationListener != null) migrationListener.onFinished();
            }
        };

        if (shouldCopyPic) {
            db.child("users").child(oldId).child("profilePic").get().addOnSuccessListener(snapshot -> {
                if (snapshot.exists()) {
                    db.child("users").child(newId).child("profilePic").setValue(snapshot.getValue()).addOnCompleteListener(t -> checkDone.run());
                } else {
                    checkDone.run();
                }
            }).addOnFailureListener(e -> checkDone.run());
        }

        for (String node : nodes) {
            if ("alerts".equals(node)) {
                // 3. Special handling for Global Alerts: only migrate global_settings, not per-user overrides
                db.child(node).child(oldId).child("global_settings").get().addOnSuccessListener(snapshot -> {
                    if (snapshot.exists()) {
                        db.child(node).child(newId).child("global_settings").setValue(snapshot.getValue()).addOnCompleteListener(t -> checkDone.run());
                    } else {
                        checkDone.run();
                    }
                }).addOnFailureListener(e -> checkDone.run());
            } else {
                db.child(node).child(oldId).get().addOnSuccessListener(snapshot -> {
                    if (snapshot.exists()) {
                        db.child(node).child(newId).setValue(snapshot.getValue()).addOnCompleteListener(t -> checkDone.run());
                    } else {
                        checkDone.run();
                    }
                }).addOnFailureListener(e -> checkDone.run());
            }
        }
    }

    private static void updateExternalReferences(String oldId, String newId) {
        DatabaseReference db = FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL).getReference();
        // Important: Link the new ID into the existing friend ecosystem
        db.child("friends").child(newId).addListenerForSingleValueEvent(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                for (DataSnapshot child : snapshot.getChildren()) {
                    String otherUid = child.getKey();
                    if (otherUid != null && !otherUid.equals(newId)) {
                        // 1. Copy Friendship
                        db.child("friends").child(otherUid).child(oldId).get().addOnSuccessListener(s -> {
                            if (s.exists()) db.child("friends").child(otherUid).child(newId).setValue(s.getValue());
                        });
                        // 2. Copy Privacy Setting
                        db.child("history_privacy").child(otherUid).child(oldId).get().addOnSuccessListener(s -> {
                            if (s.exists()) db.child("history_privacy").child(otherUid).child(newId).setValue(s.getValue());
                        });
                        // 3. Copy Friend Requests (To preserve categories)
                        db.child("friend_requests").child(otherUid).child(oldId).get().addOnSuccessListener(s -> {
                            if (s.exists()) db.child("friend_requests").child(otherUid).child(newId).setValue(s.getValue());
                        });
                    }
                }
            }
            @Override public void onCancelled(@NonNull DatabaseError error) {}
        });
    }
}
