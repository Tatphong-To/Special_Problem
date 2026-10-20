package com.food.backend.service.admin;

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
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Arrays;
import java.util.Map;

/**
 * ตั้งแอดมินคนแรก (ไม่มีหน้าสมัครเป็นแอดมิน) — ระบุ username ที่สมัครไว้แล้ว:
 * <pre>./mvnw -q spring-boot:run -Dspring-boot.run.arguments="--app.admin.grant=&lt;username&gt;"</pre>
 * ไม่เปิดเว็บเซิร์ฟเวอร์ (BackendApplication), บันทึก audit log (admin_id = null) แล้วปิดเอง:
 * exit 0 = สำเร็จ / เป็นแอดมินอยู่แล้ว, 1 = ไม่พบ username หรือบัญชีถูกระงับ
 */
@Component
public class AdminBootstrapRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrapRunner.class);
    static final String ARG = "--app.admin.grant=";

    private final UserRepository users;
    private final AdminAuditService audit;
    private final TransactionTemplate tx;
    private final ApplicationContext context;
    private final String username;

    public AdminBootstrapRunner(UserRepository users, AdminAuditService audit, TransactionTemplate tx,
                                ApplicationContext context, @Value("${app.admin.grant:}") String username) {
        this.users = users;
        this.audit = audit;
        this.tx = tx;
        this.context = context;
        this.username = username == null ? "" : username.strip();
    }

    public static boolean requested(String[] args) {
        return Arrays.stream(args).anyMatch(a -> a.startsWith(ARG) && a.length() > ARG.length());
    }

    @Override
    public void run(ApplicationArguments args) {
        if (username.isEmpty()) return;
        int code = grant(username) ? 0 : 1;
        ExitCodeGenerator exit = () -> code;
        System.exit(SpringApplication.exit(context, exit));
    }

    /** true = เป็นแอดมินแล้ว (ตั้งใหม่หรือเป็นอยู่แล้ว) */
    boolean grant(String username) {
        return Boolean.TRUE.equals(tx.execute(s -> grantInTx(username)));
    }

    private boolean grantInTx(String username) {
        User user = users.findByUsernameIgnoreCase(username).orElse(null);
        if (user == null) {
            log.error("admin grant: username '{}' not found — register the account on the website first", username);
            return false;
        }
        if (user.getSuspendedAt() != null) {
            log.error("admin grant: account '{}' is suspended — unsuspend it first", user.getUsername());
            return false;
        }
        if (Role.ADMIN.name().equals(user.getRole())) {
            log.info("admin grant: '{}' is already an admin", user.getUsername());
            return true;
        }
        String before = user.getRole();
        user.setRole(Role.ADMIN.name());
        users.saveAndFlush(user);
        audit.record(null, "USER_ROLE_CHANGE", AdminAuditService.TARGET_USER, user.getId().toString(),
                Map.of("role", before), Map.of("role", Role.ADMIN.name()), "ตั้งแอดมินคนแรกด้วยสคริปต์ (app.admin.grant)");
        log.info("admin grant: '{}' is now an admin", user.getUsername());
        return true;
    }
}
