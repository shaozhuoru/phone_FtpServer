package com.zhuoru.ftpserver;

/**
 * FTP 密码规则校验：
 * 长度大于等于 8 位，且必须是英文字母大写、小写、数字、符号的组合。
 */
public final class PasswordValidator {

    private PasswordValidator() {
    }

    /**
     * 校验密码。
     *
     * @return null 表示校验通过；否则返回错误提示信息。
     */
    public static String validate(String password) {
        if (password == null || password.length() < 8) {
            return "密码长度必须大于等于 8 位";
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
            return "密码必须是英文字母大小写、数字、符号的组合（四类字符都需包含）";
        }
        return null;
    }
}