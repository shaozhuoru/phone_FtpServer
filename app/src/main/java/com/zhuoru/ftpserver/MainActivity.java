package com.zhuoru.ftpserver;

import android.Manifest;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.IBinder;
import android.provider.Settings;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.content.ContextCompat;
import androidx.core.os.LocaleListCompat;
import androidx.security.crypto.EncryptedSharedPreferences;
import androidx.security.crypto.MasterKey;

import java.util.Locale;

/**
 * 主界面：
 * - 显示 FTP 服务状态、本机局域网地址、共享目录；
 * - 设置用户名/密码（可记住，Keystore 加密保存）并开启/关闭 FTP 服务（监听 TCP 3721）；
 * - 可选只读模式：客户端只能浏览/下载，禁止一切写操作；
 * - 本机 IP 不属于 192.168.0.0/16 时提示需要在局域网使用；
 * - 退出 App 时若服务仍在运行，提示先停止服务；
 * - 右上角“中文/English”按钮切换界面语言。
 */
public class MainActivity extends AppCompatActivity {

    private static final String PREFS_NAME = "ftp_credentials";
    private static final String KEY_USERNAME = "username";
    private static final String KEY_PASSWORD = "password";
    private static final String KEY_REMEMBER = "remember";

    private TextView tvStatus;
    private TextView tvAddress;
    private TextView tvNetwork;
    private TextView tvRoot;
    private EditText etUsername;
    private EditText etPassword;
    private CheckBox cbRemember;
    private CheckBox cbReadonly;
    private Button btnToggle;
    private Button btnLang;

    private FtpService.LocalBinder binder;
    private boolean pendingStart;
    private String pendingUser;
    private String pendingPass;

