package com.zhuoru.ftpserver;

import org.apache.ftpserver.FtpServer;
import org.apache.ftpserver.FtpServerFactory;
import org.apache.ftpserver.filesystem.nativefs.NativeFileSystemFactory;
import org.apache.ftpserver.ipfilter.IpFilterType;
import org.apache.ftpserver.ipfilter.RemoteIpFilter;
import org.apache.ftpserver.listener.ListenerFactory;

/**
 * 内嵌 Apache FtpServer 的生命周期管理。
 *
 * 要点：
 * - 监听 TCP 3721 端口；
 * - 通过 RemoteIpFilter 白名单限制：只允许三大私有网段的客户端连接
 *   （192.168.0.0/16、10.0.0.0/8、172.16.0.0/12），公网来源直接断开；
 * - 文件系统根目录由用户 homeDirectory 指定。
 */
public class FtpServerManager {

    public static final int FTP_PORT = 3721;

    /** 连接空闲超时（秒） */
    private static final int IDLE_TIMEOUT_SECONDS = 600;

    private FtpServer server;

    /**
     * 启动 FTP 服务。
     *
     * @param username FTP 用户名
     * @param password FTP 密码（已通过校验）
     * @param rootDir  共享根目录（手机存储路径）
     */
    public synchronized void start(String username, String password, String rootDir) throws Exception {
        stopQuietly();

        FtpServerFactory serverFactory = new FtpServerFactory();

        // ---- 监听器：端口 3721 + 私有网段 IP 白名单 ----
        ListenerFactory listenerFactory = new ListenerFactory();
        listenerFactory.setPort(FTP_PORT);
        listenerFactory.setIdleTimeout(IDLE_TIMEOUT_SECONDS);

        RemoteIpFilter ipFilter = new RemoteIpFilter(IpFilterType.ALLOW);
        ipFilter.add("192.168.0.0/16");
        ipFilter.add("10.0.0.0/8");
        ipFilter.add("172.16.0.0/12");
        listenerFactory.setSessionFilter(ipFilter);

        serverFactory.addListener("default", listenerFactory.createListener());

        // ---- 用户（内存中，单用户） ----
        serverFactory.setUserManager(new SingleUserManager(username, password, rootDir));

        // ---- 文件系统：NativeFileSystem，根目录 = 用户 home ----
        NativeFileSystemFactory fsFactory = new NativeFileSystemFactory();
        fsFactory.setCreateHome(true);
        fsFactory.setCaseInsensitive(true);
        serverFactory.setFileSystem(fsFactory);

        server = serverFactory.createServer();
        server.start();
    }

    /**
     * 停止 FTP 服务。
     */
    public synchronized void stop() {
        stopQuietly();
    }

    private void stopQuietly() {
        if (server != null) {
            try {
                server.stop();
            } catch (Exception ignored) {
            }
            server = null;
        }
    }

    public synchronized boolean isRunning() {
        return server != null && !server.isStopped();
    }
}