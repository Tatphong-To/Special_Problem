package com.food.backend.service.mail;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

/**
 * แจ้งเตือนการเปลี่ยนแปลงบัญชีไปที่อีเมลเดิม. ส่งไม่สำเร็จ = log ไว้เฉย ๆ (ไม่ยกเลิกการเปลี่ยนแปลงที่บันทึกแล้ว).
 * ไม่ใส่อีเมลใหม่ในเนื้อหา (อีเมลเดิมอาจไม่ใช่ของเจ้าของบัญชีแล้ว).
 */
@Service
public class AccountMailService {

    private static final Logger log = LoggerFactory.getLogger(AccountMailService.class);

    private final JavaMailSender mailSender;
    private final String from;

    public AccountMailService(JavaMailSender mailSender, @Value("${app.mail.from}") String from) {
        this.mailSender = mailSender;
        this.from = from;
    }

    public void sendEmailChangedNotice(String oldEmail, String username) {
        SimpleMailMessage msg = new SimpleMailMessage();
        msg.setFrom(from);
        msg.setTo(oldEmail);
        msg.setSubject("อีเมลของบัญชี KinRai ถูกเปลี่ยน");
        msg.setText("""
                สวัสดีค่ะ

                อีเมลของบัญชี KinRai "%s" ถูกเปลี่ยนเป็นอีเมลใหม่แล้ว
                ต่อจากนี้รหัสยืนยันสำหรับตั้งรหัสผ่านใหม่จะถูกส่งไปที่อีเมลใหม่

                หากท่านไม่ได้เป็นผู้เปลี่ยน กรุณาเข้าสู่ระบบแล้วเปลี่ยนรหัสผ่านทันที

                ทีมงาน KinRai
                """.formatted(username));
        try {
            mailSender.send(msg);
            log.info("email-changed notice sent to previous address");
        } catch (MailException e) {
            Throwable root = NestedExceptionUtils.getMostSpecificCause(e);
            log.error("email-changed notice failed (change kept): {} ({}: {})",
                    e.getClass().getSimpleName(), root.getClass().getSimpleName(), root.getMessage());
        }
    }
}
