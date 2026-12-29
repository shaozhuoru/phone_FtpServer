package com.zhuoru.ftpserver;

import android.Manifest;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.IBinder;
import android.provider.Settings;
import android.text.InputType;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

/**
 * 主界面：
 * - 显示 FTP 服务状态、本机局域网地址、共享目录；
 * - 设置用户名/密码并开启/关闭 FTP 服务（监听 TCP 3721）；
 * - 公网 IP 时提示需要在局域网使用；
 * - 退出 App 时若服务仍在运行，提示先停止服务。
 */
public class MainActivity extends AppCompatActivity {

    private TextView tvStatus;
    private TextView tvAddress;
    private TextView tvNetwork;
    private TextView tvRoot;
    private EditText etUsername;
    private EditText etPassword;
    private Button btnToggle;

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
                    toast("未授予存储权限，无法共享手机存储");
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
                    toast("未授予“管理所有文件”权限，无法共享手机存储");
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
        btnToggle = findViewById(R.id.btn_toggle);

        etPassword.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);

        tvRoot.setText("共享目录：" + Environment.getExternalStorageDirectory().getAbsolutePath());

        btnToggle.setOnClickListener(v -> onToggleClick());

        // 绑定 FTP 服务（获取运行状态）
        bindService(new Intent(this, FtpService.class), serviceConnection, Context.BIND_AUTO_CREATE);

        // 退出拦截：服务运行中时提示先停止服务
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (binder != null && binder.isRunning()) {
                    new AlertDialog.Builder(MainActivity.this)
                            .setTitle("FTP 服务正在运行")
                            .setMessage("退出 App 前需要先把 FTP 服务停掉。\n是否停止服务并退出？")
                            .setPositiveButton("停止并退出", (d, w) -> {
                                binder.stopServer();
                                finish();
                            })
                            .setNegativeButton("取消", null)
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
                    .setTitle("关闭 FTP 服务")
                    .setMessage("确定要关闭 FTP 服务吗？")
                    .setPositiveButton("关闭", (d, w) -> binder.stopServer())
                    .setNegativeButton("取消", null)
                    .show();
            return;
        }

        String username = etUsername.getText().toString().trim();
        String password = etPassword.getText().toString();

        if (username.isEmpty()) {
            toast("请输入 FTP 用户名");
            return;
        }

        // 密码规则校验
        String pwdError = PasswordValidator.validate(password);
        if (pwdError != null) {
            new AlertDialog.Builder(this)
                    .setTitle("密码不符合规则")
                    .setMessage(pwdError + "\n\n规则：长度大于等于 8 位，且必须是英文字母大小写、数字、符号的组合。")
                    .setPositiveButton("知道了", null)
                    .show();
            return;
        }

        // 私有网段检查：公网 IP 时提示需要在局域网使用
        String privateIp = NetworkUtils.getPrivateIpv4();
        if (privateIp == null) {
            String currentIp = NetworkUtils.getFirstIpv4();
            new AlertDialog.Builder(this)
                    .setTitle("需要在局域网使用")
                    .setMessage("当前手机 IP" + (currentIp != null ? "（" + currentIp + "）" : "")
                            + " 不属于私有网段。\n\nFTP 服务只能在局域网内使用：\n192.168.x.x\n10.x.x.x\n172.16.x.x ~ 172.31.x.x\n\n请连接局域网（如家庭/办公 Wi-Fi）后重试。")
                    .setPositiveButton("知道了", null)
                    .show();
            return;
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
                toast("无法打开权限设置页，请在系统设置中授予“所有文件访问”权限");
            }
        }
    }

    private void doStart() {
        pendingStart = false;
        Intent intent = new Intent(this, FtpService.class);
        intent.setAction(FtpService.ACTION_START);
        intent.putExtra(FtpService.EXTRA_USERNAME, pendingUser);
        intent.putExtra(FtpService.EXTRA_PASSWORD, pendingPass);
        pendingUser = null;
        pendingPass = null;
        ContextCompat.startForegroundService(this, intent);
    }

    /** FTP 服务状态回调（主线程） */
    private void updateFtpUi(boolean running, String error) {
        tvStatus.setText(running ? "状态：运行中" : "状态：未运行");
        tvStatus.setTextColor(running ? 0xFF2E7D32 : 0xFF999999);

        String privateIp = NetworkUtils.getPrivateIpv4();
        if (running && privateIp != null) {
            tvAddress.setText("访问地址：ftp://" + privateIp + ":" + FtpServerManager.FTP_PORT);
        } else {
            tvAddress.setText("监听端口：TCP " + FtpServerManager.FTP_PORT);
        }

        etUsername.setEnabled(!running);
        etPassword.setEnabled(!running);
        btnToggle.setText(running ? "关闭 FTP 服务" : "开启 FTP 服务");

        if (error != null) {
            new AlertDialog.Builder(this)
                    .setTitle("启动失败")
                    .setMessage(error)
                    .setPositiveButton("知道了", null)
                    .show();
        }
    }

    private void refreshNetworkInfo() {
        String type = NetworkUtils.getNetworkTypeLabel(this);
        String privateIp = NetworkUtils.getPrivateIpv4();
        String firstIp = NetworkUtils.getFirstIpv4();
        StringBuilder sb = new StringBuilder("当前网络：").append(type);
        if (privateIp != null) {
            sb.append("  ·  本机 IP：").append(privateIp).append("（局域网）");
        } else if (firstIp != null) {
            sb.append("  ·  本机 IP：").append(firstIp).append("（非私有网段，需在局域网使用）");
        } else {
            sb.append("  ·  未获取到 IP");
        }
        tvNetwork.setText(sb.toString());
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }
}