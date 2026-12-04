# Keep Glance ActionCallback zero-arg constructors under R8
-keep class * implements androidx.glance.appwidget.action.ActionCallback {
    public <init>();
}

# Keep Firestore models and Room entities
-keepattributes Signature,InnerClasses,EnclosingMethod
-keepclassmembers class * {
    @com.google.firebase.firestore.PropertyName <fields>;
    @com.google.firebase.firestore.PropertyName <methods>;
    @com.google.firebase.firestore.DocumentId <fields>;
    @com.google.firebase.firestore.ServerTimestamp <fields>;
}
-keep class com.example.data.remote.** { *; }
-keep class com.example.domain.model.** { *; }
