# 手机 FTP 服务 App（FtpServerApp）

**中文** | [English](README.en.md)

一个运行于 **Android 7.1.2（API 25）及以上** 版本的 FTP 服务器手机应用。

## 功能

| 需求 | 实现 |
| --- | --- |
| FTP 服务监听 TCP **3721** 端口 | 内嵌 Apache FtpServer 1.2.0（MINA），固定监听 3721 |
| 仅允许本地局域网使用 | ① 启动时检测本机 IP，若不属于 `192.168.0.0/16` 网段（10.x、172.16-31.x、公网均视为非本地局域网），弹窗提示“需要在局域网使用”并阻止启动；② 服务端通过 IP 白名单（RemoteIpFilter）只放行 `192.168.0.0/16` 客户端，其他来源直接断开；③ 服务只绑定手机本机 192.168 局域网 IP，3721 端口在 10.x、蜂窝等其他网络接口上不监听（运行期间本机 IP 变化后需重启服务） |
| 启动时设置用户名/密码 | 界面上输入；密码规则：**长度 ≥ 8 位，且必须是英文字母大写、小写、数字、符号的组合**，不满足时弹窗提示；密码框带"显示/隐藏"眼睛按钮；可勾选"记住密码"（Keystore 加密存储，下次打开自动填入） |
| 开启/关闭服务 | 界面按钮一键开启/关闭；采用前台服务 + 通知（通知带“停止服务”按钮）；服务运行期间持有 **WifiLock（高性能）+ PartialWakeLock**，黑屏/息屏后局域网访问不断连（代价是耗电增加） |
| 退出时提示先停止服务 | App 退出（返回键）时若服务仍在运行，弹窗询问“是否停止服务并退出”，确认后自动停止服务再退出 |
| 只读模式 | 界面可勾选“只读模式”后再开启服务：服务端不授予写权限（WritePermission），FTP 客户端只能浏览/下载；上传、追加、删除、改名、新建/删除目录一律被拒绝（550/450） |
| 防暴力破解 | 同一客户端 IP 连续输错密码 **5 次**后，该 IP 的所有登录尝试被锁定 **1 分钟**（锁定期间即使密码正确也拒绝）；登录成功立即清零计数，锁到期自动恢复（按 IP 计数，不影响其他设备） |
| 中文/英文界面 | 界面右上角“中文/English”按钮一键切换全部文案（含通知、对话框）；设置会持久化，Android 13+ 也可在系统设置中按应用单独选择语言 |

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
     如不希望客户端修改手机文件，可先勾选“只读模式”；
   - 首次开启会依次请求通知权限、文件管理权限；
3. 在电脑的文件资源管理器或 FTP 客户端（如 WinSCP、FileZilla、Total Commander）中访问
   `ftp://<手机IP>:3721`，输入相同的用户名密码即可上传/下载手机存储中的文件。

### 常见问题

- **提示“需要在局域网使用”**：手机当前 IP 不属于 `192.168.x.x` 网段（如移动数据、
  10.x/172.16-31.x 企业网络），请切换到 192.168.x.x 的局域网 Wi-Fi。
- **黑屏后访问不通**：服务运行期间已持有 Wi-Fi/CPU 保活锁；若仍被断连，
  请在系统设置中将本应用加入“电池优化白名单/不受限制”，并关闭部分 ROM 的
  省电策略对后台的限制。
- **电脑连不上**：确认电脑和手机在同一局域网；部分路由器的“AP 隔离”会禁止设备互访，
  需在路由器中关闭该选项；若服务启动后手机重连过 Wi-Fi / IP 发生变化，请在手机上
  重启一次 FTP 服务（服务只绑定启动时的局域网 IP）。
- **Android 11+ 无法列目录/上传**：请授予“允许管理所有文件”权限（App 会自动跳转设置页）。