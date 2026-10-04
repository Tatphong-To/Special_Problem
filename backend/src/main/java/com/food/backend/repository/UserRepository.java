package com.food.backend.repository;

import com.food.backend.domain.user.User;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface UserRepository extends JpaRepository<User, UUID> {
    Optional<User> findByEmail(String email);

    /** forgot-password / login ด้วยอีเมล — ใช้ index lower(email) (V7) */
    Optional<User> findFirstByEmailIgnoreCase(String email);

    Optional<User> findByUsernameIgnoreCase(String username);

    boolean existsByUsernameIgnoreCase(String username);

    boolean existsByEmailIgnoreCase(String email);

    /** หน้า "บัญชีของฉัน": ชื่อ/อีเมลซ้ำกับบัญชีอื่น (ไม่นับตัวเอง) */
    boolean existsByUsernameIgnoreCaseAndIdNot(String username, UUID id);

    boolean existsByEmailIgnoreCaseAndIdNot(String email, UUID id);
}