    // Android 10 及以下：传统存储权限
    private final ActivityResultLauncher<String[]> storageLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), result -> {
                Boolean granted = result.get(Manifest.permission.WRITE_EXTERNAL_STORAGE);
                if (Boolean.TRUE.equals(granted)) {
                    proceedPermissions();
                } else {
                    pendingStart = false;
                    toast(getString(R.string.toast_no_storage));
                }
            });

    // Android 11 及以上：所有文件访问权限（跳转系统设置页）
    private final ActivityResultLauncher<Intent> manageStorageLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                        && Environment.isExternalStorageManager()) {
                    proceedPermissions();
                } else {
                    pendingStart = false;
                    toast(getString(R.string.toast_no_manage_storage));
                }
            });

    // Android 13 及以上：通知权限（前台服务通知需要，拒绝也可继续启动）
    private final ActivityResultLauncher<String> notifLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), result ->
                    proceedPermissions());

    private final ServiceConnection serviceConnection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            binder = (FtpService.LocalBinder) service;
            binder.setUiListener(MainActivity.this::updateFtpUi);
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            binder = null;
            updateFtpUi(false, null);
        }
    };

    @Override
    protected void onCreate(android.os.Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        tvStatus = findViewById(R.id.tv_status);
        tvAddress = findViewById(R.id.tv_address);
        tvNetwork = findViewById(R.id.tv_network);
        tvRoot = findViewById(R.id.tv_root);
        etUsername = findViewById(R.id.et_username);
        etPassword = findViewById(R.id.et_password);
        cbRemember = findViewById(R.id.cb_remember);
        cbReadonly = findViewById(R.id.cb_readonly);
        btnToggle = findViewById(R.id.btn_toggle);

        // 语言切换按钮：显示“切换到的语言”名称（语言自名称无需翻译）
        btnLang = findViewById(R.id.btn_lang);
        btnLang.setText(isEnglishUi() ? "中文" : "English");
        btnLang.setOnClickListener(v -> toggleLanguage());

        tvRoot.setText(getString(R.string.share_root)
                + Environment.getExternalStorageDirectory().getAbsolutePath());

        btnToggle.setOnClickListener(v -> onToggleClick());

        // 载入上次记住的账号密码
        loadSavedCredentials();

        // 绑定 FTP 服务（获取运行状态）
        bindService(new Intent(this, FtpService.class), serviceConnection, Context.BIND_AUTO_CREATE);

        // 退出拦截：服务运行中时提示先停止服务
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (binder != null && binder.isRunning()) {
                    new AlertDialog.Builder(MainActivity.this)
                            .setTitle(R.string.dlg_exit_title)
                            .setMessage(R.string.dlg_exit_msg)
                            .setPositiveButton(R.string.btn_stop_exit, (d, w) -> {
                                binder.stopServer();
                                finish();
                            })
                            .setNegativeButton(R.string.btn_cancel, null)
                            .show();
                } else {
                    finish();
                }
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshNetworkInfo();
    }

    @Override
    protected void onDestroy() {
        if (binder != null) {
            unbindService(serviceConnection);
            binder = null;
        }
        super.onDestroy();
    }

    /** 开启/关闭按钮 */
    private void onToggleClick() {
        if (binder != null && binder.isRunning()) {
            new AlertDialog.Builder(this)
                    .setTitle(R.string.dlg_stop_title)
                    .setMessage(R.string.dlg_stop_msg)
                    .setPositiveButton(R.string.btn_stop_confirm, (d, w) -> binder.stopServer())
                    .setNegativeButton(R.string.btn_cancel, null)
                    .show();
            return;
        }

        String username = etUsername.getText().toString().trim();
        String password = etPassword.getText().toString();

        if (username.isEmpty()) {
            toast(getString(R.string.err_no_username));
            return;
        }

        // 密码规则校验
        String pwdError = PasswordValidator.validate(this, password);
        if (pwdError != null) {
            new AlertDialog.Builder(this)
                    .setTitle(R.string.dlg_pwd_title)
                    .setMessage(getString(R.string.dlg_pwd_msg, pwdError))
                    .setPositiveButton(R.string.btn_ok, null)
                    .show();
            return;
        }

        // 局域网检查：只允许 192.168.0.0/16 网段，其他一律视为非本地局域网
        String lanIp = NetworkUtils.getLanIpv4();
        if (lanIp == null) {
            String currentIp = NetworkUtils.getFirstIpv4();
            String ipPart = currentIp != null ? getString(R.string.ip_paren, currentIp) : "";
            new AlertDialog.Builder(this)
                    .setTitle(R.string.dlg_lan_title)
                    .setMessage(getString(R.string.dlg_lan_msg, ipPart))
                    .setPositiveButton(R.string.btn_ok, null)
                    .show();
            return;
        }

        // 校验通过：按勾选情况记住/清除账号密码
        if (cbRemember.isChecked()) {
            saveCredentials(username, password);
        } else {
            clearCredentials();
        }

        pendingUser = username;
        pendingPass = password;
        pendingStart = true;
        proceedPermissions();
    }

    /** 按 Android 版本依次检查所需权限，全部满足后启动服务 */
    private void proceedPermissions() {
        if (!pendingStart) {
            return;
        }
        // Android 13+：通知权限（用于前台服务通知；用户拒绝也继续）
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS);
            return;
        }
        // Android 11+：所有文件访问权限
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (!Environment.isExternalStorageManager()) {
                launchManageStorageSettings();
                return;
            }
        } else {
            // Android 10 及以下：传统存储权限
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE)
                    != PackageManager.PERMISSION_GRANTED) {
                storageLauncher.launch(new String[] {
                        Manifest.permission.WRITE_EXTERNAL_STORAGE,
                        Manifest.permission.READ_EXTERNAL_STORAGE });
                return;
            }
        }
        doStart();
    }

    private void launchManageStorageSettings() {
        Intent intent = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION);
        intent.setData(Uri.parse("package:" + getPackageName()));
        try {
            manageStorageLauncher.launch(intent);
        } catch (Exception e) {
            // 部分 ROM 不支持带 package 的写法，退回通用设置页
            try {
                manageStorageLauncher.launch(
                        new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
            } catch (Exception e2) {
                pendingStart = false;
                toast(getString(R.string.toast_no_settings_page));
            }
        }
    }

    private void doStart() {
        pendingStart = false;
        Intent intent = new Intent(this, FtpService.class);
        intent.setAction(FtpService.ACTION_START);
        intent.putExtra(FtpService.EXTRA_USERNAME, pendingUser);
        intent.putExtra(FtpService.EXTRA_PASSWORD, pendingPass);
        intent.putExtra(FtpService.EXTRA_READONLY, cbReadonly.isChecked());
        pendingUser = null;
        pendingPass = null;
        ContextCompat.startForegroundService(this, intent);
    }

    /** FTP 服务状态回调（主线程） */
    private void updateFtpUi(boolean running, String error) {
        tvStatus.setText(running
                ? (cbReadonly.isChecked() ? R.string.status_running_readonly : R.string.status_running)
                : R.string.status_stopped);
        tvStatus.setTextColor(running ? 0xFF2E7D32 : 0xFF999999);

        String lanIp = NetworkUtils.getLanIpv4();
        if (running && lanIp != null) {
            tvAddress.setText(getString(R.string.address_format, lanIp, FtpServerManager.FTP_PORT));
        } else {
            tvAddress.setText(R.string.listen_port);
        }

        etUsername.setEnabled(!running);
        etPassword.setEnabled(!running);
        cbRemember.setEnabled(!running);
        cbReadonly.setEnabled(!running);
        btnToggle.setText(running ? R.string.btn_stop : R.string.btn_start);

        if (error != null) {
            new AlertDialog.Builder(this)
                    .setTitle(R.string.dlg_start_failed_title)
                    .setMessage(error)
                    .setPositiveButton(R.string.btn_ok, null)
                    .show();
        }
    }

    private void refreshNetworkInfo() {
        String type = NetworkUtils.getNetworkTypeLabel(this);
        String lanIp = NetworkUtils.getLanIpv4();
        String firstIp = NetworkUtils.getFirstIpv4();
        StringBuilder sb = new StringBuilder(getString(R.string.network_label, type));
        sb.append(" · ");
        if (lanIp != null) {
            sb.append(getString(R.string.ip_lan, lanIp));
        } else if (firstIp != null) {
            sb.append(getString(R.string.ip_non_lan, firstIp));
        } else {
            sb.append(getString(R.string.ip_none));
        }
        tvNetwork.setText(sb.toString());
    }

    // ---- 中文/English 切换 ----

    /** 当前界面是否为英文（应用内设置的优先，否则跟随系统语言） */
    private boolean isEnglishUi() {
        LocaleListCompat applied = AppCompatDelegate.getApplicationLocales();
        if (!applied.isEmpty()) {
            return "en".equals(applied.get(0).getLanguage());
        }
        return "en".equals(Locale.getDefault().getLanguage());
    }

    /** 切换界面语言（Activity 会自动重建，设置会持久化） */
    private void toggleLanguage() {
        Locale next = isEnglishUi() ? Locale.SIMPLIFIED_CHINESE : Locale.ENGLISH;
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.create(next));
    }

    // ---- 账号密码记忆（Keystore 加密存储；加密不可用时不记住，绝不降级为明文） ----

    /**
     * 返回加密偏好设置；Keystore/加密初始化失败时返回 null。
     * 注意：此处绝不退回明文存储——加密不可用时宁可"不记住"，也不把密码明文落盘。
     */
    @Nullable
    private SharedPreferences credsPrefs() {
        try {
            MasterKey key = new MasterKey.Builder(this)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build();
            return EncryptedSharedPreferences.create(this, PREFS_NAME, key,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM);
        } catch (Exception e) {
            return null;
        }
    }

    private void loadSavedCredentials() {
        // 清理旧版本在加密失败时可能写下的明文配置（历史遗留，现在绝不再写入）
        getSharedPreferences(PREFS_NAME + "_plain", MODE_PRIVATE).edit().clear().apply();

        SharedPreferences p = credsPrefs();
        if (p == null) {
            cbRemember.setChecked(false);
            return;
        }
        try {
            boolean remember = p.getBoolean(KEY_REMEMBER, false);
            cbRemember.setChecked(remember);
            if (remember) {
                etUsername.setText(p.getString(KEY_USERNAME, ""));
                etPassword.setText(p.getString(KEY_PASSWORD, ""));
            }
        } catch (Exception ignored) {
            // 读取失败时不预填
            cbRemember.setChecked(false);
        }
    }

    private void saveCredentials(String username, String password) {
        SharedPreferences p = credsPrefs();
        if (p == null) {
            // 加密不可用：不保存密码，明确告知用户
            cbRemember.setChecked(false);
            toast(getString(R.string.toast_enc_unavailable));
            return;
        }
        try {
            p.edit()
                    .putBoolean(KEY_REMEMBER, true)
                    .putString(KEY_USERNAME, username)
                    .putString(KEY_PASSWORD, password)
                    .apply();
        } catch (Exception e) {
            cbRemember.setChecked(false);
            toast(getString(R.string.toast_save_failed, String.valueOf(e.getMessage())));
        }
    }

    private void clearCredentials() {
        SharedPreferences p = credsPrefs();
        if (p == null) {
            return;
        }
        try {
            p.edit()
                    .remove(KEY_USERNAME)
                    .remove(KEY_PASSWORD)
                    .putBoolean(KEY_REMEMBER, false)
                    .apply();
        } catch (Exception ignored) {
        }
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }
}