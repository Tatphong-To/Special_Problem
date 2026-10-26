package com.food.backend.service.admin;

import com.food.backend.api.auth.validation.CredentialRules;
import com.food.backend.domain.user.Role;
import com.food.backend.domain.user.User;
import com.food.backend.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.ExitCodeGenerator;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.PrintStream;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * บัญชีผู้ประเมินระบบ (role REVIEWER — ดูหน้าแอดมินได้ทุกหน้า แก้อะไรไม่ได้) สร้าง/ลบด้วยคำสั่ง ไม่เปิดเว็บเซิร์ฟเวอร์ แล้วปิดเอง:
 * <pre>
 * --app.reviewer.create=&lt;username&gt;   สร้างบัญชีใหม่ (อีเมล &lt;username&gt;@example.com — ไม่นับในสถิติ) + รหัสผ่านสุ่มตามกฎ
 *                                     พิมพ์ทาง stdout ครั้งเดียว (ไม่ลง log / ไม่เก็บที่ไหน)
 * --app.reviewer.delete=&lt;username&gt;   ลบบัญชี — เฉพาะ role REVIEWER (ไม่มีทางลบผู้ใช้จริง/แอดมินด้วยคำสั่งนี้)
 * </pre>
 * ทั้งสองแบบบันทึก audit log (admin_id = null). exit 0 = สำเร็จ, 1 = ทำไม่ได้ (เหตุผลใน log)
 */
