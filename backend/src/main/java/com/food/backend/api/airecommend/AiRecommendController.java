package com.food.backend.api.airecommend;

import com.food.backend.exception.AuthenticationRequiredException;
import com.food.backend.security.AuthPrincipal;
import com.food.backend.service.airecommend.AiAnswerWriter.ChatTurn;
import com.food.backend.service.airecommend.AiChatService;
import com.food.backend.service.airecommend.AiChatService.RecipeOut;
import com.food.backend.service.airecommend.AiChatService.Subject;
import com.food.backend.service.random.AnonymousIdService;
import com.food.backend.service.random.IpHasher;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * แชตแนะนำเมนูด้วย AI — ใช้ได้ทั้ง login (JWT) และ guest (cookie kr_anon เดียวกับโหมดสุ่ม).
 * เกินโควตา → 429 AI_CHAT_LIMIT; ข้อความว่าง/ยาวเกิน/conditionsToken ไม่ถูกต้อง → 400
 */
@RestController
@RequestMapping("/api/recommend/ai")
@Tag(name = "AI recommend", description = "แนะนำเมนูแบบแชต (rule-based คัด + LLM เลือก/เขียนคำตอบ)")
@SecurityRequirements
public class AiRecommendController {

    /** mode: new (ข้อความใหม่, นับโควตา) | more ("ขอเมนูอื่น" ใช้ conditionsToken, ไม่นับโควตา) */
    public record ChatRequest(String message, List<ChatTurn> history, String mode, String conditionsToken) {
    }

    public record ChatResponse(String reply, List<String> notices, List<RecipeOut> recipes, int requestedCount,
                               List<String> unsupported, String conditionsToken, String source, boolean offTopic,
                               int remaining, int limit) {
    }

    public record ConfigResponse(List<String> chips, int maxLength, int maxCount, int remaining, int limit) {
    }

    private final AiChatService chat;
    private final AnonymousIdService anonIds;
    private final IpHasher ipHasher;

    public AiRecommendController(AiChatService chat, AnonymousIdService anonIds, IpHasher ipHasher) {
        this.chat = chat;
        this.anonIds = anonIds;
        this.ipHasher = ipHasher;
    }

    @GetMapping("/config")
    public ConfigResponse config(@AuthenticationPrincipal AuthPrincipal principal, HttpServletRequest request,
                                 HttpServletResponse response) {
        Subject s = subject(principal, request, response);
        var p = chat.props();
        return new ConfigResponse(p.chips(), p.messageMaxLength(), p.maxCount(), chat.remaining(s), chat.limit(s));
    }

    @PostMapping("/chat")
    public ChatResponse chat(@AuthenticationPrincipal AuthPrincipal principal, @RequestBody ChatRequest body,
                             HttpServletRequest request, HttpServletResponse response) {
        Subject s = subject(principal, request, response);
        var r = chat.chat(s, body.message(), body.history(), body.mode(), body.conditionsToken());
        return new ChatResponse(r.reply(), r.notices(), r.recipes(), r.requestedCount(), r.unsupported(),
                r.conditionsToken(), r.source(), r.offTopic(), chat.remaining(s), chat.limit(s));
    }

    private Subject subject(AuthPrincipal principal, HttpServletRequest request, HttpServletResponse response) {
        if (principal != null) return new Subject(principal.userId(), null, null, null);
        String auth = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (auth != null && auth.startsWith("Bearer ")) throw new AuthenticationRequiredException();   // token หมดอายุ → ให้ refresh
        String anonId = anonIds.resolve(request, response);
        return new Subject(null, anonId, anonIds.hashKey(anonId), ipHasher.hash(request.getRemoteAddr()));
    }
}
