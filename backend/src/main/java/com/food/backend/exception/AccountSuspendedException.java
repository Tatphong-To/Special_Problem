package com.food.backend.exception;

/** login ด้วยบัญชีที่แอดมินระงับไว้ (users.suspended_at, V19) → 403 ACCOUNT_SUSPENDED */
public class AccountSuspendedException extends RuntimeException {
    public AccountSuspendedException() {
        super("บัญชีนี้ถูกระงับการใช้งาน กรุณาติดต่อผู้ดูแลระบบ");
    }
}
