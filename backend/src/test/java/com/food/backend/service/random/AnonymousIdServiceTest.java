package com.food.backend.service.random;

import com.food.backend.config.RandomSpinProperties;
import org.junit.jupiter.api.Test;

import java.time.ZoneId;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AnonymousIdServiceTest {

    private static AnonymousIdService service(String secret) {
        return new AnonymousIdService(new RandomSpinProperties(ZoneId.of("Asia/Bangkok"), 5, 1, 10, 7, 8, 5,
                "kr_anon", 365, secret, "ip-secret"));
    }

    @Test
    void signedIdVerifies() {
        AnonymousIdService s = service("secret-A");
        String id = UUID.randomUUID().toString();
        assertThat(s.verify(s.sign(id))).contains(id);
    }

    @Test
    void tamperedOrForeignSignaturesAreRejected() {
        AnonymousIdService s = service("secret-A");
        String id = UUID.randomUUID().toString();
        String signed = s.sign(id);
        String otherId = UUID.randomUUID().toString();

        assertThat(s.verify(otherId + signed.substring(signed.indexOf('.')))).isEmpty(); // เปลี่ยน ID คง signature
        assertThat(s.verify(signed + "x")).isEmpty();
        assertThat(s.verify(id)).isEmpty();                                   // ไม่มี signature
        assertThat(s.verify("not-a-uuid." + "abc")).isEmpty();
        assertThat(s.verify(service("secret-B").sign(id))).isEmpty();         // sign ด้วย key อื่น
        assertThat(s.verify(null)).isEmpty();
    }
}
