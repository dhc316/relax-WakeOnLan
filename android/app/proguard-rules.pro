-keep class com.quickwake.app.core.** { *; }
-keep class com.quickwake.app.core.QuickWakeWidgetProvider { *; }
-keep class com.quickwake.app.core.QuickWakeTileService { *; }

# OkHttp / Okio optional platform classes
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
