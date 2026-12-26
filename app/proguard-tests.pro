# Only for device tests of the shrunk QA build. Never part of a published APK.
# The test APK links to these classes. Resources, Room, SQLCipher, RE2 and other libraries stay shrunk.
-keep class com.sonara.app.** { *; }
-keep class kotlin.** { *; }
-keep class kotlinx.coroutines.** { *; }
-keep class androidx.compose.** { *; }
-keep class androidx.lifecycle.** { *; }
-keep class androidx.activity.** { *; }
-keep class androidx.savedstate.** { *; }
-keep class androidx.core.** { *; }
-keep class androidx.tracing.** { *; }
-keep class androidx.room.** { *; }
-keep class androidx.sqlite.** { *; }
-keep class androidx.collection.** { *; }
-keep class androidx.concurrent.** { *; }
-keep class androidx.annotation.** { *; }
-keep class com.google.common.util.concurrent.** { *; }
