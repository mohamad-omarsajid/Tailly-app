# Tailly's R8 rules (release builds). Libraries bring their own; these cover what Tailly reaches by name.

# Backups are JSON made by kotlinx.serialization: keep the @Serializable classes and their generated serializers
-keepclassmembers @kotlinx.serialization.Serializable class com.umar.tailly.** {
    *** Companion;
    *** INSTANCE;
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.umar.tailly.**$$serializer { *; }

# Enums are saved by name in the database and in backups (Room converters, valueOf)
-keepclassmembers enum com.umar.tailly.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Widgets and broadcast receivers are created by Android from the manifest (kept by AAPT rules already);
# their names also appear in pending intents, so keep them readable in crash reports
-keepnames class com.umar.tailly.widget.** { *; }
-keepnames class com.umar.tailly.notify.** { *; }

# Crash reports stay readable: line numbers kept, file names hidden
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Screens (Fragments, sheets, dialogs) are re-created by CLASS NAME: by Android after the app was in the
# background, and by Money's sections (FragmentFactory.instantiate). Keep their names and empty constructors.
-keep class * extends androidx.fragment.app.Fragment { <init>(); }
-keepnames class * extends androidx.fragment.app.Fragment
# ViewModels are made by our factories (not by name), but keep their constructors safe for SavedState
-keepclassmembers class * extends androidx.lifecycle.ViewModel { <init>(...); }
