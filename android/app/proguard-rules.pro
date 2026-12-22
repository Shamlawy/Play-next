# Shrink and optimise, but keep names and line numbers so crash reports read without a retrace step.
# (The repo is public and the app holds no secrets in code, so readable names cost nothing.)
-dontobfuscate
-keepattributes SourceFile,LineNumberTable,*Annotation*,Signature,InnerClasses,EnclosingMethod
# Google's text reader finds its parts by name and makes them with their empty constructor, which the libraries' own rule
# doesn't keep (R8's full mode): without this the camera works in every test and never in the released app.
# tools/android-parts.sh looks for them in the built APK.
-keep class * implements com.google.firebase.components.ComponentRegistrar { <init>(); }
