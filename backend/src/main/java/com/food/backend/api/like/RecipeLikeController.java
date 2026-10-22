package com.food.backend.api.like;

import com.food.backend.api.common.PageResponse;
import com.food.backend.exception.FieldValidationException;
import com.food.backend.security.AuthPrincipal;
import com.food.backend.service.like.RecipeLikeService;
import com.food.backend.service.like.RecipeLikeService.LikedRecipe;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

/**
 * ถูกใจเมนู (เฉพาะผู้ใช้ที่ login — guest ได้ 401, ไม่มีการเก็บข้อมูล guest). recipe ไม่มีอยู่ → 404.
 * POST/DELETE /api/recipes/** ไม่อยู่ใน permitAll (มีแค่ GET) จึงต้องมี JWT.
 */
@RestController
@Tag(name = "Likes", description = "ถูกใจ / ยกเลิกถูกใจเมนู — ใช้คำนวณโปรไฟล์ความชอบ")
public class RecipeLikeController {

    private final RecipeLikeService service;

    public RecipeLikeController(RecipeLikeService service) {
        this.service = service;
    }

    /** body ไม่บังคับ: spinId = ผลการสุ่มที่ถูกใจ (ต้องเป็นของตัวเอง ไม่งั้น 403), source = "RANDOM" / "AI" / "DETAIL" */
    public record LikeRequest(UUID spinId, String source) {
    }

    /** idempotent: กดซ้ำได้ 204 เหมือนเดิม ไม่สร้างแถวซ้ำ */
    @PostMapping("/api/recipes/{id}/like")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void like(@AuthenticationPrincipal AuthPrincipal principal, @PathVariable UUID id,
                     @RequestBody(required = false) LikeRequest body) {
        String source = body == null ? null : body.source();
        if (source != null && !RecipeLikeService.SOURCES.contains(source)) {
            throw new FieldValidationException("source", "ที่มาของการถูกใจไม่ถูกต้อง");
        }
        service.like(principal.userId(), id, body == null ? null : body.spinId(), source);
    }

    @DeleteMapping("/api/recipes/{id}/like")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unlike(@AuthenticationPrincipal AuthPrincipal principal, @PathVariable UUID id) {
        service.unlike(principal.userId(), id);
    }

    public record LikeStatus(boolean liked) {
    }

    /** หน้ารายละเอียดเมนู: สถานะปุ่มถูกใจของผู้ใช้คนนี้ (ต้อง login — guest ไม่เรียก) */
    @GetMapping("/api/users/me/liked-recipes/{id}")
    public LikeStatus likeStatus(@AuthenticationPrincipal AuthPrincipal principal, @PathVariable UUID id) {
        return new LikeStatus(service.isLiked(principal.userId(), id));
    }

    /** เรียงจากถูกใจล่าสุด, page เริ่ม 0 */
    @GetMapping("/api/users/me/liked-recipes")
    public PageResponse<LikedRecipe> liked(@AuthenticationPrincipal AuthPrincipal principal,
                                           @RequestParam(required = false) Integer page,
                                           @RequestParam(required = false) Integer size) {
        return service.liked(principal.userId(), page, size);
    }
}
