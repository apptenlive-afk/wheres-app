# Firebase Database models - MUST use correct package names
-keep class com.plestar.wheresapp.common.RoutePoint { *; }
-keep class com.plestar.wheresapp.ContactAlert { *; }
-keep class com.plestar.wheresapp.AppNotification { *; }
-keep class com.plestar.wheresapp.UserHistoryFragment$ContactModel { *; }
-keep class com.plestar.wheresapp.ContactsFragment$Contact { *; }

# Keep all classes in common package used for Firebase/Room serialization
-keep class com.plestar.wheresapp.common.** { *; }
-keep class com.plestar.wheresapp.models.** { *; }

# Room persistence
-keep @androidx.room.Entity class * { *; }
-keep class * extends androidx.room.RoomDatabase { *; }
-keep class * { @androidx.room.Dao *; }
-keep class * { @androidx.room.Entity *; }

# Firebase Database
-keepattributes Signature
-keepclassmembers class * {
  @com.google.firebase.database.PropertyName <fields>;
}
-keep class com.google.firebase.** { *; }

# Google Places
-keep class com.google.android.libraries.places.** { *; }
-keep interface com.google.android.libraries.places.** { *; }
-dontwarn com.google.android.libraries.places.**

# Prevent resource shrinking from removing the app icon (Fixes Resources$NotFoundException)
-keep class com.plestar.wheresapp.databinding.** { *; }
-keep class com.plestar.wheresapp.R$mipmap { *; }
-keep class com.plestar.wheresapp.R$drawable { *; }
