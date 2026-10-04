package com.food.backend.api.auth.validation;

/**
 * กฎ username / password ของระบบ — ที่เดียวที่ backend ใช้ตัดสิน (frontend มีสำเนาใน auth.validators.ts
 * ข้อความต้องตรงกัน). แต่ละเมธอดคืน "ข้อความ error ภาษาไทย" ของกฎแรกที่ผิด หรือ null ถ้าผ่าน.
 * ค่าว่างคืน null — ให้ @NotBlank รายงานเอง.
 *
 * นับตัวอักษรตรงๆ แทน regex ยาวๆ เพื่อให้อ่าน/แก้กฎง่าย.
 */
public final class CredentialRules {

    public static final int USERNAME_MIN = 4;
    public static final int USERNAME_MAX = 20;
    public static final int PASSWORD_LENGTH = 9;
    public static final int EMAIL_MAX = 254;
    public static final String PASSWORD_SPECIALS = "!@#$%^&*()_+-=[]{}|;:,.<>?~";

    public static final String USERNAME_RULE =
            "Username ใช้ได้เฉพาะตัวอักษรภาษาอังกฤษและตัวเลข (4-20 ตัว)";
    public static final String PASSWORD_RULE =
            "รหัสผ่านต้องมี 9 ตัว: ตัวพิมพ์เล็ก 1, ตัวพิมพ์ใหญ่ 1, อักขระพิเศษ 1 และตัวเลข 6 ตัว";

    private CredentialRules() {
    }

    /** username ที่ trim แล้ว: a-z A-Z 0-9 เท่านั้น ยาว 4-20 */
    public static String usernameProblem(String username) {
        if (username == null || username.isEmpty()) {
            return null;
        }
        for (int i = 0; i < username.length(); i++) {
            if (!isAsciiLetter(username.charAt(i)) && !isDigit(username.charAt(i))) {
                return USERNAME_RULE;
            }
        }
        if (username.length() < USERNAME_MIN || username.length() > USERNAME_MAX) {
            return "Username ต้องยาว 4-20 ตัวอักษร";
        }
        return null;
    }

    /** ช่อง login: มี "@" = ตรวจเป็นอีเมล (บัญชีเก่า), ไม่มี = ตรวจเป็น username */
    public static String loginIdentifierProblem(String identifier) {
        if (identifier == null || identifier.isEmpty()) {
            return null;
        }
        return identifier.contains("@") ? emailProblem(identifier) : usernameProblem(identifier);
    }

    /**
     * อีเมล (trim แล้ว): local@domain.tld — มี @ ตัวเดียว, ไม่มีช่องว่าง, domain มีจุด, ยาวไม่เกิน 254.
     * กฎเดียวกับ emailError() ใน auth.validators.ts
     */
    public static String emailProblem(String email) {
        if (email == null || email.isEmpty()) {
            return null;
        }
        if (email.length() > EMAIL_MAX) {
            return "อีเมลยาวเกิน 254 ตัวอักษร";
        }
        int at = email.indexOf('@');
        boolean ok = at > 0
                && at == email.lastIndexOf('@')
                && email.chars().noneMatch(Character::isWhitespace)
                && email.indexOf('.', at + 2) > 0
                && !email.endsWith(".");
        return ok ? null : "รูปแบบอีเมลไม่ถูกต้อง";
    }

    /**
     * 9 ตัวพอดี: a-z 1 ตัว, A-Z 1 ตัว, อักขระพิเศษ (PASSWORD_SPECIALS) 1 ตัว, ตัวเลข 6 ตัว.
     * ไม่ trim — ช่องว่างถือเป็นอักขระต้องห้าม.
     */
    public static String passwordProblem(String password) {
        if (password == null || password.isEmpty()) {
            return null;
        }
        int lower = 0, upper = 0, special = 0, digit = 0;
        for (int i = 0; i < password.length(); i++) {
            char c = password.charAt(i);
            if (c >= 'a' && c <= 'z') lower++;
            else if (c >= 'A' && c <= 'Z') upper++;
            else if (isDigit(c)) digit++;
            else if (PASSWORD_SPECIALS.indexOf(c) >= 0) special++;
            else return "รหัสผ่านมีอักขระที่ไม่อนุญาต (ห้ามเว้นวรรค ภาษาไทย หรืออักขระนอกชุดที่กำหนด)";
        }
        if (password.length() != PASSWORD_LENGTH) {
            return "รหัสผ่านต้องยาว 9 ตัวพอดี (ตอนนี้ " + password.length() + " ตัว)";
        }
        if (lower != 1) return countProblem("ตัวพิมพ์เล็ก (a-z)", 1, lower);
        if (upper != 1) return countProblem("ตัวพิมพ์ใหญ่ (A-Z)", 1, upper);
        if (special != 1) return countProblem("อักขระพิเศษ", 1, special);
        if (digit != 6) return countProblem("ตัวเลข", 6, digit);
        return null;
    }

    private static String countProblem(String kind, int expected, int actual) {
        return PASSWORD_RULE + " — ต้องมี" + kind + " " + expected + " ตัว (ตอนนี้ " + actual + " ตัว)";
    }

    private static boolean isAsciiLetter(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z');
    }

    private static boolean isDigit(char c) {
        return c >= '0' && c <= '9';
    }
}
