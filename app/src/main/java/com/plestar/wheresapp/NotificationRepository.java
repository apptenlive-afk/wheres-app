package com.plestar.wheresapp;

import android.app.Application;
import androidx.lifecycle.LiveData;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class NotificationRepository {
    private NotificationDao notificationDao;
    private ExecutorService executorService;

    public NotificationRepository(Application application) {
        AppDatabase db = AppDatabase.getInstance(application);
        notificationDao = db.notificationDao();
        executorService = Executors.newSingleThreadExecutor();
    }

    public LiveData<List<NotificationGroup>> getGroupedAlerts() {
        return notificationDao.getGroupedAlerts();
    }

    public LiveData<List<AppNotification>> getAllAlertsByUserId(String userId) {
        return notificationDao.getAllAlertsByUserId(userId);
    }

    public LiveData<List<AppNotification>> getAllAlerts() {
        return notificationDao.getAllAlertsOnly();
    }
}
