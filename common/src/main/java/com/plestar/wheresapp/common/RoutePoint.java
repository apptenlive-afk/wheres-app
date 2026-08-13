package com.plestar.wheresapp.common;

public class RoutePoint {
    public double latitude;
    public double longitude;
    public long lastUpdated;
    public String tempAddress;
    public float speed;
    public int battery;
    public String city;
    public String state;
    public long stayEndTime; // Local use for timeline durations

    public RoutePoint() {
        // Required for Firebase
    }
}