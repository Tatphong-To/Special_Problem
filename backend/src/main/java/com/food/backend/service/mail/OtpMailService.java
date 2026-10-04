package com.food.backend.service.mail;

import com.food.backend.domain.auth.OtpPurpose;
import com.food.backend.exception.MailDeliveryFailedException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

/**
 * ส่ง OTP ทางอีเมลแบบรอผล (synchronous) — ส่งไม่ผ่านต้องรู้ทันทีเพื่อตอบ 503 และยกเลิก OTP.
 * log สาเหตุ (เช่น Connection refused / 535 Authentication failed) แต่ห้าม log ตัวรหัสหรือเนื้ออีเมล.
 */
@Service
public class OtpMailService {

    private static final Logger log = LoggerFactory.getLogger(OtpMailService.class);

    private final JavaMailSender mailSender;
    private final String from;

    public OtpMailService(JavaMailSender mailSender, @Value("${app.mail.from}") String from) {
        this.mailSender = mailSender;
        this.from = from;
    }

    /** @throws MailDeliveryFailedException เมื่อ SMTP ล้มเหลว */
    public void sendOtp(String to, String otp, long ttlMinutes, OtpPurpose purpose) {
        SimpleMailMessage msg = new SimpleMailMessage();
        msg.setFrom(from);
        msg.setTo(to);
        if (purpose == OtpPurpose.EMAIL_CHANGE) {
            msg.setSubject("รหัสยืนยันสำหรับเปลี่ยนอีเมล KinRai");
            msg.setText("""
                    สวัสดีค่ะ

                    มีคำขอใช้อีเมลนี้กับบัญชี KinRai รหัสยืนยันคือ

                        %s

                    รหัสนี้ใช้ได้ครั้งเดียว และหมดอายุภายใน %d นาที
                    หากท่านไม่ได้เป็นผู้ขอ สามารถเพิกเฉยอีเมลฉบับนี้ได้ อีเมลของท่านจะไม่ถูกนำไปใช้

                    ทีมงาน KinRai
                    """.formatted(otp, ttlMinutes));
        } else if (purpose == OtpPurpose.PASSWORD_CHANGE) {
            msg.setSubject("รหัสยืนยันสำหรับเปลี่ยนรหัสผ่าน KinRai");
            msg.setText("""
                    สวัสดีค่ะ

                    รหัสยืนยันสำหรับเปลี่ยนรหัสผ่านบัญชี KinRai ของท่านคือ

                        %s

                    รหัสนี้ใช้ได้ครั้งเดียว และหมดอายุภายใน %d นาที
                    หากท่านไม่ได้เป็นผู้ขอเปลี่ยนรหัสผ่าน กรุณาเข้าสู่ระบบแล้วเปลี่ยนรหัสผ่านโดยเร็ว
                    เพราะอาจมีผู้อื่นเข้าถึงบัญชีของท่าน

                    ทีมงาน KinRai
                    """.formatted(otp, ttlMinutes));
        } else {
            msg.setSubject("KinRai: รหัสยืนยันสำหรับตั้งรหัสผ่านใหม่");
            msg.setText("""
                    สวัสดีค่ะ

                    รหัสยืนยันสำหรับตั้งรหัสผ่านใหม่ของบัญชี KinRai คือ

                        %s

                    รหัสนี้ใช้ได้ครั้งเดียว และหมดอายุภายใน %d นาที
                    หากท่านไม่ได้ขอเปลี่ยนรหัสผ่าน สามารถละเว้นอีเมลฉบับนี้ได้

                    ทีมงาน KinRai
                    """.formatted(otp, ttlMinutes));
        }
        try {
            mailSender.send(msg);
            log.info("{} OTP mail sent", purpose);
        } catch (MailException e) {
            // ข้อความของ MailException / root cause ไม่มีเนื้ออีเมล (มีแค่ host, port, SMTP reply) → log ได้
            Throwable root = NestedExceptionUtils.getMostSpecificCause(e);
            log.error("{} OTP mail failed: {} ({}: {})", purpose,
                    e.getClass().getSimpleName(), root.getClass().getSimpleName(), root.getMessage());
            throw new MailDeliveryFailedException(e);
        }
    }
}
