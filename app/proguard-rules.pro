# Add project specific ProGuard rules here.
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

-keep class com.aroet.ikroguard.data.model.** { *; }
-keep class com.google.android.gms.ads.** { *; }
-keep class com.google.firebase.** { *; }

# IkroGuard: keep the VPN service, receivers and models stable for the system
-keep class com.aroet.ikroguard.data.vpn.LocalVpnService { *; }
-keep class com.aroet.ikroguard.receiver.BootReceiver { *; }
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
