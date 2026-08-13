# Wear OS and Android Auto Integration

This plan outlines the transition of the project to a multi-module architecture to support Wear OS (Watch) and Android Auto (Car) with a focused, minimalist feature set.

## Proposed Changes

### Project Structure & Build Configuration

#### [settings.gradle.kts](file:///C:/Users/Plestar/StudioProjects/LiveTrackerApp/settings.gradle.kts)
- Include new modules: `:common`, `:wear`, and `:car`.

#### [NEW] [build.gradle.kts (common)](file:///C:/Users/Plestar/StudioProjects/LiveTrackerApp/common/build.gradle.kts)
- Shared library containing Firebase dependencies and common data models.

#### [NEW] [build.gradle.kts (wear)](file:///C:/Users/Plestar/StudioProjects/LiveTrackerApp/wear/build.gradle.kts)
- Wear OS specific configuration and dependencies.

#### [NEW] [build.gradle.kts (car)](file:///C:/Users/Plestar/StudioProjects/LiveTrackerApp/car/build.gradle.kts)
- Android for Cars App Library configuration.

---

### [Component: Common Logic]
Extracting shared logic to avoid duplication.

#### [DELETE] [UserHelper.java](file:///C:/Users/Plestar/StudioProjects/LiveTrackerApp/app/src/main/java/com/plestar/wheresapp/UserHelper.java) (Move to common)
#### [DELETE] [RoutePoint.java](file:///C:/Users/Plestar/StudioProjects/LiveTrackerApp/app/src/main/java/com/plestar/wheresapp/RoutePoint.java) (Move to common)

---

### [Component: Wear OS (Watch)]
A lightweight UI optimized for circular screens.

#### [NEW] [WearHomeActivity.java](file:///C:/Users/Plestar/StudioProjects/LiveTrackerApp/wear/src/main/java/com/plestar/wheresapp/WearHomeActivity.java)
- Main screen showing "My ID" and "Share" button.
- Toggle for Privacy (History Visibility).

#### [NEW] [WearRequestsActivity.java](file:///C:/Users/Plestar/StudioProjects/LiveTrackerApp/wear/src/main/java/com/plestar/wheresapp/WearRequestsActivity.java)
- List of pending friend requests with Accept/Decline actions.

---

### [Component: Android Auto (Car)]
Using template-based UI for driving safety.

#### [NEW] [CarAppService.java](file:///C:/Users/Plestar/StudioProjects/LiveTrackerApp/car/src/main/java/com/plestar/wheresapp/CarAppService.java)
- Entry point for Android Auto.

#### [NEW] [CarMainScreen.java](file:///C:/Users/Plestar/StudioProjects/LiveTrackerApp/car/src/main/java/com/plestar/wheresapp/CarMainScreen.java)
- Displays User ID and basic status.
- Link to Pending Requests screen.

---

## Verification Plan

### Automated Tests
- `gradle_build(":common:assembleDebug")`
- `gradle_build(":wear:assembleDebug")`
- `gradle_build(":car:assembleDebug")`

### Manual Verification
- Deploy the Wear OS app to a watch emulator/device and verify ID display and request acceptance.
- Deploy the Car app and verify visibility in the Android Auto Desktop Head Unit (DHU).
