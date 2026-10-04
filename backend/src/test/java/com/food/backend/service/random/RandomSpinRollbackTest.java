package com.food.backend.service.random;

import com.food.backend.exception.NoRecipeAvailableException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.Mockito.when;

/** เลือกเมนูไม่สำเร็จ → ทั้ง transaction rollback → โควตาไม่ถูกตัด และไม่มี history (ใช้ DB จริง) */
@SpringBootTest
class RandomSpinRollbackTest {

    @Autowired
    RandomSpinService spins;

    @Autowired
    JdbcTemplate jdbc;

    @MockitoBean
    RandomMenuPicker picker;

    @Test
    void failedPickDoesNotConsumeQuota() {
        when(picker.pick(any(), anyMap(), anyCollection(), anySet())).thenReturn(Optional.empty());
        String anonId = UUID.randomUUID().toString();
        var guest = new SpinQuotaService.GuestSubject(anonId, "rollback-test-ip-" + anonId);

        try {
            assertThatThrownBy(() -> spins.spin(guest, List.of("noodle"))).isInstanceOf(NoRecipeAvailableException.class);

            Integer usageRows = jdbc.queryForObject(
                    "SELECT count(*) FROM random_spin_usage WHERE subject_key IN (?, ?)", Integer.class, anonId, guest.ipHash());
            assertThat(usageRows).isZero();
        } finally {   // ถ้าเทสต์ล้ม (rollback ไม่ทำงาน) ก็ไม่ทิ้งแถวค้าง
            jdbc.update("DELETE FROM random_spin_usage WHERE subject_key IN (?, ?)", anonId, guest.ipHash());
        }
    }
}
