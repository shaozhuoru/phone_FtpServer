package com.zhuoru.ftpserver;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.util.Collections;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;

/**
 * 网络工具类：检测手机本机 IP 是否属于三大私有网段。
 * 私有网段：192.168.0.0/16、10.0.0.0/8、172.16.0.0/12
 */
public final class NetworkUtils {

    private NetworkUtils() {
    }

    /**
     * 判断一个 IPv4 地址是否属于三大私有网段之一。
     */
    public static boolean isPrivateIpv4(InetAddress address) {
        if (!(address instanceof Inet4Address)) {
            return false;
        }
        byte[] b = address.getAddress();
        int first = b[0] & 0xFF;
        int second = b[1] & 0xFF;
        // 10.0.0.0/8
        if (first == 10) {
            return true;
        }
        // 192.168.0.0/16
        if (first == 192 && second == 168) {
            return true;
        }
        // 172.16.0.0/12  (172.16.x.x ~ 172.31.x.x)
        if (first == 172 && second >= 16 && second <= 31) {
            return true;
        }
        return false;
    }

    /**
     * 返回本机第一个私有网段 IPv4 地址；如果不存在（例如公网 IP），返回 null。
     */
    public static String getPrivateIpv4() {
        try {
            for (NetworkInterface ifc : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ifc.isUp() || ifc.isLoopback()) {
                    continue;
                }
                for (InterfaceAddress addr : ifc.getInterfaceAddresses()) {
                    InetAddress a = addr.getAddress();
                    if (isPrivateIpv4(a)) {
                        return a.getHostAddress();
                    }
                }
            }
        } catch (Exception ignored) {
            // 忽略枚举异常，视为无可用私有 IP
        }
        return null;
    }

    /**
     * 返回本机第一个非回环 IPv4 地址（可能为公网），用于提示用户当前 IP。
     */
    public static String getFirstIpv4() {
        try {
            for (NetworkInterface ifc : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ifc.isUp() || ifc.isLoopback()) {
                    continue;
                }
                for (InterfaceAddress addr : ifc.getInterfaceAddresses()) {
                    InetAddress a = addr.getAddress();
                    if (a instanceof Inet4Address) {
                        return a.getHostAddress();
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    /**
     * 当前活动网络的类型描述（Wi-Fi / 移动网络 / 无网络）。
     */
    public static String getNetworkTypeLabel(Context context) {
        try {
            ConnectivityManager cm = (ConnectivityManager) context.getApplicationContext()
                    .getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) {
                return "未知";
            }
            Network network = cm.getActiveNetwork();
            if (network == null) {
                return "无网络";
            }
            NetworkCapabilities caps = cm.getNetworkCapabilities(network);
            if (caps == null) {
                return "未知";
            }
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                return "Wi-Fi";
            }
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) {
                return "移动数据";
            }
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) {
                return "有线网络";
            }
            return "其他网络";
        } catch (Exception e) {
            return "未知";
        }
    }
}