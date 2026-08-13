package com.plestar.wheresapp;

import androidx.room.Ignore;

public class NotificationGroup {
    public String userId;
    public String title;      // Contact Name
    public String message;    // Latest message snippet
    public long timestamp;
    public String type;       // Time of last alert
    public int unreadCount;

    public NotificationGroup(String userId, String title, String message, long timestamp, int unreadCount, String type) {
        this.userId = userId;
        this.title = title;
        this.message = message;
        this.timestamp = timestamp;
        this.unreadCount = unreadCount;
        this.type = type;
    }

    // Constructor for other queries
    @Ignore
    public NotificationGroup(String title, String message, long timestamp, String type, int unreadCount) {
        this.title = title;
        this.message = message;
        this.timestamp = timestamp;
        this.type = type;
        this.unreadCount = unreadCount;
    }
    // Add this constructor
    @Ignore
    public NotificationGroup(String userId, String title, String message, long timestamp) {
        this.userId = userId;
        this.title = title;
        this.message = message;
        this.timestamp = timestamp;
        this.type = userId; // For categories, we use the ID as the type
        this.unreadCount = 0;
    }

    // Keep a default constructor for Room/Firebase if needed
    @Ignore
    public NotificationGroup() {}
}