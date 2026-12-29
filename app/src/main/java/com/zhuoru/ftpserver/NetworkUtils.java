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
 * 网络工具类：检测手机本机 IP 是否属于本地局域网 192.168.0.0/16 网段。
 * 只有 192.168.x.x 视为本地局域网，其他网段（含 10.x、172.16-31.x、公网）一律视为非本地局域网。
 */
public final class NetworkUtils {

    private NetworkUtils() {
    }

    /**
     * 判断一个 IPv4 地址是否属于 192.168.0.0/16 网段。
     */
    public static boolean isLanIpv4(InetAddress address) {
        if (!(address instanceof Inet4Address)) {
            return false;
        }
        byte[] b = address.getAddress();
        return (b[0] & 0xFF) == 192 && (b[1] & 0xFF) == 168;
    }

    /**
     * 返回本机第一个 192.168.x.x 局域网 IPv4 地址；
     * 如果不存在（例如 10.x、172.16-31.x 或公网 IP），返回 null。
     */
    public static String getLanIpv4() {
        try {
            for (NetworkInterface ifc : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ifc.isUp() || ifc.isLoopback()) {
                    continue;
                }
                for (InterfaceAddress addr : ifc.getInterfaceAddresses()) {
                    InetAddress a = addr.getAddress();
                    if (isLanIpv4(a)) {
                        return a.getHostAddress();
                    }
                }
            }
        } catch (Exception ignored) {
            // 忽略枚举异常，视为无可用局域网 IP
        }
        return null;
    }

    /**
     * 返回本机第一个非回环 IPv4 地址（可能为其他网段或公网），用于提示用户当前 IP。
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
                return context.getString(R.string.net_unknown);
            }
            Network network = cm.getActiveNetwork();
            if (network == null) {
                return context.getString(R.string.net_none);
            }
            NetworkCapabilities caps = cm.getNetworkCapabilities(network);
            if (caps == null) {
                return context.getString(R.string.net_unknown);
            }
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                return context.getString(R.string.net_wifi);
            }
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) {
                return context.getString(R.string.net_cellular);
            }
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) {
                return context.getString(R.string.net_wired);
            }
            return context.getString(R.string.net_other);
        } catch (Exception e) {
            return context.getString(R.string.net_unknown);
        }
    }
}