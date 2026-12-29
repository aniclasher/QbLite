# libtorrent4j & SWIG native bindings
-keep class org.libtorrent4j.** { *; }
-keep class org.libtorrent4j.swig.** { *; }
-dontwarn org.libtorrent4j.**
-dontwarn org.libtorrent4j.swig.**

# Keep native methods everywhere
-keepclassmembers class * {
    native <methods>;
}

# Keep our app models if inspected via reflection
-keep class com.qblite.app.model.** { *; }
