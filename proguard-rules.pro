# Keep Android Manifest entry points
-keep class org.avium.contacts.ContactsActivity { *; }
-keep class org.avium.contacts.ui.ContactsViewModel { *; }

# Keep Kotlin metadata, annotations, and coroutines internals
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}

# Keep ViewModel constructors instantiated reflectively by ViewModelProvider
-keepclassmembers class * extends androidx.lifecycle.AndroidViewModel {
    public <init>(android.app.Application);
}
-keepclassmembers class * extends androidx.lifecycle.ViewModel {
    public <init>();
}

# Keep FileProvider
-keep class androidx.core.content.FileProvider { *; }
