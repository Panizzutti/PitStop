# The serialization runtime contributes consumer rules for @Serializable models.
-keepattributes *Annotation*, InnerClasses, EnclosingMethod

# ML Kit discovers these classes by name at runtime. R8 full mode can otherwise
# keep the class but strip the public no-argument constructor.
-keep class * implements com.google.firebase.components.ComponentRegistrar {
    public <init>();
}
-keep class com.google.mlkit.vision.text.bundled.common.BundledTextRecognizerCreator { *; }
-keep class com.google.android.gms.dynamite.descriptors.com.google.mlkit.** { *; }
# The private on-device scanner uses LiteRT-LM JNI and Kotlin reflection.
-keep class com.google.ai.edge.litertlm.** { *; }
# ONNX Runtime uses JNI. Its optional telemetry provider is removed in the manifest.
-keep class ai.onnxruntime.** { *; }
