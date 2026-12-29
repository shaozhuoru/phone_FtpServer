package com.zhuoru.ftpserver;

import android.content.Context;

/**
 * FTP 密码规则校验：
 * 长度大于等于 8 位，且必须是英文字母大小写、数字、符号的组合。
 * 错误提示按当前界面语言（Context）返回本地化文案。
 */
public final class PasswordValidator {

    private PasswordValidator() {
    }

    /**
     * 校验密码。
     *
     * @return null 表示通过；否则返回本地化的错误提示信息
     */
    public static String validate(Context context, String password) {
        if (password == null || password.length() < 8) {
            return context.getString(R.string.pwd_err_short);
        }
        boolean hasLower = false;
        boolean hasUpper = false;
        boolean hasDigit = false;
        boolean hasSymbol = false;
        for (int i = 0; i < password.length(); i++) {
            char c = password.charAt(i);
            if (c >= 'a' && c <= 'z') {
                hasLower = true;
            } else if (c >= 'A' && c <= 'Z') {
                hasUpper = true;
            } else if (c >= '0' && c <= '9') {
                hasDigit = true;
            } else {
                hasSymbol = true;
            }
        }
        if (!hasLower || !hasUpper || !hasDigit || !hasSymbol) {
            return context.getString(R.string.pwd_err_mix);
        }
        return null;
    }
}