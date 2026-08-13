package com.plestar.wheresapp;

import android.app.Application;
import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import java.util.List;

public class NotificationViewModel extends AndroidViewModel {
    private NotificationRepository repository;
    private LiveData<List<AppNotification>> allAlerts;

    public NotificationViewModel(@NonNull Application application) {
        super(application);
        repository = new NotificationRepository(application);
        allAlerts = repository.getAllAlerts();
    }

    public LiveData<List<NotificationGroup>> getGroupedAlerts() {
        return repository.getGroupedAlerts();
    }

    public LiveData<List<AppNotification>> getAllAlertsByUserId(String userId) {
        return repository.getAllAlertsByUserId(userId);
    }

    public LiveData<List<AppNotification>> getAllAlerts() {
        return allAlerts;
    }
}