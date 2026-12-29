# 手机 FTP 服务 App（FtpServerApp）

一个运行于 **Android 7.1.2（API 25）及以上** 版本的 FTP 服务器手机应用。

## 功能

| 需求 | 实现 |
| --- | --- |
| FTP 服务监听 TCP **3721** 端口 | 内嵌 Apache FtpServer 1.2.0（MINA），固定监听 3721 |
| 仅允许私有网段使用 | ① 启动时检测本机 IP，若不属于 `192.168.0.0/16`、`10.0.0.0/8`、`172.16.0.0/12` 三大私有网段，弹窗提示“需要在局域网使用”并阻止启动；② 服务端通过 IP 白名单（RemoteIpFilter）拒绝非私有网段客户端的连接 |
| 启动时设置用户名/密码 | 界面上输入；密码规则：**长度 ≥ 8 位，且必须是英文字母大写、小写、数字、符号的组合**，不满足时弹窗提示。账号密码仅保存在内存中，不落盘 |
| 开启/关闭服务 | 界面按钮一键开启/关闭；采用前台服务 + 通知（通知带“停止服务”按钮），息屏/后台时服务保持运行 |
| 退出时提示先停止服务 | App 退出（返回键）时若服务仍在运行，弹窗询问“是否停止服务并退出”，确认后自动停止服务再退出 |

共享目录为手机存储根目录（`/storage/emulated/0`）：

- Android 10 及以下：运行时授予“存储”权限；
- Android 11 及以上：引导授予“允许管理所有文件”权限。

## 工程结构

```
├── .github/workflows/build-apk.yml   # GitHub Actions 云端编译工作流
├── build.gradle / settings.gradle    # Gradle 配置（AGP 8.5.2 / Gradle 8.7 / JDK 17）
└── app/src/main/
    ├── AndroidManifest.xml
    ├── java/com/zhuoru/ftpserver/
    │   ├── MainActivity.java         # 主界面：状态显示、账号设置、开启/关闭、退出拦截
    │   ├── FtpService.java           # 前台服务：承载 FTP 服务生命周期 + 通知
    │   ├── FtpServerManager.java     # Apache FtpServer 封装（端口 3721、IP 白名单）
    │   ├── SingleUserManager.java    # 内存单用户 UserManager（账号不落盘）
    │   ├── PasswordValidator.java    # 密码规则校验
    │   └── NetworkUtils.java         # 私有网段检测、网络信息
    └── res/                          # 布局、字符串（中文）、矢量图标
```

## 编译 APK（GitHub Actions 云端编译）

本机无需安装任何 Android 工具链：

1. 在 GitHub 上新建一个仓库（建议 **Private**），把本工程推送上去；
2. 推送到 `main`/`master` 分支后，Actions 会自动开始编译（也可在 **Actions → Build Debug APK → Run workflow** 手动触发）；
3. 编译完成后，在该次运行的页面底部 **Artifacts** 处下载 `FtpServer-debug-apk`（即 `app-debug.apk`）。

> 若以后想本地用 Android Studio 编译：先生成 Gradle Wrapper（工程未附带 wrapper jar），
> 例如任意机器执行 `gradle wrapper --gradle-version 8.7` 后再用 Android Studio 打开。

## 安装与使用

1. 把下载到的 `app-debug.apk` 传到手机安装（需允许“安装未知来源应用”）；
2. 手机连接局域网 Wi-Fi，打开 App：
   - 确认状态栏显示“本机 IP：192.168.x.x（局域网）”；
   - 输入用户名和密码（密码需满足规则），点击“开启 FTP 服务”；
   - 首次开启会依次请求通知权限、文件管理权限；
3. 在电脑的文件资源管理器或 FTP 客户端（如 WinSCP、FileZilla、Total Commander）中访问
   `ftp://<手机IP>:3721`，输入相同的用户名密码即可上传/下载手机存储中的文件。

### 常见问题

- **提示“需要在局域网使用”**：手机当前 IP 不属于三大私有网段（如移动数据公网 IP、
  某些企业网络），请切换到局域网 Wi-Fi。
- **电脑连不上**：确认电脑和手机在同一局域网；部分路由器的“AP 隔离”会禁止设备互访，
  需在路由器中关闭该选项。
- **Android 11+ 无法列目录/上传**：请授予“允许管理所有文件”权限（App 会自动跳转设置页）。