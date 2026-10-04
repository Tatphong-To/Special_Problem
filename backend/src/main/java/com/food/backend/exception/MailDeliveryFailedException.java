package com.food.backend.exception;

/** ส่งอีเมล (SMTP) ไม่สำเร็จ → 503. สาเหตุจริงถูก log ฝั่ง server แล้ว ไม่ส่งรายละเอียดให้ client. */
public class MailDeliveryFailedException extends RuntimeException {
    public MailDeliveryFailedException(Throwable cause) {
        super("ส่งอีเมลไม่สำเร็จ กรุณาลองใหม่ภายหลัง", cause);
    }
}
