package com.zhuoru.ftpserver;

import android.util.Log;

import java.net.InetAddress;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

import org.apache.ftpserver.ftplet.Authentication;
import org.apache.ftpserver.ftplet.AuthenticationFailedException;
import org.apache.ftpserver.ftplet.Authority;
import org.apache.ftpserver.ftplet.FtpException;
import org.apache.ftpserver.ftplet.User;
import org.apache.ftpserver.ftplet.UserManager;
import org.apache.ftpserver.usermanager.UsernamePasswordAuthentication;
import org.apache.ftpserver.usermanager.impl.BaseUser;
import org.apache.ftpserver.usermanager.impl.ConcurrentLoginPermission;
import org.apache.ftpserver.usermanager.impl.TransferRatePermission;
import org.apache.ftpserver.usermanager.impl.WritePermission;

/**
 * 内存版单用户 UserManager：
 * 用户名/密码只保存在内存中（App 启动 FTP 服务时由用户输入），不落盘。
 * 只读模式（readOnly=true）下不授予 WritePermission：
 * 上传/追加/删除/改名/新建/删除目录等写操作全部被拒绝（550/450）。
 *
 * 防暴力破解：同一客户端 IP 连续输错密码 5 次后锁定 1 分钟
 * （锁定期间该 IP 的所有登录尝试都被拒绝，即使密码正确）；
 * 登录成功立即清零，锁到期自动恢复。
 */
public class SingleUserManager implements UserManager {

    private static final String TAG = "SingleUserManager";

    /** 连续失败次数上限，达到后触发锁定 */
    private static final int MAX_FAILURES = 5;
    /** 触发锁定后的锁定时长（毫秒） */
    private static final long LOCK_DURATION_MILLIS = 60_000L;
    /** 未锁定记录的清理阈值：map 超过该数量时清掉 10 分钟前的旧记录 */
    private static final int PRUNE_THRESHOLD = 64;
    private static final long PRUNE_AGE_MILLIS = 10 * 60_000L;

    private User user;

    /** 每个客户端 IP 的失败记录（仅在内存中，服务停止即消失） */
    private final Map<String, FailureRecord> failuresByIp = new HashMap<>();

    private static class FailureRecord {
        int count;
        long lockedUntil; // 0 = 未锁定
        long lastFailure;
    }

    public SingleUserManager(String username, String password, String homeDirectory, boolean readOnly) {
        BaseUser u = new BaseUser();
        u.setName(username);
        u.setPassword(password);
        u.setEnabled(true);
        u.setHomeDirectory(homeDirectory);
        u.setMaxIdleTime(0); // 不限制空闲时间（空闲超时由 Listener 控制）

        List<Authority> authorities = new ArrayList<>();
        if (!readOnly) {
            // 写权限：上传/追加/删除/改名/新建/删除目录均经 WritePermission 检查
            authorities.add(new WritePermission());
        }
        authorities.add(new ConcurrentLoginPermission(0, 0));      // 0 = 不限制并发登录数
        authorities.add(new TransferRatePermission(0, 0));         // 0 = 不限制传输速率
        u.setAuthorities(authorities);

        this.user = u;
    }

    @Override
    public User getUserByName(String username) throws FtpException {
        if (user != null && user.getName().equals(username)) {
            return user;
        }
        return null;
    }

    @Override
    public String[] getAllUserNames() throws FtpException {
        return user != null ? new String[] { user.getName() } : new String[0];
    }

    @Override
    public void delete(String username) throws FtpException {
        // 内存用户不支持单独删除，忽略
    }

    @Override
    public void save(User u) throws FtpException {
        // 内存用户不支持持久化保存，忽略
    }

    @Override
    public boolean doesExist(String username) throws FtpException {
        return user != null && user.getName().equals(username);
    }

    @Override
    public User authenticate(Authentication authentication) throws AuthenticationFailedException {
        if (authentication instanceof UsernamePasswordAuthentication) {
            UsernamePasswordAuthentication upa = (UsernamePasswordAuthentication) authentication;
            String name = upa.getUsername();
            String password = upa.getPassword();
            if (password == null) {
                password = "";
            }

            String ipKey = clientIpKey(upa);
            synchronized (failuresByIp) {
                long now = System.currentTimeMillis();
                FailureRecord rec = failuresByIp.get(ipKey);

                // 锁定中：拒绝一切登录尝试（即使密码正确）
                if (rec != null && rec.lockedUntil > now) {
                    Log.w(TAG, "Login rejected: " + ipKey + " is locked for another "
                            + ((rec.lockedUntil - now + 999) / 1000) + "s");
                    throw new AuthenticationFailedException("Account temporarily locked");
                }
                // 锁已过期：清除记录，重新计数
                if (rec != null && rec.lockedUntil != 0) {
                    failuresByIp.remove(ipKey);
                    rec = null;
                }

                boolean ok = user != null
                        && user.getEnabled()
                        && user.getName().equals(name)
                        && user.getPassword() != null
                        && user.getPassword().equals(password);
                if (ok) {
                    // 登录成功：清零该 IP 的失败记录
                    failuresByIp.remove(ipKey);
                    return user;
                }

                // 登录失败：计数，达到上限则锁定
                if (rec == null) {
                    rec = new FailureRecord();
                    failuresByIp.put(ipKey, rec);
                    pruneStaleRecords(now);
                }
                rec.count++;
                rec.lastFailure = now;
                if (rec.count >= MAX_FAILURES) {
                    rec.lockedUntil = now + LOCK_DURATION_MILLIS;
                    rec.count = 0;
                    Log.w(TAG, "Too many failed logins from " + ipKey
                            + "; locked for " + (LOCK_DURATION_MILLIS / 1000) + "s");
                }
            }
        }
        throw new AuthenticationFailedException("Authentication failed");
    }

    /** 客户端 IP 标识（取 UserMetadata 中的远端地址；拿不到时用 "unknown" 兜底） */
    private static String clientIpKey(UsernamePasswordAuthentication upa) {
        try {
            if (upa.getUserMetadata() != null) {
                InetAddress addr = upa.getUserMetadata().getInetAddress();
                if (addr != null) {
                    return addr.getHostAddress();
                }
            }
        } catch (Exception ignored) {
        }
        return "unknown";
    }

    /** map 过大时清理 10 分钟内无失败且未锁定的旧记录，防止无限增长 */
    private void pruneStaleRecords(long now) {
        if (failuresByIp.size() < PRUNE_THRESHOLD) {
            return;
        }
        Iterator<Map.Entry<String, FailureRecord>> it = failuresByIp.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, FailureRecord> e = it.next();
            FailureRecord r = e.getValue();
            if (r.lockedUntil == 0 && now - r.lastFailure > PRUNE_AGE_MILLIS) {
                it.remove();
            }
        }
    }

    @Override
    public String getAdminName() throws FtpException {
        return user != null ? user.getName() : null;
    }

    @Override
    public boolean isAdmin(String username) throws FtpException {
        return false;
    }
}