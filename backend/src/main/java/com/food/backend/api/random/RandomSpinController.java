package com.food.backend.api.random;

import com.food.backend.domain.preference.FoodPreference;
import com.food.backend.exception.AuthenticationRequiredException;
import com.food.backend.exception.FieldValidationException;
import com.food.backend.security.AuthPrincipal;
import com.food.backend.service.preference.PreferenceProfileService;
import com.food.backend.service.random.AnonymousIdService;
import com.food.backend.service.random.IpHasher;
import com.food.backend.service.random.RandomBannerService;
import com.food.backend.service.random.RandomBannerService.BannerItem;
import com.food.backend.service.random.RandomSpinService;
import com.food.backend.service.recipe.RecipeCard;
import com.food.backend.service.random.SpinQuotaService;
import com.food.backend.service.random.SpinQuotaService.GuestSubject;
import com.food.backend.service.random.SpinQuotaService.Quota;
import com.food.backend.service.random.SpinQuotaService.Subject;
import com.food.backend.service.random.SpinQuotaService.UserSubject;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * โหมดสุ่มเมนู — ใช้ได้ทั้ง login (JWT) และ guest (cookie kr_anon).
 * โควตานับ/ตัดที่ backend เท่านั้น: login 5 ครั้ง/วัน/บัญชี, guest 1 ครั้ง/วัน/Anonymous ID + เพดานต่อ IP.
 * preference ของ guest มากับ request เท่านั้น (ไม่เก็บที่ไหน).
 */
@RestController
@RequestMapping("/api/recommend/random")
@Tag(name = "Random menu", description = "โควตาการสุ่ม / สุ่มเมนู / รูปแบนเนอร์")
@SecurityRequirements // public (JWT ไม่บังคับ — มีก็นับเป็นบัญชี)
public class RandomSpinController {

    public record QuotaResponse(int remaining, int limit, OffsetDateTime resetsAt) {
        static QuotaResponse of(Quota q) {
            return new QuotaResponse(q.remaining(), q.limit(), q.resetsAt());
        }
    }

    /** guest ต้องส่ง preferences; ผู้ใช้ login ไม่ต้อง (ใช้โปรไฟล์ความชอบจาก DB) */
    /** POST /spin และ POST /banner — guest: preferences + allergies (อาหารที่แพ้ — ใช้ในหน่วยความจำ ไม่บันทึก); login: ไม่สนทั้งสองช่อง (ใช้ค่าใน DB) */
    public record SpinRequest(List<String> preferences, com.food.backend.api.account.dto.ProfileFields.AllergiesInput allergies) {
    }

    /** spinId ใช้อ้างอิงตอนกดถูกใจ; liked = เมนูนี้ถูกใจไว้แล้ว (guest = false เสมอ) */
    public record SpinResponse(int remaining, int limit, OffsetDateTime resetsAt, UUID spinId, RecipeCard recipe,
                               boolean liked) {
    }

    public record LatestResponse(UUID spinId, RecipeCard recipe, boolean liked, OffsetDateTime spunAt) {
    }

    private final SpinQuotaService quota;
    private final AnonymousIdService anonIds;
    private final IpHasher ipHasher;
    private final RandomBannerService banner;
    private final PreferenceProfileService profiles;
    private final RandomSpinService spins;
    private final com.food.backend.service.allergy.AllergyService allergies;

    public RandomSpinController(SpinQuotaService quota, AnonymousIdService anonIds, IpHasher ipHasher,
                                RandomBannerService banner, PreferenceProfileService profiles,
                                RandomSpinService spins,
            com.food.backend.service.allergy.AllergyService allergies) {
        this.allergies = allergies;
        this.spins = spins;
        this.quota = quota;
        this.anonIds = anonIds;
        this.ipHasher = ipHasher;
        this.banner = banner;
        this.profiles = profiles;
    }

    @GetMapping("/quota")
    public QuotaResponse quota(@AuthenticationPrincipal AuthPrincipal principal,
                               HttpServletRequest request, HttpServletResponse response) {
        return QuotaResponse.of(quota.quota(subject(principal, request, response)));
    }

