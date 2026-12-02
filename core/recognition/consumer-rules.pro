# ML Kit discovers its components through registrars named in manifest meta-data and created by
# reflection. R8 full mode keeps the class names but strips their constructor and getComponents(),
# so RemoteModelManager.getInstance() returns null in release builds and the editor crashes.
-keep class * implements com.google.firebase.components.ComponentRegistrar {
    public <init>();
    public *;
}