@Component
public class ReviewerAccountRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(ReviewerAccountRunner.class);
    static final String CREATE = "--app.reviewer.create=";
    static final String DELETE = "--app.reviewer.delete=";
    static final String EMAIL_DOMAIN = "@example.com";
    // ไม่มีตัวที่สับสนง่าย (l I O) และอักขระพิเศษไม่มี $ ` ' " \ (พิมพ์/วางใน shell ได้ไม่เพี้ยน) — ทุกตัวอยู่ใน PASSWORD_SPECIALS
    private static final String LOWER = "abcdefghijkmnpqrstuvwxyz";
    private static final String UPPER = "ABCDEFGHJKLMNPQRSTUVWXYZ";
    private static final String SPECIAL = "!@#%&*+=?";
    private static final SecureRandom RANDOM = new SecureRandom();

    /** username + รหัสผ่านดิบ (มีแค่ตอนสร้าง) */
    public record Created(String username, String password) {
    }

    private final UserRepository users;
    private final JdbcTemplate jdbc;
    private final PasswordEncoder encoder;
    private final AdminAuditService audit;
    private final TransactionTemplate tx;
    private final ApplicationContext context;
    private final String create;
    private final String delete;
    PrintStream out = System.out;

    public ReviewerAccountRunner(UserRepository users, JdbcTemplate jdbc, PasswordEncoder encoder, AdminAuditService audit,
                                 TransactionTemplate tx, ApplicationContext context,
                                 @Value("${app.reviewer.create:}") String create, @Value("${app.reviewer.delete:}") String delete) {
        this.users = users;
        this.jdbc = jdbc;
        this.encoder = encoder;
        this.audit = audit;
        this.tx = tx;
        this.context = context;
        this.create = create == null ? "" : create.strip();
        this.delete = delete == null ? "" : delete.strip();
    }

    public static boolean requested(String[] args) {
        return Arrays.stream(args).anyMatch(a -> (a.startsWith(CREATE) && a.length() > CREATE.length())
                || (a.startsWith(DELETE) && a.length() > DELETE.length()));
    }

    @Override
    public void run(ApplicationArguments args) {
        if (create.isEmpty() && delete.isEmpty()) return;
        boolean ok;
        if (!create.isEmpty()) {
            Optional<Created> c = create(create);
            c.ifPresent(this::print);
            ok = c.isPresent();
        } else {
            ok = delete(delete);
        }
        int code = ok ? 0 : 1;
        ExitCodeGenerator exit = () -> code;
        System.exit(SpringApplication.exit(context, exit));
    }

    /** ว่าง = สร้างไม่ได้ (username ผิดกฎ / ซ้ำ) */
    Optional<Created> create(String username) {
        String problem = CredentialRules.usernameProblem(username);
        if (problem != null) {
            log.error("reviewer create: {}", problem);
            return Optional.empty();
        }
        String email = username.toLowerCase(Locale.ROOT) + EMAIL_DOMAIN;
        if (users.existsByUsernameIgnoreCase(username) || users.existsByEmailIgnoreCase(email)) {
            log.error("reviewer create: username '{}' (or {}) already exists — choose another name", username, email);
            return Optional.empty();
        }
        String password = password();
        tx.executeWithoutResult(s -> {
            User u = new User();
            u.setUsername(username);
            u.setEmail(email);
            u.setPasswordHash(encoder.encode(password));
            u.setRole(Role.REVIEWER.name());
            users.saveAndFlush(u);
            audit.record(null, "USER_CREATE", AdminAuditService.TARGET_USER, u.getId().toString(), null,
                    Map.of("username", username, "role", Role.REVIEWER.name()), "สร้างบัญชีผู้ประเมินด้วยสคริปต์ (app.reviewer.create)");
        });
        log.info("reviewer create: '{}' created with role REVIEWER", username);
        return Optional.of(new Created(username, password));
    }

    /** false = ไม่พบ หรือไม่ใช่ REVIEWER (ไม่ลบ) */
    boolean delete(String username) {
        return Boolean.TRUE.equals(tx.execute(s -> deleteInTx(username)));
    }

    private boolean deleteInTx(String username) {
        User u = users.findByUsernameIgnoreCase(username).orElse(null);
        if (u == null) {
            log.error("reviewer delete: username '{}' not found", username);
            return false;
        }
        if (!Role.REVIEWER.name().equals(u.getRole())) {
            log.error("reviewer delete: '{}' is {} — only REVIEWER accounts can be deleted with this command", u.getUsername(), u.getRole());
            return false;
        }
        String id = u.getId().toString();
        // ข้อมูลที่ไม่มี FK ไปที่ users (ที่เหลือ เช่น refresh token / ถูกใจ / ประวัติ ลบตาม ON DELETE CASCADE)
        jdbc.update("DELETE FROM random_spin_usage WHERE subject_type = 'USER' AND subject_key = ?", id);
        jdbc.update("DELETE FROM ai_chat_usage WHERE subject_type = 'USER' AND subject_key = ?", id);
        if (u.getEmail() != null) jdbc.update("DELETE FROM password_reset_otp WHERE lower(email) = lower(?)", u.getEmail());
        jdbc.update("DELETE FROM users WHERE id = ?::uuid", id);
        audit.record(null, "USER_DELETE", AdminAuditService.TARGET_USER, id,
                Map.of("username", u.getUsername(), "role", Role.REVIEWER.name()), null,
                "ลบบัญชีผู้ประเมินด้วยสคริปต์ (app.reviewer.delete)");
        log.info("reviewer delete: '{}' deleted", u.getUsername());
        return true;
    }

    /** 9 ตัวตาม CredentialRules: a-z 1, A-Z 1, อักขระพิเศษ 1, ตัวเลข 6 — สุ่มตำแหน่งด้วย SecureRandom */
    static String password() {
        char[] c = new char[CredentialRules.PASSWORD_LENGTH];
        c[0] = LOWER.charAt(RANDOM.nextInt(LOWER.length()));
        c[1] = UPPER.charAt(RANDOM.nextInt(UPPER.length()));
        c[2] = SPECIAL.charAt(RANDOM.nextInt(SPECIAL.length()));
        for (int i = 3; i < c.length; i++) c[i] = (char) ('0' + RANDOM.nextInt(10));
        for (int i = c.length - 1; i > 0; i--) {
            int j = RANDOM.nextInt(i + 1);
            char t = c[i];
            c[i] = c[j];
            c[j] = t;
        }
        return new String(c);
    }

    /** stdout เท่านั้น — ไม่ผ่าน logger (log ไม่ควรมีรหัสผ่าน) */
    void print(Created c) {
        out.println();
        out.println("=== บัญชีผู้ประเมิน (REVIEWER — ดูหน้าแอดมินได้ แก้ไม่ได้) ===");
        out.println("username: " + c.username());
        out.println("password: " + c.password() + "   (แสดงครั้งเดียว ไม่ได้บันทึกที่ไหน)");
        out.println();
    }
}
