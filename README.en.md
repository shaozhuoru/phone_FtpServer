# Phone FTP Server App (FtpServerApp)

[中文](README.md) | **English**

An FTP server app for **Android 7.1.2 (API 25) and above**.

## Features

| Requirement | Implementation |
| --- | --- |
| FTP server listens on TCP **3721** | Embedded Apache FtpServer 1.2.0 (MINA), fixed port 3721 |
| LAN-only access | ① On start, the phone IP is checked; if it is not in `192.168.0.0/16` (10.x, 172.16-31.x and public IPs are all treated as non-LAN), a "LAN use required" dialog blocks the start; ② a server-side IP whitelist (RemoteIpFilter) only allows `192.168.0.0/16` clients, everything else is disconnected; ③ the service binds only to the phone's 192.168 LAN IP — port 3721 is not listening on 10.x/cellular or other interfaces (restart the service if the local IP changes while running) |
| Username/password set at start | Entered in the UI; password rule: **at least 8 characters combining uppercase letters, lowercase letters, digits and symbols**; the password field has a show/hide eye toggle; "Remember password" can be checked (Keystore-encrypted storage, auto-filled next launch; if encrypted storage is unavailable the password is simply not remembered — never stored in plaintext) |
| Read-only mode | A checkbox in the UI: when checked before starting, the server grants no write permission (WritePermission) — FTP clients can only browse/download; upload, append, delete, rename, and create/remove directory are all rejected (550/450) |
| Brute-force protection | After **5 consecutive wrong passwords** from the same client IP, all login attempts from that IP are locked for **1 minute** (rejected even with the correct password); the counter resets on a successful login and the lock expires automatically (counted per IP, other devices are unaffected) |
| Start/stop service | One-tap button; foreground service + notification (with a "Stop server" action); while running, the service holds a **WifiLock (high performance) + PartialWakeLock** so LAN access survives screen-off (costs extra battery) |
| Prompt to stop before exit | When leaving the app (back press) while the service is running, the app asks "Stop the server and exit?" and stops it before finishing |
| Chinese / English UI | A "中文/English" button in the top-right corner switches all UI text (including notifications and dialogs); the choice persists; on Android 13+ the per-app system language setting also works |

The shared directory is the phone storage root (`/storage/emulated/0`):

- Android 10 and below: runtime "Storage" permission is requested;
- Android 11 and above: the app guides you to grant "Allow management of all files".

## Project structure

```
├── .github/workflows/build-apk.yml   # GitHub Actions cloud build workflow
├── build.gradle / settings.gradle    # Gradle config (AGP 8.5.2 / Gradle 8.7 / JDK 17)
└── app/src/main/
    ├── AndroidManifest.xml
    ├── java/com/zhuoru/ftpserver/
    │   ├── MainActivity.java         # Main UI: status, account settings, start/stop, exit guard, language switch
    │   ├── FtpService.java           # Foreground service: FTP lifecycle + notification
    │   ├── FtpServerManager.java     # Apache FtpServer wrapper (port 3721, bind address, IP whitelist)
    │   ├── SingleUserManager.java    # In-memory single-user UserManager (credentials never touch disk)
    │   ├── PasswordValidator.java    # Password rule validation
    │   └── NetworkUtils.java         # LAN subnet detection, network info
    └── res/                          # Layouts, strings (values/ = Chinese, values-en/ = English), vector icons
```

## Building the APK (GitHub Actions)

No Android toolchain is needed on your machine:

1. Create a repository on GitHub (Private recommended) and push this project to it;
2. Pushing to `main`/`master` triggers the build automatically (or trigger it manually via **Actions → Build Debug APK → Run workflow**);
3. When the run finishes, download `FtpServer-debug-apk` (i.e. `app-debug.apk`) from the **Artifacts** section at the bottom of the run page.

> If you ever want to build locally with Android Studio: generate the Gradle Wrapper first (the project ships without the wrapper jar), e.g. run `gradle wrapper --gradle-version 8.7` on any machine, then open the project in Android Studio.

## Install & Use

1. Copy the downloaded `app-debug.apk` to the phone and install it (allow "install unknown apps");
2. Connect the phone to a LAN Wi-Fi and open the app:
   - Confirm the status line shows "Local IP: 192.168.x.x (192.168 LAN)";
   - Enter a username and password (the password must meet the rule); optionally check "Read-only mode";
   - Tap "Start FTP server"; the first start will request notification permission and file-management permission in turn;
3. From a PC on the same LAN, open `ftp://<phone-ip>:3721` in File Explorer or an FTP client (WinSCP, FileZilla, Total Commander, …) and sign in with the same username/password to upload/download files from the phone storage.

### FAQ

- **"LAN use required" dialog**: the phone's current IP is not in `192.168.x.x`
  (e.g. mobile data, a 10.x/172.16-31.x corporate network). Switch to a 192.168.x.x
  LAN Wi-Fi and try again.
- **Unreachable after the screen turns off**: the service already holds Wi-Fi/CPU
  keep-alive locks while running; if connections still drop, add the app to the
  system's "battery optimization whitelist / unrestricted" list and disable
  aggressive background restrictions on some ROMs.
- **PC cannot connect**: make sure both devices are on the same LAN; some routers
  have "AP isolation" enabled which blocks device-to-device traffic — turn it off
  in the router settings. If the phone reconnected to Wi-Fi (IP changed) after the
  service was started, restart the FTP service on the phone (the service binds to
  the LAN IP it had at start time).
- **Cannot list directories / upload on Android 11+**: grant "Allow management of
  all files" (the app takes you to the settings page automatically).