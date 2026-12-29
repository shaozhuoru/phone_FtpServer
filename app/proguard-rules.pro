# Apache FtpServer / MINA 混淆保留规则（当前 release 未开启混淆，备用）
-keep class org.apache.mina.** { *; }
-keep class org.apache.ftpserver.** { *; }
-dontwarn org.springframework.**
-dontwarn org.apache.commons.logging.**