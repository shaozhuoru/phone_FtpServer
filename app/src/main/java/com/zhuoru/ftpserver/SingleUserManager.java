package com.zhuoru.ftpserver;

import java.util.ArrayList;
import java.util.List;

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
 */
public class SingleUserManager implements UserManager {

    private User user;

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
            if (user != null
                    && user.getEnabled()
                    && user.getName().equals(name)
                    && user.getPassword() != null
                    && user.getPassword().equals(password)) {
                return user;
            }
        }
        throw new AuthenticationFailedException("Authentication failed");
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