package com.plestar.wheresapp;

import androidx.room.Entity;
import androidx.room.Ignore;
import androidx.room.PrimaryKey;

@Entity(tableName = "notifications")
public class AppNotification {
    @PrimaryKey(autoGenerate = true)
    public int id;
    public String userId;
    public String title;
    public String message;
    public long timestamp;
    public String type; // e.g., "alert", "friend_request"
    public boolean isRead = false;
    public String requestStatus = "pending";
    public String deviceType; // "mobile", "wear", "car"

    public AppNotification() {
    }

    @Ignore
    public AppNotification(String userId, String title, String message, String type) {
        this.userId = userId;
        this.title = title;
        this.message = message;
        this.type = type;
        this.timestamp = System.currentTimeMillis();
        this.isRead = false;
    }
}