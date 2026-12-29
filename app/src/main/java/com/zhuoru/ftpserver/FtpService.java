package com.zhuoru.ftpserver;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.net.wifi.WifiManager;
import android.os.Binder;
import android.os.Build;
import android.os.Environment;
import android.os.IBinder;
import android.os.PowerManager;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;

/**
 * 前台服务：承载内嵌 FTP 服务的生命周期，
 * 保证 App 在息屏/退到后台时 FTP 服务仍然可用。
 */
public class FtpService extends Service {

    public static final String ACTION_START = "com.zhuoru.ftpserver.action.START";
    public static final String ACTION_STOP = "com.zhuoru.ftpserver.action.STOP";
    public static final String EXTRA_USERNAME = "extra_username";
    public static final String EXTRA_PASSWORD = "extra_password";
    public static final String EXTRA_READONLY = "extra_readonly";

    private static final int NOTIFICATION_ID = 1001;
    private static final String CHANNEL_ID = "ftp_server_channel";

    /** UI 状态回调（由 Activity 通过 Binder 设置） */
    public interface UiListener {
        void onFtpStateChanged(boolean running, @Nullable String errorMessage);
    }

    private final FtpServerManager manager = new FtpServerManager();
    private UiListener uiListener;

    // 黑屏保活：WifiLock 防止 Wi-Fi 射频进入省电休眠（否则锁屏后局域网访问不通），
    // PartialWakeLock 防止 CPU 深度挂起。仅在 FTP 服务运行期间持有。
    private WifiManager.WifiLock wifiLock;
    private PowerManager.WakeLock wakeLock;

    private final LocalBinder binder = new LocalBinder();

    public class LocalBinder extends Binder {
        public FtpService getService() {
            return FtpService.this;
        }

        public void setUiListener(UiListener listener) {
            uiListener = listener;
            if (listener != null) {
                listener.onFtpStateChanged(manager.isRunning(), null);
            }
        }

        public boolean isRunning() {
            return manager.isRunning();
        }

        public void stopServer() {
            stopFtpServer();
        }
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return binder;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : null;
        if (ACTION_STOP.equals(action)) {
            stopFtpServer();
        } else if (ACTION_START.equals(action)) {
            String username = intent.getStringExtra(EXTRA_USERNAME);
            String password = intent.getStringExtra(EXTRA_PASSWORD);
            boolean readOnly = intent.getBooleanExtra(EXTRA_READONLY, false);
            startFtpServer(username, password, readOnly);
        }
        // 进程被杀后不自动重启（用户退出 App 前应已停止服务）
        return START_NOT_STICKY;
    }

    private void startFtpServer(String username, String password, boolean readOnly) {
        // 先进入前台（Android 8+ 要求 startForegroundService 后必须尽快 startForeground），
        // 再校验参数、启动服务
        String safeName = (username != null && !username.trim().isEmpty()) ? username.trim() : getString(R.string.notif_not_set);
        String rootDir = Environment.getExternalStorageDirectory().getAbsolutePath();
        showRunningNotification(safeName, rootDir, readOnly);

        if (username == null || username.trim().isEmpty() || password == null) {
            notifyUi(false, getString(R.string.err_empty_creds));
            stopForegroundCompat();
            stopSelf();
            return;
        }
        if (NetworkUtils.getLanIpv4() == null) {
            notifyUi(false, getString(R.string.err_no_lan_ip));
            stopForegroundCompat();
            stopSelf();
            return;
        }
        try {
            manager.start(username.trim(), password, rootDir, readOnly);
            acquireKeepAliveLocks();
            notifyUi(true, null);
        } catch (Exception e) {
            notifyUi(false, getString(R.string.err_start_failed, String.valueOf(e.getMessage())));
            stopForegroundCompat();
            stopSelf();
        }
    }

    private void stopFtpServer() {
        manager.stop();
        releaseKeepAliveLocks();
        notifyUi(false, null);
        stopForegroundCompat();
        stopSelf();
    }

    private void acquireKeepAliveLocks() {
        try {
            WifiManager wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            if (wm != null && wifiLock == null) {
                wifiLock = wm.createWifiLock(
                        WifiManager.WIFI_MODE_FULL_HIGH_PERF, "FtpServer:WifiLock");
                wifiLock.setReferenceCounted(false);
                wifiLock.acquire();
            }
        } catch (Exception ignored) {
        }
        try {
            PowerManager pm = (PowerManager) getApplicationContext().getSystemService(Context.POWER_SERVICE);
            if (pm != null && wakeLock == null) {
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "FtpServer:WakeLock");
                wakeLock.setReferenceCounted(false);
                wakeLock.acquire();
            }
        } catch (Exception ignored) {
        }
    }

    private void releaseKeepAliveLocks() {
        try {
            if (wifiLock != null && wifiLock.isHeld()) {
                wifiLock.release();
            }
        } catch (Exception ignored) {
        }
        wifiLock = null;
        try {
            if (wakeLock != null && wakeLock.isHeld()) {
                wakeLock.release();
            }
        } catch (Exception ignored) {
        }
        wakeLock = null;
    }

    private void notifyUi(boolean running, String error) {
        if (uiListener != null) {
            uiListener.onFtpStateChanged(running, error);
        }
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null && nm.getNotificationChannel(CHANNEL_ID) == null) {
                NotificationChannel channel = new NotificationChannel(
                        CHANNEL_ID, getString(R.string.notif_channel_name),
                        NotificationManager.IMPORTANCE_LOW);
                channel.setDescription(getString(R.string.notif_channel_desc));
                nm.createNotificationChannel(channel);
            }
        }
    }

    private void showRunningNotification(String username, String rootDir, boolean readOnly) {
        String ip = NetworkUtils.getLanIpv4();
        String address = ip != null ? "ftp://" + ip + ":" + FtpServerManager.FTP_PORT
                : getString(R.string.notif_port_only, FtpServerManager.FTP_PORT);

        Intent openIntent = new Intent(this, MainActivity.class);
        openIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent contentIntent = PendingIntent.getActivity(
                this, 0, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Intent stopIntent = new Intent(this, FtpService.class);
        stopIntent.setAction(ACTION_STOP);
        PendingIntent stopPendingIntent = PendingIntent.getService(
                this, 1, stopIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification notification = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_ftp)
                .setContentTitle(getString(R.string.notif_title))
                .setContentText(address + " · " + getString(R.string.notif_user, username))
                .setStyle(new NotificationCompat.BigTextStyle()
                        .bigText(address + "\n" + getString(R.string.notif_user, username)
                                + "\n" + getString(readOnly ? R.string.notif_mode_readonly : R.string.notif_mode_readwrite)
                                + "\n" + getString(R.string.notif_root, rootDir)))
                .setContentIntent(contentIntent)
                .addAction(0, getString(R.string.notif_action_stop), stopPendingIntent)
                .setOngoing(true)
                .build();

        // API 29+ 前台服务需声明类型；低版本使用两参重载（minSdk 25，运行时守卫）
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }
    }

    private void stopForegroundCompat() {
        stopForeground(STOP_FOREGROUND_REMOVE);
    }

    @Override
    public void onDestroy() {
        manager.stop();
        releaseKeepAliveLocks();
        uiListener = null;
        super.onDestroy();
    }
}