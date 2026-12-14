# Keep CameraX / MediaStore model classes referenced via reflection-free but safe defaults.
-keep class androidx.camera.** { *; }
-dontwarn androidx.camera.**

# AdMob / Play Services
-keep class com.google.android.gms.ads.** { *; }
-dontwarn com.google.android.gms.**

# Guava is pulled in by CameraX (ListenableFuture) — silence optional-dependency warnings.
-dontwarn com.google.common.**
-dontwarn com.google.errorprone.annotations.**
-dontwarn com.google.j2objc.annotations.**
-dontwarn org.checkerframework.**
-dontwarn javax.annotation.**

# Keep Kotlin metadata for reflective access in release builds.
-keepattributes *Annotation*, InnerClasses

# Kakao SDK (v2-share) — 카카오톡 공식 공유 (v1.1.10)
#  템플릿·업로드 응답 모델은 kotlinx.serialization 이 이름으로 읽고, 카톡 실행 인텐트·키 해시 계산도
#  SDK 내부 클래스를 거친다. 이름이 바뀌지 않게 SDK 전체를 그대로 둔다(늘어나는 크기는 작은 편).
-keep class com.kakao.sdk.** { *; }
-dontnote com.kakao.sdk.**
-dontwarn com.kakao.sdk.**

# OkHttp (카카오 SDK 가 끌어오는 HTTP 클라이언트) — JVM 전용 TLS 제공자는 안드로이드에 없다 (v1.1.10)
-dontwarn org.bouncycastle.jsse.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
-dontwarn org.bouncycastle.**
