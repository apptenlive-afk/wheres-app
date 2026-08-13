package com.plestar.wheresapp;

import java.util.ArrayList;
import java.util.List;

public class ContactAlert {
    public boolean timeEnabled = false;
    public boolean locationEnabled = false;
    public boolean distanceEnabled = false;

    // Time: stored in minutes (e.g., 1, 2, 60, 120)
    public int timeInterval = 1;

    // Distance: stored in meters (e.g., 1000, 2000, 5000)
    public int distanceInterval = 1000;

    public List<String> targetLocations = new ArrayList<>();
    public long targetTimestamp = 0; // Keep this for the specific time alert if needed
    public boolean speedEnabled;
    public float speedLimit; // e.g., 80.0

    // Battery Alert Fields
    public boolean batteryEnabled;
    public int batteryThreshold;
    public ContactAlert() {}
}