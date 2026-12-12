# Keep launcher entry points and XML-inflated custom Views intact under R8
-keep class com.glasslite.launcher.ui.home.HomeActivity { *; }
-keep class com.glasslite.launcher.ui.settings.SettingsActivity { *; }

-keepclassmembers class com.glasslite.launcher.ui.custom.LiquidGlassView {
    public <init>(android.content.Context);
    public <init>(android.content.Context, android.util.AttributeSet);
    public <init>(android.content.Context, android.util.AttributeSet, int);
}

-keepclassmembers class com.glasslite.launcher.ui.custom.IosIconView {
    public <init>(android.content.Context);
    public <init>(android.content.Context, android.util.AttributeSet);
    public <init>(android.content.Context, android.util.AttributeSet, int);
}

-keepclassmembers class com.glasslite.launcher.ui.custom.VerticalGlassSlider {
    public <init>(android.content.Context);
    public <init>(android.content.Context, android.util.AttributeSet);
    public <init>(android.content.Context, android.util.AttributeSet, int);
}

-keepclassmembers class com.glasslite.launcher.ui.home.LiteWidgetView {
    public <init>(android.content.Context);
    public <init>(android.content.Context, android.util.AttributeSet);
    public <init>(android.content.Context, android.util.AttributeSet, int);
}

# Strip verbose/debug logging calls in release builds
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}
