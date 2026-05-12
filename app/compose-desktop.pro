# ProGuard rules for pda-cross release build.
#
# Compose Desktop ships a base ruleset (covers Compose runtime, Skiko,
# Coroutines). Rules below cover this project's third-party reflection/JNI
# entry points that the base ruleset does not know about.

# Application entry point.
-keep public class cross.pda.app.MainKt {
    public static void main(java.lang.String[]);
}

# SLF4J: simple binder is loaded via ServiceLoader.
-keep class org.slf4j.simple.** { *; }
-keep class org.slf4j.spi.** { *; }

# SQLite JDBC: DriverManager loads org.sqlite.JDBC by name; the driver
# resolves native libraries via reflection-based class names.
-keep class org.sqlite.** { *; }
-keep interface org.sqlite.** { *; }
-keepclassmembers class org.sqlite.** { *; }

# BouncyCastle: providers registered via java.security and SPI.
-keep class org.bouncycastle.** { *; }
-keepclassmembers class org.bouncycastle.** { *; }

# jSerialComm: JNI calls native methods on these classes.
-keep class com.fazecast.jSerialComm.** { *; }
-keepclassmembers class com.fazecast.jSerialComm.** {
    native <methods>;
    <fields>;
}

# kotlinx.coroutines: ProGuard's optimizer rewrites parameter types of
# anonymous lambda classes (JobKt__JobKt$invokeOnCompletion$1 → Function1),
# which produces VerifyError at runtime. Keep entire package intact.
-keep class kotlinx.coroutines.** { *; }
-keepclassmembers class kotlinx.coroutines.** { *; }
-keep class * implements kotlinx.coroutines.internal.MainDispatcherFactory
-keep class * implements kotlinx.coroutines.CoroutineExceptionHandler
-keepclassmembers class kotlin.coroutines.SafeContinuation {
    volatile <fields>;
}

# Coroutines optional debug-agent + JRE-version probes.
-dontwarn java.lang.instrument.**
-dontwarn sun.misc.Signal
-dontwarn sun.misc.SignalHandler
-dontwarn java.lang.ClassValue

# Preserve annotations and signatures that Compose/Kotlin reflection rely on.
-keepattributes *Annotation*, InnerClasses, Signature, EnclosingMethod, Exceptions

# Silence unresolved references for optional/multi-target code paths.
# We don't use kotlinx-serialization, but kotlinx-datetime ships optional
# serializer classes that reference it.
-dontwarn kotlinx.serialization.**
-dontwarn kotlinx.datetime.serializers.**
# Multi-target libs (e.g. jSerialComm Android backend) carry Android refs
# that the JVM classpath does not provide.
-dontwarn android.**
-dontwarn com.fazecast.jSerialComm.android.**
# SLF4J optional descriptor classes.
-dontwarn org.slf4j.event.LoggingEvent
-dontwarn org.slf4j.Marker
