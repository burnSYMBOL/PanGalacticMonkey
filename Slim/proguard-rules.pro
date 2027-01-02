-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# Shorter names for the classes that nothing outside looks up.
-repackageclasses ''

# No file names or line numbers: nobody reports crashes from here.
-renamesourcefileattribute ''

# No notes for developers in a release: they take room, and nobody reads them on a TV.
-assumenosideeffects class android.util.Log {
    public static int *(...);
}
