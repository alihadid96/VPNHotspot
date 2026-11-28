# Keep line numbers for readable crash reports.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# JNI: hev-socks5-tunnel looks up this class and its native methods by name.
-keep class com.vpnhotspot.share.client.TProxyService { *; }
