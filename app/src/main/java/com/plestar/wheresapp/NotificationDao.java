package com.plestar.wheresapp;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.Query;
import androidx.room.RoomWarnings;

import java.util.List;
@Dao
public interface NotificationDao {
    @Insert
    void insert(AppNotification notification);

    @Query("SELECT * FROM notifications WHERE type LIKE '%ALERT%' ORDER BY timestamp DESC")
    LiveData<List<AppNotification>> getAllAlertsOnly();

    @Query("SELECT * FROM notifications ORDER BY timestamp DESC")
    LiveData<List<AppNotification>> getAllNotifications();

    @Query("SELECT COUNT(*) FROM notifications WHERE isRead = 0 AND type = 'GEOFENCING_ALERT'")
    LiveData<Integer> getUnreadZonesCount();

    @Query("SELECT COUNT(*) FROM notifications WHERE isRead = 0 AND type != 'GEOFENCING_ALERT'")
    LiveData<Integer> getUnreadNotificationsCount();

    @Query("SELECT COUNT(*) FROM notifications WHERE isRead = 0 AND type LIKE '%ALERT%'")
    LiveData<Integer> getUnreadActivityCount();

    @Query("UPDATE notifications SET isRead = 1 WHERE isRead = 0 AND type = 'friend_request'")
    void markAllFriendRequestAsRead();

    @Query("UPDATE notifications SET isRead = 1 WHERE isRead = 0 AND type NOT LIKE '%ALERT%'")
    void markAllAsRead();

    @Query("UPDATE notifications SET isRead = 1 WHERE isRead = 0 AND type NOT LIKE '%ALERT%'")
    void markAllSystemAsRead();

    @Query("UPDATE notifications SET isRead = 1 WHERE isRead = 0 AND type != 'GEOFENCING_ALERT'")
    void markAllNotificationsTabItemsAsRead();

    @Query("UPDATE notifications SET isRead = 1 WHERE isRead = 0 AND type LIKE '%ALERT%'")
    void markAllAlertsAsRead();

    @Query("DELETE FROM notifications WHERE timestamp < :cutoff")
    void deleteOldNotifications(long cutoff);

    @SuppressWarnings(RoomWarnings.QUERY_MISMATCH)
    @Query("SELECT title, message, timestamp, type, " +
            "COUNT(CASE WHEN isRead = 0 THEN 1 END) as unreadCount " +
            "FROM notifications " +
            "GROUP BY title " +
            "ORDER BY timestamp DESC")
    LiveData<List<NotificationGroup>> getGroupedNotifications();

    @Query("UPDATE notifications SET isRead = 1 WHERE title = :contactName")
    void markAsReadByContact(String contactName);

    @Query("UPDATE notifications SET isRead = 1 WHERE userId = :userId AND type LIKE '%ALERT%'")
    void markAlertsAsReadByUserId(String userId);

    @Query("SELECT * FROM notifications WHERE userId = :userId AND type = 'alert' ORDER BY timestamp ASC")
    LiveData<List<AppNotification>> getNotificationsByUserId(String userId);

    @Query("SELECT title FROM notifications WHERE userId = :userId AND type LIKE '%ALERT%' LIMIT 1")
    LiveData<List<String>> getTitleByUserId(String userId);

    @Query("SELECT userId, title, message, MAX(timestamp) as timestamp, " +
            "SUM(CASE WHEN isRead = 0 THEN 1 ELSE 0 END) as unreadCount, type " +
            "FROM notifications WHERE type LIKE '%ALERT%' " +
            "GROUP BY userId ORDER BY timestamp DESC")
    LiveData<List<NotificationGroup>> getGroupedAlerts();

    @Query("UPDATE notifications SET isRead = 1 WHERE title = :contactName AND type = 'alert'")
    void markAlertsAsReadByContact(String contactName);

    @Query("SELECT COUNT(*) FROM notifications WHERE type = :type AND isRead = 0")
    LiveData<Integer> getUnreadCountByCategory(String type);

    @Query("SELECT userId, title, message, MAX(timestamp) as timestamp, " +
            "SUM(CASE WHEN isRead = 0 THEN 1 ELSE 0 END) as unreadCount, type " +
            "FROM notifications WHERE type = :type GROUP BY userId ORDER BY timestamp DESC")
    LiveData<List<NotificationGroup>> getContactsByCategory(String type);

    @Query("UPDATE notifications SET isRead = 1 WHERE type = :type AND userId = :targetId")
    void markAsRead(String type, String targetId);

    @Query("SELECT * FROM notifications WHERE userId = :userId AND type = :type ORDER BY timestamp ASC")
    LiveData<List<AppNotification>> getNotificationsByUserIdAndType(String userId, String type);

    @Query("UPDATE notifications SET isRead = 1 WHERE isRead = 0 AND (message LIKE '%' || :zoneName || '%' OR title LIKE '%' || :zoneName || '%') AND type = 'GEOFENCING_ALERT'")
    void markAlertsAsReadByZone(String zoneName);

    @Query("UPDATE notifications SET isRead = 1 WHERE userId = :userId AND type = :type")
    void markAlertsAsReadByUserIdAndType(String userId, String type);

    @Query("SELECT * FROM notifications WHERE userId = :userId AND type LIKE '%ALERT%' " +
            "ORDER BY timestamp DESC")
    LiveData<List<AppNotification>> getAllAlertsByUserId(String userId);

    @Query("DELETE FROM notifications")
    void clearAllNotifications();

    @Query("DELETE FROM notifications WHERE userId = :userId")
    void deleteNotificationsByUserId(String userId);

    @Query("UPDATE notifications SET requestStatus = :status WHERE id = :notificationId")
    void updateRequestStatusById(int notificationId, String status);

    @Query("SELECT COUNT(*) FROM notifications WHERE userId = :userId AND type = :type AND requestStatus = 'pending'")
    int countPendingRequests(String userId, String type);
}