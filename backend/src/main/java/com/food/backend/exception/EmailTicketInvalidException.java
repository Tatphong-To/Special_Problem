package com.food.backend.exception;

/**
 * เปลี่ยนอีเมล: ticket จากขั้นยืนยันรหัสผ่านไม่พบ / ไม่ใช่ของผู้ใช้นี้ / หมดอายุ / ใช้แล้ว → 400 EMAIL_TICKET_INVALID
 * (frontend กลับไปขั้นยืนยันรหัสผ่าน).
 */
public class EmailTicketInvalidException extends RuntimeException {
    public EmailTicketInvalidException() {
        super("หมดเวลายืนยันตัวตน กรุณาเริ่มใหม่");
    }
}
