# Baby Growth v5.0 Release R8 Keep Rules

-keepattributes SourceFile,LineNumberTable,*Annotation*,Signature,InnerClasses,EnclosingMethod

# WorkManager workers (persisted by fully-qualified class name across app upgrades)
-keep class com.family.babygrowth.work.VaccineReminderWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
-keep class com.family.babygrowth.data.sync.WebDavAutoBackupWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

# Room database, generated implementation, entities, and type converters
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class com.family.babygrowth.** { *; }
-keep class com.family.babygrowth.data.db.AppDatabase_Impl { *; }
-keep class com.family.babygrowth.data.db.BabyTypeConverters { *; }

# kotlinx.serialization models & generated serializers in app package
-keepattributes RuntimeVisibleAnnotations,AnnotationDefault
-keepclassmembers class com.family.babygrowth.** {
    *** Companion;
}
-keepclasseswithmembers class com.family.babygrowth.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.family.babygrowth.**$$serializer { *; }
-keepclassmembers class com.family.babygrowth.** {
    *** write$Self(...);
}

# Keep app enums intact for valueOf() and serialization
-keep enum com.family.babygrowth.** { *; }
