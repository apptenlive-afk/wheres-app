# Implementation Plan - Total Identity Sync & Reliable Cleanup

I will resolve the duplicate account issue by making the identity search significantly more aggressive and ensuring that security notifications are delivered to old devices before their data is wiped.

## User Review Required

> [!IMPORTANT]
> **Delayed Deletion for Security**: To ensure the "old" device actually receives the **Security Alert** notification, I will increase the deletion delay to **30 seconds**. This gives the background service on the old device enough time to sync the "Logout" signal before its database node is permanently removed.

## Proposed Changes

### [Common Module]

#### [MODIFY] [UserHelper.java](file:///C:/Users/Plestar/StudioProjects/LiveTrackerApp/common/src/main/java/com/plestar/wheresapp/common/UserHelper.java)
- **Aggressive Identity Search**:
    - Search for the phone number with and without the `+` prefix simultaneously.
    - Search for the phone number formatted for common country codes (like +91) if it's a 10-digit input.
- **Improved Duplicate Handling**:
    - In `processSearchMatches`, strictly group by `phone` and `type`.
    - If multiple matches are found, **only the single latest account** is returned to the app.
    - All others are marked as `loggedOutElsewhere = true` and queued for a **30-second delayed deletion**.
- **Code Cleanup**: Remove extra braces and ensure the class structure is valid.

### [App Layer: Mobile]

#### [MODIFY] [LocationService.java](file:///C:/Users/Plestar/StudioProjects/LiveTrackerApp/app/src/main/java/com/plestar/wheresapp/LocationService.java)
- **High-Priority Security Listener**:
    - Remove the `isFirstFiring` skip for the `loggedOutElsewhere` flag.
    - If the flag is already `true` when the service starts (e.g., after a fresh boot on an old device), it must trigger the logout notification immediately.
- **Session Termination**:
    - Ensure the system notification is "Ongoing" so the user cannot simply swipe it away. It must be dismissed by clicking "OK" to log out.

### [App Layer: Wear OS]

#### [MODIFY] [WearOnboardingActivity.java](file:///C:/Users/Plestar/StudioProjects/LiveTrackerApp/wear/src/main/java/com/plestar/wheresapp/wear/WearOnboardingActivity.java)
- Ensure the account search uses the same aggressive logic as the mobile app.

## Verification Plan

### Manual Verification
1.  **Duplicate Prevention**:
    *   Log in with a phone number that already has two accounts in Firebase (as in your image).
    *   **Success**: Verify the app logs you into the newest one (`bestMatch`) and **never** creates a third ID.
2.  **Background Notification**:
    *   On Device A (Old), leave the app in the background.
    *   Log into Device B (New) with the same number.
    *   **Success**: Device A must show a **System Notification** with the megaphone icon within 10-15 seconds.
3.  **Database Cleanup**:
    *   Wait 30 seconds after the login on Device B.
    *   **Success**: Check Firebase and verify that the duplicate account node (and all its sub-folders) has been deleted.