    /**
     * 200 {remaining, spinId, recipe, liked} / 429 {code: DAILY_SPIN_LIMIT, remaining: 0, resetsAt}
     * / 400 preference ผิด (guest) / 503 ไม่มีเมนูให้สุ่ม (ไม่เสียโควตา)
     */
    @PostMapping("/spin")
    public SpinResponse spin(@AuthenticationPrincipal AuthPrincipal principal,
                             @RequestBody(required = false) SpinRequest body,
                             HttpServletRequest request, HttpServletResponse response) {
        Subject subject = subject(principal, request, response);
        List<String> guestPreferences = null;
        var guestAllergies = com.food.backend.service.allergy.Allergies.NONE;
        if (subject instanceof GuestSubject) {
            // ตรวจก่อนตัดโควตา — preference / อาหารที่แพ้ผิดต้องไม่เสียสิทธิ์ (กฎเดียวกับ PATCH /api/users/me)
            guestPreferences = body == null ? null : body.preferences();
            requireValid(guestPreferences);
            if (body != null && body.allergies() != null) {
                guestAllergies = allergies.validate(body.allergies().keys(), body.allergies().custom());
            }
        }
        var out = spins.spin(subject, guestPreferences, guestAllergies);
        Quota q = out.quota();
        return new SpinResponse(q.remaining(), q.limit(), q.resetsAt(), out.spinId(), out.recipe(), out.liked());
    }

    /** ผลการสุ่มล่าสุดของวันนี้ (เวลาไทย) — ไม่มี → 204 */
    @GetMapping("/latest")
    public ResponseEntity<LatestResponse> latest(@AuthenticationPrincipal AuthPrincipal principal,
                                                 HttpServletRequest request, HttpServletResponse response) {
        return spins.latest(subject(principal, request, response))
                .map(l -> ResponseEntity.ok(new LatestResponse(l.spinId(), l.recipe(), l.liked(), l.spunAt())))
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    /** login: ตามโปรไฟล์ความชอบ (pop-up + like); guest: ตาม ?preferences=spicy,noodle (ไม่กรองอาหารที่แพ้ — ใช้ POST แทน) */
    @GetMapping("/banner")
    public List<BannerItem> banner(@AuthenticationPrincipal AuthPrincipal principal,
                                   @RequestParam(required = false) List<String> preferences,
                                   HttpServletRequest request) {
        if (principal != null) {
            return banner.banner(profiles.profileFor(principal.userId()), allergies.blockedMenus(principal.userId()));
        }
        rejectStaleToken(request);
        requireValid(preferences);
        return banner.banner(profiles.fromPopup(preferences));
    }

    /**
     * แบนเนอร์แบบส่งค่าใน body (หน้าเว็บใช้ตัวนี้) — guest: preferences + allergies (อาหารที่แพ้ ไม่ใส่ใน URL เพราะเข้า access log;
     * ตรวจแบบ PATCH /api/users/me, ใช้ในหน่วยความจำ ไม่บันทึก); login: ไม่สน body ใช้โปรไฟล์ความชอบ + อาหารที่แพ้จาก DB
     */
    @PostMapping("/banner")
    public List<BannerItem> bannerFor(@AuthenticationPrincipal AuthPrincipal principal,
                                      @RequestBody(required = false) SpinRequest body, HttpServletRequest request) {
        if (principal != null) {
            return banner.banner(profiles.profileFor(principal.userId()), allergies.blockedMenus(principal.userId()));
        }
        rejectStaleToken(request);
        List<String> preferences = body == null ? null : body.preferences();
        requireValid(preferences);
        var guestAllergies = body == null || body.allergies() == null ? com.food.backend.service.allergy.Allergies.NONE
                : allergies.validate(body.allergies().keys(), body.allergies().custom());
        return banner.banner(profiles.fromPopup(preferences), allergies.blockedMenus(guestAllergies));
    }

    private Subject subject(AuthPrincipal principal, HttpServletRequest request, HttpServletResponse response) {
        if (principal != null) {
            return new UserSubject(principal.userId());
        }
        rejectStaleToken(request);
        return new GuestSubject(anonIds.resolve(request, response), ipHasher.hash(request.getRemoteAddr()));
    }

    /** ส่ง Bearer มาแต่ใช้ไม่ได้ (หมดอายุ) → 401 ให้ frontend refresh แทนการนับเป็น guest ผิดคน */
    private static void rejectStaleToken(HttpServletRequest request) {
        String auth = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (auth != null && auth.startsWith("Bearer ")) {
            throw new AuthenticationRequiredException();
        }
    }

    private static void requireValid(List<String> preferences) {
        String problem = FoodPreference.problem(preferences);
        if (problem != null) {
            throw new FieldValidationException("preferences", problem);
        }
    }
}
