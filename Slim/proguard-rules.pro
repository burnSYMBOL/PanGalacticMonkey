-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# Shorter names for the classes that nothing outside looks up.
-repackageclasses ''

# No file names or line numbers: nobody reports crashes from here.
-renamesourcefileattribute ''
